/*
 * ORCA — Android Video Client
 * Copyright © 2026 Malek Hassan Ashour. Licensed under GPL-3.0-only.
 * SPDX-License-Identifier: GPL-3.0-only
 */
package io.github.gohoski.orca.player;

import android.content.Context;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;

import androidx.media3.common.AudioAttributes;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.PlaybackParameters;
import androidx.media3.common.Player;
import androidx.media3.common.Tracks;
import androidx.media3.common.VideoSize;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.datasource.DefaultDataSource;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.exoplayer.DefaultLoadControl;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;
import androidx.media3.ui.PlayerView;

import java.util.List;
import java.util.Map;

import io.github.gohoski.orca.http.HttpClient;

/**
 * Reusable internal video player built on AndroidX Media3 ExoPlayer.
 * Supports Progressive (MP4/WebM), HLS (.m3u8), MPEG-DASH (.mpd), and local URIs,
 * with safe HTTP header forwarding, conservative memory buffering, real track selection,
 * accurate non-buffering watch-time tracking, and strict lifecycle cleanup.
 */
@UnstableApi
public class OrcaInternalPlayer {
    private static final String TAG = "OrcaInternalPlayer";
    private static final long PROGRESS_INTERVAL_MS = 500L;
    private static final int CONNECT_TIMEOUT_MS = 12000;
    private static final int READ_TIMEOUT_MS = 20000;

    public interface Listener {
        void onStateChanged(int playbackState, boolean isBuffering);
        void onIsPlayingChanged(boolean isPlaying);
        void onFirstPlaybackStarted();
        void onProgress(long positionMs, long durationMs, long bufferedPositionMs, long activeWatchedMs);
        void onTracksChanged(Tracks tracks);
        void onVideoSizeChanged(int width, int height);
        void onEnded(long finalPositionMs, long durationMs, long activeWatchedMs);
        void onError(PlaybackErrorMapper.MappedError error);
    }

    private final Context appContext;
    private final Listener listener;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final WatchTimeTracker watchTimeTracker = new WatchTimeTracker();

    private ExoPlayer exoPlayer;
    private PlayerView attachedView;
    private PlaybackSource currentSource;
    private PlaybackResizeMode resizeMode = PlaybackResizeMode.FIT;
    private float currentSpeed = PlaybackSpeed.DEFAULT_SPEED;
    private float currentVolume = 1.0f;
    private float lastNonZeroVolume = 1.0f;
    private boolean released = false;
    private boolean buffering = false;

    private final Runnable progressRunnable = new Runnable() {
        @Override
        public void run() {
            if (released || exoPlayer == null) return;
            long pos = Math.max(0L, exoPlayer.getCurrentPosition());
            long dur = Math.max(0L, exoPlayer.getDuration());
            if (dur == C.TIME_UNSET) dur = 0L;
            long buffered = Math.max(0L, exoPlayer.getBufferedPosition());
            long watched = watchTimeTracker.getActiveWatchedMs(SystemClock.elapsedRealtime());
            if (listener != null) {
                listener.onProgress(pos, dur, buffered, watched);
            }
            if (exoPlayer.isPlaying() || exoPlayer.getPlaybackState() == Player.STATE_BUFFERING) {
                mainHandler.postDelayed(this, PROGRESS_INTERVAL_MS);
            }
        }
    };

    private final Player.Listener playerListener = new Player.Listener() {
        @Override
        public void onPlaybackStateChanged(int playbackState) {
            if (released) return;
            buffering = (playbackState == Player.STATE_BUFFERING);
            updateWatchTimeFromPlayer();
            if (listener != null) {
                listener.onStateChanged(playbackState, buffering);
            }
            if (playbackState == Player.STATE_READY || playbackState == Player.STATE_BUFFERING) {
                scheduleProgressUpdates();
            } else {
                stopProgressUpdates();
            }
            if (playbackState == Player.STATE_ENDED) {
                long dur = safeDurationMs();
                long pos = safePositionMs();
                long finalPos = dur > 0L ? dur : pos;
                long watched = watchTimeTracker.getActiveWatchedMs(SystemClock.elapsedRealtime());
                if (listener != null) {
                    listener.onEnded(finalPos, dur, watched);
                }
            }
        }

        @Override
        public void onIsPlayingChanged(boolean isPlaying) {
            if (released) return;
            boolean firstStart = updateWatchTimeFromPlayer();
            if (firstStart && listener != null) {
                listener.onFirstPlaybackStarted();
            }
            if (listener != null) {
                listener.onIsPlayingChanged(isPlaying);
            }
            if (isPlaying) {
                scheduleProgressUpdates();
            }
        }

        @Override
        public void onTracksChanged(Tracks tracks) {
            if (released) return;
            if (listener != null) {
                listener.onTracksChanged(tracks);
            }
        }

        @Override
        public void onVideoSizeChanged(VideoSize videoSize) {
            if (released) return;
            if (listener != null && videoSize.width > 0 && videoSize.height > 0) {
                listener.onVideoSizeChanged(videoSize.width, videoSize.height);
            }
        }

        @Override
        public void onPlayerError(PlaybackException error) {
            if (released) return;
            buffering = false;
            watchTimeTracker.updatePlayingState(false, SystemClock.elapsedRealtime());
            stopProgressUpdates();
            PlaybackErrorMapper.MappedError mapped = PlaybackErrorMapper.fromException(error);
            Log.w(TAG, "Playback error: category=" + mapped.category
                    + " http=" + mapped.httpStatusCode
                    + " source=" + (currentSource != null ? currentSource.toSafeDebugString() : "none"));
            if (listener != null) {
                listener.onError(mapped);
            }
        }
    };

    public OrcaInternalPlayer(Context context, Listener listener) {
        this.appContext = context.getApplicationContext();
        this.listener = listener;
    }

    public void attachPlayerView(PlayerView playerView) {
        this.attachedView = playerView;
        if (playerView != null) {
            playerView.setUseController(false);
            playerView.setResizeMode(resizeMode.toMedia3ResizeMode());
            if (exoPlayer != null) {
                playerView.setPlayer(exoPlayer);
            }
        }
    }

    public void detachPlayerView() {
        if (attachedView != null) {
            attachedView.setPlayer(null);
            attachedView = null;
        }
    }

    public WatchTimeTracker getWatchTimeTracker() {
        return watchTimeTracker;
    }

    public PlaybackSource getCurrentSource() {
        return currentSource;
    }

    public void load(PlaybackSource source, long startPositionMs, boolean autoPlay) {
        if (source == null || source.url.length() == 0) {
            if (listener != null) {
                listener.onError(PlaybackErrorMapper.classify(PlaybackException.ERROR_CODE_IO_UNSPECIFIED, 0, ""));
            }
            return;
        }
        released = false;
        boolean sameSource = currentSource != null && source.url.equals(currentSource.url);
        currentSource = source;
        if (!sameSource) {
            watchTimeTracker.reset();
        }
        rebuildPlayerForHeaders(source.headers);

        MediaItem mediaItem = buildMediaItem(source);
        exoPlayer.setMediaItem(mediaItem, Math.max(0L, startPositionMs));
        exoPlayer.setPlaybackParameters(new PlaybackParameters(currentSpeed));
        exoPlayer.setVolume(currentVolume);
        exoPlayer.setPlayWhenReady(autoPlay);
        exoPlayer.prepare();
        scheduleProgressUpdates();
        Log.d(TAG, "Loading " + source.toSafeDebugString());
    }

    public void switchSourceKeepingPosition(PlaybackSource newSource) {
        long pos = safePositionMs();
        boolean wasPlaying = isPlaying() || (exoPlayer != null && exoPlayer.getPlayWhenReady());
        load(newSource, pos, wasPlaying);
    }

    private void rebuildPlayerForHeaders(Map<String, String> headers) {
        if (exoPlayer != null && headers.isEmpty()) {
            // Reuse existing ExoPlayer instance cleanly when no custom headers are required.
            if (attachedView != null && attachedView.getPlayer() != exoPlayer) {
                attachedView.setPlayer(exoPlayer);
            }
            return;
        }
        releasePlayerInstanceOnly();

        DefaultHttpDataSource.Factory httpFactory = new DefaultHttpDataSource.Factory()
                .setUserAgent(HttpClient.USER_AGENT)
                .setAllowCrossProtocolRedirects(true)
                .setConnectTimeoutMs(CONNECT_TIMEOUT_MS)
                .setReadTimeoutMs(READ_TIMEOUT_MS);
        if (!headers.isEmpty()) {
            httpFactory.setDefaultRequestProperties(headers);
        }

        DefaultDataSource.Factory dataSourceFactory = new DefaultDataSource.Factory(appContext, httpFactory);
        DefaultMediaSourceFactory mediaSourceFactory = new DefaultMediaSourceFactory(dataSourceFactory);

        DefaultLoadControl loadControl = new DefaultLoadControl.Builder()
                .setBufferDurationsMs(15000, 50000, 2000, 4000)
                .build();

        AudioAttributes audioAttributes = new AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                .build();

        exoPlayer = new ExoPlayer.Builder(appContext)
                .setMediaSourceFactory(mediaSourceFactory)
                .setLoadControl(loadControl)
                .setAudioAttributes(audioAttributes, true)
                .setHandleAudioBecomingNoisy(true)
                .build();
        exoPlayer.addListener(playerListener);
        if (attachedView != null) {
            attachedView.setPlayer(exoPlayer);
            attachedView.setResizeMode(resizeMode.toMedia3ResizeMode());
        }
    }

    private MediaItem buildMediaItem(PlaybackSource source) {
        Uri uri = source.url.startsWith("/")
                ? Uri.fromFile(new java.io.File(source.url))
                : Uri.parse(source.url);
        MediaItem.Builder builder = new MediaItem.Builder().setUri(uri);
        String mime = normalizeMimeType(source.mimeType);
        if (mime != null) {
            builder.setMimeType(mime);
        }
        return builder.build();
    }

    private String normalizeMimeType(String mimeType) {
        if (mimeType == null || mimeType.trim().length() == 0) return null;
        if (PlaybackSource.MIME_HLS.equalsIgnoreCase(mimeType)) return MimeTypes.APPLICATION_M3U8;
        if (PlaybackSource.MIME_DASH.equalsIgnoreCase(mimeType)) return MimeTypes.APPLICATION_MPD;
        if (PlaybackSource.MIME_WEBM.equalsIgnoreCase(mimeType)) return MimeTypes.VIDEO_WEBM;
        if (PlaybackSource.MIME_MP4.equalsIgnoreCase(mimeType)) return MimeTypes.VIDEO_MP4;
        return mimeType;
    }

    private boolean updateWatchTimeFromPlayer() {
        boolean active = exoPlayer != null
                && exoPlayer.getPlaybackState() == Player.STATE_READY
                && exoPlayer.getPlayWhenReady()
                && exoPlayer.isPlaying();
        return watchTimeTracker.updatePlayingState(active, SystemClock.elapsedRealtime());
    }

    private void scheduleProgressUpdates() {
        mainHandler.removeCallbacks(progressRunnable);
        mainHandler.post(progressRunnable);
    }

    private void stopProgressUpdates() {
        mainHandler.removeCallbacks(progressRunnable);
    }

    public void play() {
        if (exoPlayer == null) return;
        if (exoPlayer.getPlaybackState() == Player.STATE_ENDED) {
            exoPlayer.seekTo(0L);
        }
        exoPlayer.play();
    }

    public void pause() {
        if (exoPlayer == null) return;
        exoPlayer.pause();
        watchTimeTracker.updatePlayingState(false, SystemClock.elapsedRealtime());
    }

    public void togglePlayPause() {
        if (exoPlayer == null) return;
        if (exoPlayer.isPlaying()) {
            pause();
        } else {
            play();
        }
    }

    public void seekTo(long positionMs) {
        if (exoPlayer == null) return;
        long dur = safeDurationMs();
        long target = Math.max(0L, positionMs);
        if (dur > 0L && target > dur) target = dur;
        exoPlayer.seekTo(target);
    }

    public void seekBy(long deltaMs) {
        seekTo(safePositionMs() + deltaMs);
    }

    public void stop() {
        stopProgressUpdates();
        watchTimeTracker.updatePlayingState(false, SystemClock.elapsedRealtime());
        if (exoPlayer != null) {
            exoPlayer.stop();
            exoPlayer.clearMediaItems();
        }
    }

    public void setSpeed(float speed) {
        currentSpeed = PlaybackSpeed.clamp(speed);
        if (exoPlayer != null) {
            exoPlayer.setPlaybackParameters(new PlaybackParameters(currentSpeed));
        }
    }

    public float getSpeed() {
        return currentSpeed;
    }

    public void setVolume(float volume) {
        float clamped = Math.max(0f, Math.min(1f, volume));
        if (clamped > 0f) {
            lastNonZeroVolume = clamped;
        }
        currentVolume = clamped;
        if (exoPlayer != null) {
            exoPlayer.setVolume(currentVolume);
        }
    }

    public float getVolume() {
        return currentVolume;
    }

    public boolean isMuted() {
        return currentVolume <= 0.001f;
    }

    public void toggleMute() {
        if (isMuted()) {
            setVolume(lastNonZeroVolume > 0.05f ? lastNonZeroVolume : 1.0f);
        } else {
            setVolume(0f);
        }
    }

    public void setResizeMode(PlaybackResizeMode mode) {
        if (mode == null) return;
        this.resizeMode = mode;
        if (attachedView != null) {
            attachedView.setResizeMode(mode.toMedia3ResizeMode());
        }
    }

    public PlaybackResizeMode getResizeMode() {
        return resizeMode;
    }

    public long getCurrentPosition() {
        return safePositionMs();
    }

    public long getDuration() {
        return safeDurationMs();
    }

    public long getBufferedPosition() {
        if (exoPlayer == null) return 0L;
        return Math.max(0L, exoPlayer.getBufferedPosition());
    }

    public boolean isPlaying() {
        return exoPlayer != null && exoPlayer.isPlaying();
    }

    public boolean isBuffering() {
        return buffering || (exoPlayer != null && exoPlayer.getPlaybackState() == Player.STATE_BUFFERING);
    }

    public boolean isReady() {
        return exoPlayer != null && (exoPlayer.getPlaybackState() == Player.STATE_READY
                || exoPlayer.getPlaybackState() == Player.STATE_ENDED);
    }

    public boolean isInitialized() {
        return exoPlayer != null;
    }

    public Tracks getCurrentTracks() {
        return exoPlayer != null ? exoPlayer.getCurrentTracks() : Tracks.EMPTY;
    }

    public List<TrackSelectionHelper.QualityItem> getVideoQualities(String autoLabel) {
        return TrackSelectionHelper.extractVideoQualities(getCurrentTracks(), autoLabel);
    }

    public List<TrackSelectionHelper.TrackOption> getAudioTracks() {
        return TrackSelectionHelper.extractAudioTracks(getCurrentTracks());
    }

    public List<TrackSelectionHelper.TrackOption> getSubtitleTracks(String offLabel) {
        return TrackSelectionHelper.extractSubtitleTracks(getCurrentTracks(), offLabel);
    }

    public void applyVideoQuality(TrackSelectionHelper.QualityItem item) {
        if (item == null) return;
        if (item.sourceOption != null && currentSource != null) {
            switchSourceKeepingPosition(currentSource.withSelectedQuality(item.sourceOption));
            return;
        }
        TrackSelectionHelper.applyVideoTrack(exoPlayer, getCurrentTracks(), item);
    }

    public void applyAudioTrack(TrackSelectionHelper.TrackOption option) {
        TrackSelectionHelper.applyAudioTrack(exoPlayer, getCurrentTracks(), option);
    }

    public void applySubtitleTrack(TrackSelectionHelper.TrackOption option) {
        TrackSelectionHelper.applySubtitleTrack(exoPlayer, getCurrentTracks(), option);
    }

    private long safePositionMs() {
        if (exoPlayer == null) return 0L;
        return Math.max(0L, exoPlayer.getCurrentPosition());
    }

    private long safeDurationMs() {
        if (exoPlayer == null) return 0L;
        long dur = exoPlayer.getDuration();
        return (dur == C.TIME_UNSET || dur < 0L) ? 0L : dur;
    }

    private void releasePlayerInstanceOnly() {
        stopProgressUpdates();
        if (exoPlayer != null) {
            exoPlayer.removeListener(playerListener);
            if (attachedView != null && attachedView.getPlayer() == exoPlayer) {
                attachedView.setPlayer(null);
            }
            exoPlayer.release();
            exoPlayer = null;
        }
    }

    public void release() {
        released = true;
        watchTimeTracker.updatePlayingState(false, SystemClock.elapsedRealtime());
        releasePlayerInstanceOnly();
        attachedView = null;
    }
}
