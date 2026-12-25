/*
 * ORCA — Android Video Client
 * Copyright © 2026 Malek Hassan Ashour. Licensed under GPL-3.0-only.
 * SPDX-License-Identifier: GPL-3.0-only
 */
package io.github.gohoski.orca.player;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ServiceInfo;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.media.PlaybackParams;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.net.Uri;
import android.os.Build;
import android.os.IBinder;

import io.github.gohoski.orca.R;
import io.github.gohoski.orca.VideoActivity;
import io.github.gohoski.orca.db.OrcaDatabaseManager;

/**
 * Foreground service handling ORCA background audio playback with MediaSession,
 * AudioFocus, headset unplug handling, and persistent position saving.
 */
public class OrcaPlaybackService extends Service {
    public static final String CHANNEL_ID = "orca_playback";
    public static final int NOTIFICATION_ID = 4101;

    public static final String ACTION_START = "io.github.gohoski.orca.playback.START";
    public static final String ACTION_PLAY_PAUSE = "io.github.gohoski.orca.playback.PLAY_PAUSE";
    public static final String ACTION_SEEK_BACK = "io.github.gohoski.orca.playback.SEEK_BACK";
    public static final String ACTION_SEEK_FORWARD = "io.github.gohoski.orca.playback.SEEK_FORWARD";
    public static final String ACTION_STOP = "io.github.gohoski.orca.playback.STOP";

    public static final String EXTRA_VIDEO_ID = "extra_video_id";
    public static final String EXTRA_TITLE = "extra_title";
    public static final String EXTRA_CHANNEL = "extra_channel";
    public static final String EXTRA_STREAM_URL = "extra_stream_url";
    public static final String EXTRA_POSITION_MS = "extra_position_ms";
    public static final String EXTRA_SPEED = "extra_speed";

    private static final int SEEK_STEP_MS = 10000;

    private static volatile boolean running = false;
    private static volatile String activeVideoId = "";
    private static volatile int latestPositionMs = 0;

    private MediaPlayer mediaPlayer;
    private MediaSession mediaSession;
    private AudioManager audioManager;
    private AudioFocusRequest focusRequest;
    private boolean noisyReceiverRegistered = false;
    private boolean prepared = false;
    private boolean resumeAfterFocusGain = false;

    private String videoId = "";
    private String title = "";
    private String channelName = "";
    private int pendingSeekMs = 0;
    private float playbackSpeed = PlaybackSpeed.DEFAULT_SPEED;

    private final AudioManager.OnAudioFocusChangeListener focusListener =
            new AudioManager.OnAudioFocusChangeListener() {
                @Override
                public void onAudioFocusChange(int focusChange) {
                    if (focusChange == AudioManager.AUDIOFOCUS_LOSS) {
                        resumeAfterFocusGain = false;
                        pausePlayback();
                    } else if (focusChange == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) {
                        resumeAfterFocusGain = isPlaying();
                        pausePlayback();
                    } else if (focusChange == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK) {
                        if (mediaPlayer != null && prepared) {
                            try { mediaPlayer.setVolume(0.3f, 0.3f); } catch (Exception ignored) {}
                        }
                    } else if (focusChange == AudioManager.AUDIOFOCUS_GAIN) {
                        if (mediaPlayer != null && prepared) {
                            try { mediaPlayer.setVolume(1.0f, 1.0f); } catch (Exception ignored) {}
                        }
                        if (resumeAfterFocusGain) {
                            resumeAfterFocusGain = false;
                            resumePlayback();
                        }
                    }
                }
            };

    private final BroadcastReceiver becomingNoisyReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (AudioManager.ACTION_AUDIO_BECOMING_NOISY.equals(intent.getAction())) {
                pausePlayback();
            }
        }
    };

    public static boolean isRunningFor(String id) {
        return running && id != null && id.equals(activeVideoId);
    }

    public static int consumeLatestPositionMs(String id) {
        if (id != null && id.equals(activeVideoId)) {
            return Math.max(0, latestPositionMs);
        }
        return -1;
    }

    public static void startPlayback(
            Context context,
            String videoId,
            String title,
            String channel,
            String streamUrl,
            int positionMs,
            float speed) {
        if (context == null || streamUrl == null || streamUrl.length() == 0) return;
        Intent intent = new Intent(context, OrcaPlaybackService.class);
        intent.setAction(ACTION_START);
        intent.putExtra(EXTRA_VIDEO_ID, videoId);
        intent.putExtra(EXTRA_TITLE, title);
        intent.putExtra(EXTRA_CHANNEL, channel);
        intent.putExtra(EXTRA_STREAM_URL, streamUrl);
        intent.putExtra(EXTRA_POSITION_MS, Math.max(0, positionMs));
        intent.putExtra(EXTRA_SPEED, PlaybackSpeed.clamp(speed));
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.startForegroundService(intent);
        } else {
            context.startService(intent);
        }
    }

    public static void stopService(Context context) {
        if (context == null || !running) return;
        Intent intent = new Intent(context, OrcaPlaybackService.class);
        intent.setAction(ACTION_STOP);
        try {
            context.startService(intent);
        } catch (Exception ignored) {
            context.stopService(new Intent(context, OrcaPlaybackService.class));
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        audioManager = (AudioManager) getSystemService(AUDIO_SERVICE);
        createNotificationChannel();
        initMediaSession();
        registerNoisyReceiver();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent != null ? intent.getAction() : null;
        if (ACTION_STOP.equals(action)) {
            persistCurrentPosition();
            stopSelfSafely();
            return START_NOT_STICKY;
        }
        if (ACTION_PLAY_PAUSE.equals(action)) {
            if (isPlaying()) {
                pausePlayback();
            } else {
                resumePlayback();
            }
            return START_NOT_STICKY;
        }
        if (ACTION_SEEK_BACK.equals(action)) {
            seekBy(-SEEK_STEP_MS);
            return START_NOT_STICKY;
        }
        if (ACTION_SEEK_FORWARD.equals(action)) {
            seekBy(SEEK_STEP_MS);
            return START_NOT_STICKY;
        }

        if (ACTION_START.equals(action) && intent != null) {
            String streamUrl = intent.getStringExtra(EXTRA_STREAM_URL);
            videoId = safe(intent.getStringExtra(EXTRA_VIDEO_ID));
            title = safe(intent.getStringExtra(EXTRA_TITLE));
            channelName = safe(intent.getStringExtra(EXTRA_CHANNEL));
            pendingSeekMs = Math.max(0, intent.getIntExtra(EXTRA_POSITION_MS, 0));
            playbackSpeed = PlaybackSpeed.clamp(intent.getFloatExtra(EXTRA_SPEED, PlaybackSpeed.DEFAULT_SPEED));

            if (streamUrl == null || streamUrl.length() == 0) {
                stopSelfSafely();
                return START_NOT_STICKY;
            }

            activeVideoId = videoId;
            latestPositionMs = pendingSeekMs;
            running = true;

            startForegroundWithNotification(true);
            prepareAndStartPlayer(streamUrl);
        }

        return START_NOT_STICKY;
    }

    private void prepareAndStartPlayer(String streamUrl) {
        releasePlayer();
        prepared = false;
        try {
            mediaPlayer = new MediaPlayer();
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                mediaPlayer.setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
                        .build());
            } else {
                mediaPlayer.setAudioStreamType(AudioManager.STREAM_MUSIC);
            }
            Uri parsedUri = Uri.parse(streamUrl);
            String scheme = parsedUri.getScheme();
            if ("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme)) {
                java.util.Map<String, String> headers = new java.util.HashMap<String, String>();
                headers.put("User-Agent", io.github.gohoski.orca.http.HttpClient.USER_AGENT);
                mediaPlayer.setDataSource(this, parsedUri, headers);
            } else {
                mediaPlayer.setDataSource(this, parsedUri);
            }
            mediaPlayer.setOnPreparedListener(new MediaPlayer.OnPreparedListener() {
                @Override
                public void onPrepared(MediaPlayer mp) {
                    prepared = true;
                    if (pendingSeekMs > 0) {
                        try { mp.seekTo(pendingSeekMs); } catch (Exception ignored) {}
                    }
                    applyPlaybackSpeed(mp, playbackSpeed);
                    if (requestAudioFocus()) {
                        try { mp.start(); } catch (Exception ignored) {}
                    }
                    updateMediaSessionState(isPlaying());
                    updateNotification();
                }
            });
            mediaPlayer.setOnCompletionListener(new MediaPlayer.OnCompletionListener() {
                @Override
                public void onCompletion(MediaPlayer mp) {
                    persistCurrentPosition();
                    latestPositionMs = 0;
                    updateMediaSessionState(false);
                    stopSelfSafely();
                }
            });
            mediaPlayer.setOnErrorListener(new MediaPlayer.OnErrorListener() {
                @Override
                public boolean onError(MediaPlayer mp, int what, int extra) {
                    persistCurrentPosition();
                    stopSelfSafely();
                    return true;
                }
            });
            mediaPlayer.prepareAsync();
        } catch (Exception e) {
            stopSelfSafely();
        }
    }

    private void applyPlaybackSpeed(MediaPlayer mp, float speed) {
        try {
            PlaybackParams params = mp.getPlaybackParams();
            if (params == null) {
                params = new PlaybackParams();
            }
            params.setSpeed(PlaybackSpeed.clamp(speed));
            mp.setPlaybackParams(params);
        } catch (Exception ignored) {}
    }

    private void pausePlayback() {
        if (mediaPlayer != null && prepared) {
            try {
                if (mediaPlayer.isPlaying()) {
                    latestPositionMs = mediaPlayer.getCurrentPosition();
                    mediaPlayer.pause();
                }
            } catch (Exception ignored) {}
        }
        persistCurrentPosition();
        updateMediaSessionState(false);
        updateNotification();
    }

    private void resumePlayback() {
        if (mediaPlayer != null && prepared && requestAudioFocus()) {
            try {
                mediaPlayer.start();
                applyPlaybackSpeed(mediaPlayer, playbackSpeed);
            } catch (Exception ignored) {}
        }
        updateMediaSessionState(isPlaying());
        updateNotification();
    }

    private void seekBy(int deltaMs) {
        if (mediaPlayer == null || !prepared) return;
        try {
            int duration = mediaPlayer.getDuration();
            int target = mediaPlayer.getCurrentPosition() + deltaMs;
            if (target < 0) target = 0;
            if (duration > 0 && target > duration) target = duration;
            mediaPlayer.seekTo(target);
            latestPositionMs = target;
            updateMediaSessionState(isPlaying());
        } catch (Exception ignored) {}
    }

    private boolean isPlaying() {
        try {
            return mediaPlayer != null && prepared && mediaPlayer.isPlaying();
        } catch (Exception e) {
            return false;
        }
    }

    private void persistCurrentPosition() {
        if (!OrcaDatabaseManager.isInitialized() || videoId.length() == 0) return;
        long pos = Math.max(0L, latestPositionMs);
        long dur = 0L;
        if (mediaPlayer != null && prepared) {
            try {
                pos = Math.max(0L, mediaPlayer.getCurrentPosition());
                latestPositionMs = (int) pos;
                dur = Math.max(0L, mediaPlayer.getDuration());
            } catch (Exception ignored) {}
        }
        OrcaDatabaseManager.getInstance().savePlaybackPositionAsync(
                videoId, title, channelName, "", pos, dur);
    }

    private boolean requestAudioFocus() {
        if (audioManager == null) return true;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            AudioAttributes attrs = new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
                    .build();
            focusRequest = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                    .setAudioAttributes(attrs)
                    .setOnAudioFocusChangeListener(focusListener)
                    .build();
            return audioManager.requestAudioFocus(focusRequest) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
        } else {
            return audioManager.requestAudioFocus(
                    focusListener, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN)
                    == AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
        }
    }

    private void abandonAudioFocus() {
        if (audioManager == null) return;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            if (focusRequest != null) {
                audioManager.abandonAudioFocusRequest(focusRequest);
            }
        } else {
            audioManager.abandonAudioFocus(focusListener);
        }
    }

    private void initMediaSession() {
        mediaSession = new MediaSession(this, "ORCAPlayback");
        mediaSession.setCallback(new MediaSession.Callback() {
            @Override
            public void onPlay() { resumePlayback(); }

            @Override
            public void onPause() { pausePlayback(); }

            @Override
            public void onStop() {
                persistCurrentPosition();
                stopSelfSafely();
            }

            @Override
            public void onSeekTo(long pos) {
                if (mediaPlayer != null && prepared) {
                    try {
                        mediaPlayer.seekTo((int) Math.max(0L, pos));
                        latestPositionMs = (int) Math.max(0L, pos);
                        updateMediaSessionState(isPlaying());
                    } catch (Exception ignored) {}
                }
            }
        });
        mediaSession.setActive(true);
    }

    private void updateMediaSessionState(boolean playing) {
        if (mediaSession == null) return;
        long pos = 0L;
        if (mediaPlayer != null && prepared) {
            try { pos = mediaPlayer.getCurrentPosition(); } catch (Exception ignored) {}
        }
        int state = playing ? PlaybackState.STATE_PLAYING : PlaybackState.STATE_PAUSED;
        PlaybackState pbState = new PlaybackState.Builder()
                .setActions(PlaybackState.ACTION_PLAY
                        | PlaybackState.ACTION_PAUSE
                        | PlaybackState.ACTION_PLAY_PAUSE
                        | PlaybackState.ACTION_STOP
                        | PlaybackState.ACTION_SEEK_TO)
                .setState(state, pos, playing ? playbackSpeed : 0f)
                .build();
        mediaSession.setPlaybackState(pbState);
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (nm == null) return;
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID,
                    getString(R.string.player_notification_channel),
                    NotificationManager.IMPORTANCE_LOW);
            channel.setShowBadge(false);
            nm.createNotificationChannel(channel);
        }
    }

    private Notification buildNotification(boolean playing) {
        Intent openIntent = new Intent(this, VideoActivity.class);
        openIntent.putExtra("ID", videoId);
        openIntent.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        int piFlags = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0);
        PendingIntent contentPi = PendingIntent.getActivity(this, 100, openIntent, piFlags);

        PendingIntent playPausePi = PendingIntent.getService(
                this, 101, new Intent(this, OrcaPlaybackService.class).setAction(ACTION_PLAY_PAUSE), piFlags);
        PendingIntent backPi = PendingIntent.getService(
                this, 102, new Intent(this, OrcaPlaybackService.class).setAction(ACTION_SEEK_BACK), piFlags);
        PendingIntent fwdPi = PendingIntent.getService(
                this, 103, new Intent(this, OrcaPlaybackService.class).setAction(ACTION_SEEK_FORWARD), piFlags);
        PendingIntent stopPi = PendingIntent.getService(
                this, 104, new Intent(this, OrcaPlaybackService.class).setAction(ACTION_STOP), piFlags);

        Notification.Builder builder = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? new Notification.Builder(this, CHANNEL_ID)
                : new Notification.Builder(this);

        String displayTitle = title.length() > 0 ? title : getString(R.string.app_name);
        String displaySub = channelName.length() > 0 ? channelName : getString(R.string.player_background_playing);

        builder.setSmallIcon(R.drawable.ic_orca_headphones)
                .setContentTitle(displayTitle)
                .setContentText(displaySub)
                .setContentIntent(contentPi)
                .setOngoing(playing)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .addAction(new Notification.Action.Builder(
                        android.R.drawable.ic_media_rew, getString(R.string.player_rewind_10s), backPi).build())
                .addAction(new Notification.Action.Builder(
                        playing ? android.R.drawable.ic_media_pause : android.R.drawable.ic_media_play,
                        getString(playing ? R.string.player_pause : R.string.play_action), playPausePi).build())
                .addAction(new Notification.Action.Builder(
                        android.R.drawable.ic_media_ff, getString(R.string.player_forward_10s), fwdPi).build())
                .addAction(new Notification.Action.Builder(
                        android.R.drawable.ic_menu_close_clear_cancel, getString(R.string.player_stop), stopPi).build());

        if (mediaSession != null) {
            builder.setStyle(new Notification.MediaStyle()
                    .setMediaSession(mediaSession.getSessionToken())
                    .setShowActionsInCompactView(0, 1, 2));
        }

        return builder.build();
    }

    private void startForegroundWithNotification(boolean playing) {
        Notification notification = buildNotification(playing);
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
            } else {
                startForeground(NOTIFICATION_ID, notification);
            }
        } catch (Exception ignored) {
            stopSelf();
        }
    }

    private void updateNotification() {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm != null) {
            nm.notify(NOTIFICATION_ID, buildNotification(isPlaying()));
        }
    }

    private void registerNoisyReceiver() {
        if (noisyReceiverRegistered) return;
        try {
            IntentFilter filter = new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY);
            if (Build.VERSION.SDK_INT >= 33) {
                registerReceiver(becomingNoisyReceiver, filter, android.content.Context.RECEIVER_NOT_EXPORTED);
            } else {
                registerReceiver(becomingNoisyReceiver, filter);
            }
            noisyReceiverRegistered = true;
        } catch (Exception ignored) {}
    }

    private void releasePlayer() {
        if (mediaPlayer != null) {
            try { mediaPlayer.stop(); } catch (Exception ignored) {}
            try { mediaPlayer.release(); } catch (Exception ignored) {}
            mediaPlayer = null;
        }
        prepared = false;
    }

    private void stopSelfSafely() {
        running = false;
        releasePlayer();
        abandonAudioFocus();
        stopForeground(STOP_FOREGROUND_REMOVE);
        stopSelf();
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        running = false;
        releasePlayer();
        abandonAudioFocus();
        if (noisyReceiverRegistered) {
            try { unregisterReceiver(becomingNoisyReceiver); } catch (Exception ignored) {}
            noisyReceiverRegistered = false;
        }
        if (mediaSession != null) {
            try { mediaSession.release(); } catch (Exception ignored) {}
            mediaSession = null;
        }
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private static String safe(String s) {
        return s != null ? s : "";
    }
}
