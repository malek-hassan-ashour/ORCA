/*
 * ORCA — Android Video Client (based on notPipe)
 * Copyright © 2026 Malek Hassan Ashour. Licensed under GPL-3.0-only.
 * SPDX-License-Identifier: GPL-3.0-only
 */
package io.github.gohoski.orca;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.graphics.Color;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.GestureDetector;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.animation.AlphaAnimation;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import io.github.gohoski.orca.api.Auth;
import io.github.gohoski.orca.api.Manager;
import io.github.gohoski.orca.api.Metadata;
import io.github.gohoski.orca.api.VideoStream;
import io.github.gohoski.orca.auth.AuthManager;
import io.github.gohoski.orca.config.Config;
import io.github.gohoski.orca.config.ConfigManager;
import io.github.gohoski.orca.data.Account;
import io.github.gohoski.orca.data.Comment;
import io.github.gohoski.orca.data.LocalSubscription;
import io.github.gohoski.orca.data.RegionalPreferences;
import io.github.gohoski.orca.data.ShortVideoItem;
import io.github.gohoski.orca.data.VideoInfo;
import io.github.gohoski.orca.db.OrcaDatabaseManager;
import io.github.gohoski.orca.intelligence.BehaviorAnalyzer;
import io.github.gohoski.orca.intelligence.SubscriptionManager;
import io.github.gohoski.orca.discovery.DiscoveryRepository;
import io.github.gohoski.orca.region.RegionDetector;
import io.github.gohoski.orca.ui.AspectRatioVideoView;
import io.github.gohoski.orca.util.ChannelIconResolver;
import io.github.gohoski.orca.util.ImageLoader;
import io.github.gohoski.orca.util.LocaleHelper;

/**
 * Full-screen portrait short-video player for ORCA Shorts.
 * Enforces a strict single active VideoView lifecycle, background preloading of the next stream
 * URL only when permitted by user settings, real interaction hooks, and local SQLite watch history.
 */
public class ShortsActivity extends Activity {
    private static final int PRELOAD_BUFFER_LIMIT = 5;
    private static final int SHORTS_STREAM_TIMEOUT_MS = 15000;
    private static final int STREAM_PREPARE_TIMEOUT_MS = 15000;
    private static final int SWIPE_MIN_DISTANCE_PX = 90;
    private static final int SWIPE_MIN_VELOCITY_PX = 200;

    private View disabledContainer;
    private View stageContainer;
    private View playerContainer;
    private AspectRatioVideoView videoView;
    private ImageView posterImage;
    private FrameLayout playPauseIndicator;
    private ImageView playPauseIcon;
    private ProgressBar loadingView;
    private View errorOverlay;
    private TextView errorText;
    private Button retryButton;

    private TextView dataSaverBadge;
    private TextView regionBadge;

    private ImageButton prevBtn;
    private ImageButton nextBtn;
    private ImageButton likeBtn;
    private TextView likeLabel;
    private ImageButton commentBtn;
    private ImageButton shareBtn;
    private ImageButton moreBtn;

    private ImageView channelAvatar;
    private TextView channelNameView;
    private Button subscribeBtn;
    private TextView titleView;
    private TextView metaView;
    private ProgressBar playbackProgress;
    private View metaContainer;

    private Config config;
    private String appliedLanguage;
    private final List<ShortVideoItem> items = new ArrayList<ShortVideoItem>();
    private final Map<String, String> preloadedUrls = Collections.synchronizedMap(
            new LinkedHashMap<String, String>(8, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, String> eldest) {
                    return size() > PRELOAD_BUFFER_LIMIT;
                }
            });
    private final Map<String, String> streamHostByVideoId = Collections.synchronizedMap(
            new LinkedHashMap<String, String>(8, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, String> eldest) {
                    return size() > PRELOAD_BUFFER_LIMIT;
                }
            });
    private final Set<String> failedHostsForCurrent = new HashSet<String>();

    private final ExecutorService feedExecutor = Executors.newSingleThreadExecutor();
    private final ExecutorService streamExecutor = Executors.newSingleThreadExecutor();
    private final ExecutorService preloadExecutor = Executors.newSingleThreadExecutor();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private volatile boolean isDestroyedFlag = false;
    private volatile boolean isPausedFlag = false;
    private volatile boolean isLoadingFeed = false;
    private volatile boolean isResolvingStream = false;
    private boolean hasMorePages = true;
    private boolean endOfFeedToastShown = false;
    private int currentPage = 1;
    private int currentIndex = 0;
    private int playbackToken = 0;
    private boolean isVideoPrepared = false;
    private boolean autoRetriedCurrent = false;
    private boolean currentLikedLocal = false;
    private boolean currentSubscribed = false;
    private VideoStream forcedInstance = null;
    private String activeStreamUrl = null;
    private String activeStreamHost = null;

    private final Runnable prepareTimeoutRunnable = new Runnable() {
        @Override
        public void run() {
            if (isDestroyedFlag || isPausedFlag || isVideoPrepared) return;
            handlePlaybackFailure();
        }
    };

    private final Runnable hideIndicatorRunnable = new Runnable() {
        @Override
        public void run() {
            if (playPauseIndicator != null) {
                playPauseIndicator.setVisibility(View.GONE);
            }
        }
    };

    private final Runnable progressRunnable = new Runnable() {
        @Override
        public void run() {
            if (isDestroyedFlag || isPausedFlag) return;
            updateProgressBar();
            mainHandler.postDelayed(this, 250);
        }
    };

    @Override
    protected void attachBaseContext(Context newBase) {
        super.attachBaseContext(LocaleHelper.wrapContext(newBase));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        appliedLanguage = LocaleHelper.getSelectedLanguage(this);
        LocaleHelper.applyWindowLayoutDirection(this);
        setContentView(R.layout.activity_shorts);

        config = ConfigManager.getInstance().getConfig();
        bindViews();
        applySettingsState();
        if (config.isShortsEnabled()) {
            loadInitialFeed();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        isPausedFlag = false;
        String currentLang = LocaleHelper.getSelectedLanguage(this);
        if (appliedLanguage != null && !appliedLanguage.equals(currentLang)) {
            recreate();
            return;
        }
        config = ConfigManager.getInstance().getConfig();
        applySettingsState();
        if (config.isShortsEnabled()) {
            if (items.isEmpty() && !isLoadingFeed) {
                loadInitialFeed();
            } else if (!items.isEmpty()) {
                if (isVideoPrepared && videoView != null) {
                    if (config.isShortsAutoplay()) {
                        try {
                            videoView.start();
                            startProgressUpdates();
                        } catch (Exception ignored) {}
                    }
                } else if (!isResolvingStream && (activeStreamUrl == null || errorOverlay.getVisibility() == View.VISIBLE)) {
                    playCurrentItem(false);
                }
            }
        }
    }

    @Override
    protected void onPause() {
        isPausedFlag = true;
        recordCurrentWatchHistory();
        mainHandler.removeCallbacks(progressRunnable);
        if (videoView != null) {
            try {
                if (videoView.isPlaying()) {
                    videoView.pause();
                }
            } catch (Exception ignored) {}
        }
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        super.onPause();
    }

    @Override
    protected void onStop() {
        if (isFinishing()) {
            stopAndResetPlayer();
        } else if (videoView != null) {
            try {
                if (videoView.isPlaying()) {
                    videoView.pause();
                }
            } catch (Exception ignored) {}
        }
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        isDestroyedFlag = true;
        stopAndResetPlayer();
        mainHandler.removeCallbacksAndMessages(null);
        feedExecutor.shutdownNow();
        streamExecutor.shutdownNow();
        preloadExecutor.shutdownNow();
        ImageLoader.cancelAllLoads();
        super.onDestroy();
    }

    private void bindViews() {
        disabledContainer = findViewById(R.id.shorts_disabled_container);
        stageContainer = findViewById(R.id.shorts_stage_container);
        playerContainer = findViewById(R.id.shorts_player_container);
        videoView = (AspectRatioVideoView) findViewById(R.id.shorts_video_view);
        posterImage = (ImageView) findViewById(R.id.shorts_poster_image);
        playPauseIndicator = (FrameLayout) findViewById(R.id.shorts_play_pause_indicator);
        playPauseIcon = (ImageView) findViewById(R.id.shorts_play_pause_icon);
        loadingView = (ProgressBar) findViewById(R.id.shorts_loading);
        errorOverlay = findViewById(R.id.shorts_error_overlay);
        errorText = (TextView) findViewById(R.id.shorts_error_text);
        retryButton = (Button) findViewById(R.id.btn_shorts_retry);

        dataSaverBadge = (TextView) findViewById(R.id.shorts_data_saver_badge);
        regionBadge = (TextView) findViewById(R.id.shorts_region_badge);

        prevBtn = (ImageButton) findViewById(R.id.btn_shorts_prev);
        nextBtn = (ImageButton) findViewById(R.id.btn_shorts_next);
        likeBtn = (ImageButton) findViewById(R.id.btn_shorts_like);
        likeLabel = (TextView) findViewById(R.id.shorts_like_label);
        commentBtn = (ImageButton) findViewById(R.id.btn_shorts_comment);
        shareBtn = (ImageButton) findViewById(R.id.btn_shorts_share);
        moreBtn = (ImageButton) findViewById(R.id.btn_shorts_more);

        channelAvatar = (ImageView) findViewById(R.id.shorts_channel_avatar);
        channelNameView = (TextView) findViewById(R.id.shorts_channel_name);
        subscribeBtn = (Button) findViewById(R.id.btn_shorts_subscribe);
        titleView = (TextView) findViewById(R.id.shorts_video_title);
        metaView = (TextView) findViewById(R.id.shorts_video_meta);
        playbackProgress = (ProgressBar) findViewById(R.id.shorts_playback_progress);
        metaContainer = findViewById(R.id.shorts_meta_container);

        videoView.setFullscreen(true);
        setupPlayerListeners();
        setupGestures();

        View.OnClickListener backAction = new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        };
        findViewById(R.id.btn_shorts_back).setOnClickListener(backAction);
        findViewById(R.id.btn_shorts_disabled_back).setOnClickListener(backAction);

        findViewById(R.id.btn_shorts_open_settings).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Intent intent = new Intent(ShortsActivity.this, SettingsActivity.class);
                intent.putExtra(SettingsActivity.EXTRA_START_PAGE, SettingsActivity.PAGE_SHORTS);
                startActivity(intent);
            }
        });

        findViewById(R.id.btn_shorts_refresh).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                loadInitialFeed();
            }
        });

        retryButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (items.isEmpty()) {
                    loadInitialFeed();
                } else {
                    autoRetriedCurrent = false;
                    forcedInstance = null;
                    failedHostsForCurrent.clear();
                    playCurrentItem(true);
                }
            }
        });

        prevBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                moveToIndex(currentIndex - 1);
            }
        });

        nextBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                moveToIndex(currentIndex + 1);
            }
        });

        likeBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                toggleLikeCurrent();
            }
        });

        commentBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openCommentsDialog();
            }
        });

        shareBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                shareCurrentShort();
            }
        });

        moreBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showMoreMenu();
            }
        });

        channelNameView.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openCurrentChannel();
            }
        });

        subscribeBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                toggleSubscribeCurrent();
            }
        });
    }

    private void applySettingsState() {
        boolean enabled = config.isShortsEnabled();
        disabledContainer.setVisibility(enabled ? View.GONE : View.VISIBLE);
        stageContainer.setVisibility(enabled ? View.VISIBLE : View.GONE);
        if (!enabled) {
            stopAndResetPlayer();
            return;
        }
        if (dataSaverBadge != null) {
            dataSaverBadge.setVisibility(config.isShortsDataSaver() ? View.VISIBLE : View.GONE);
        }
        RegionalPreferences prefs = RegionDetector.getActivePreferences();
        if (regionBadge != null) {
            regionBadge.setText(prefs.userCountry);
        }
    }

    private void setupPlayerListeners() {
        videoView.setOnPreparedListener(new MediaPlayer.OnPreparedListener() {
            @Override
            public void onPrepared(MediaPlayer mp) {
                if (isDestroyedFlag) return;
                mainHandler.removeCallbacks(prepareTimeoutRunnable);
                isVideoPrepared = true;
                try {
                    mp.setLooping(true);
                    int w = mp.getVideoWidth();
                    int h = mp.getVideoHeight();
                    if (w > 0 && h > 0) {
                        videoView.setVideoDimensions(w, h);
                    }
                    mp.setOnInfoListener(new MediaPlayer.OnInfoListener() {
                        @Override
                        public boolean onInfo(MediaPlayer mediaPlayer, int what, int extra) {
                            if (what == MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START) {
                                if (posterImage != null) posterImage.setVisibility(View.GONE);
                                if (loadingView != null) loadingView.setVisibility(View.GONE);
                                return true;
                            }
                            return false;
                        }
                    });
                } catch (Exception ignored) {}

                loadingView.setVisibility(View.GONE);
                errorOverlay.setVisibility(View.GONE);

                if (config.isShortsAutoplay() && !isPausedFlag) {
                    try {
                        videoView.start();
                        if (posterImage != null) posterImage.setVisibility(View.GONE);
                        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                        startProgressUpdates();
                    } catch (Exception ignored) {}
                } else {
                    flashPlayPauseIndicator(false);
                }

                preloadNextShortIfAllowed();
            }
        });

        videoView.setOnErrorListener(new MediaPlayer.OnErrorListener() {
            @Override
            public boolean onError(MediaPlayer mp, int what, int extra) {
                if (isDestroyedFlag) return true;
                mainHandler.removeCallbacks(prepareTimeoutRunnable);
                isVideoPrepared = false;
                mainHandler.removeCallbacks(progressRunnable);
                handlePlaybackFailure();
                return true;
            }
        });
    }

    private void handlePlaybackFailure() {
        if (isDestroyedFlag) return;
        mainHandler.removeCallbacks(prepareTimeoutRunnable);
        mainHandler.removeCallbacks(progressRunnable);
        isVideoPrepared = false;
        String currentId = getCurrentVideoId();
        if (activeStreamHost != null && activeStreamHost.length() > 0) {
            failedHostsForCurrent.add(activeStreamHost);
        } else if (activeStreamUrl != null && activeStreamUrl.length() > 0) {
            String parsedHost = extractHost(activeStreamUrl);
            if (parsedHost != null && parsedHost.length() > 0) {
                failedHostsForCurrent.add(parsedHost);
            }
        }
        preloadedUrls.remove(currentId);
        streamHostByVideoId.remove(currentId);
        activeStreamUrl = null;
        activeStreamHost = null;

        if (!autoRetriedCurrent) {
            autoRetriedCurrent = true;
            forcedInstance = null;
            playCurrentItem(true);
            return;
        }
        loadingView.setVisibility(View.GONE);
        errorText.setText(R.string.shorts_error_stream);
        errorOverlay.setVisibility(View.VISIBLE);
    }

    private static String extractHost(String url) {
        if (url == null || url.length() == 0) return null;
        try {
            return Uri.parse(url).getHost();
        } catch (Exception ignored) {
            return null;
        }
    }

    private void setupGestures() {
        final GestureDetector detector = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onDown(MotionEvent e) {
                return true;
            }

            @Override
            public boolean onSingleTapConfirmed(MotionEvent e) {
                togglePlayPause();
                return true;
            }

            @Override
            public boolean onFling(MotionEvent e1, MotionEvent e2, float velocityX, float velocityY) {
                if (e1 == null || e2 == null) return false;
                float diffY = e2.getY() - e1.getY();
                float diffX = e2.getX() - e1.getX();
                if (Math.abs(diffY) > Math.abs(diffX)
                        && Math.abs(diffY) > SWIPE_MIN_DISTANCE_PX
                        && Math.abs(velocityY) > SWIPE_MIN_VELOCITY_PX) {
                    if (diffY < 0) {
                        moveToIndex(currentIndex + 1);
                    } else {
                        moveToIndex(currentIndex - 1);
                    }
                    return true;
                }
                return false;
            }
        });

        playerContainer.setOnTouchListener(new View.OnTouchListener() {
            @Override
            public boolean onTouch(View v, MotionEvent event) {
                return detector.onTouchEvent(event);
            }
        });
    }

    private void loadInitialFeed() {
        if (isLoadingFeed) return;
        isLoadingFeed = true;
        currentPage = 1;
        hasMorePages = true;
        endOfFeedToastShown = false;
        stopAndResetPlayer();
        items.clear();
        loadingView.setVisibility(View.VISIBLE);
        errorOverlay.setVisibility(View.GONE);

        feedExecutor.execute(new Runnable() {
            @Override
            public void run() {
                List<ShortVideoItem> loaded = null;
                Exception error = null;
                try {
                    loaded = DiscoveryRepository.loadShorts(1);
                } catch (Exception e) {
                    error = e;
                }

                final List<ShortVideoItem> finalLoaded = loaded;
                final Exception finalError = error;

                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        isLoadingFeed = false;
                        if (isDestroyedFlag || !config.isShortsEnabled()) return;
                        if (finalError != null || finalLoaded == null || finalLoaded.isEmpty()) {
                            loadingView.setVisibility(View.GONE);
                            errorText.setText(finalError != null ? R.string.shorts_error_load : R.string.shorts_empty);
                            errorOverlay.setVisibility(View.VISIBLE);
                            return;
                        }
                        items.clear();
                        items.addAll(finalLoaded);
                        currentIndex = 0;
                        autoRetriedCurrent = false;
                        failedHostsForCurrent.clear();
                        playCurrentItem(false);
                        loadNextPageIfNeeded();
                    }
                });
            }
        });
    }

    private void loadNextPageIfNeeded() {
        if (isLoadingFeed || !hasMorePages || items.isEmpty()) return;
        if (currentIndex < items.size() - 3) return;

        isLoadingFeed = true;
        final int nextPage = currentPage + 1;
        feedExecutor.execute(new Runnable() {
            @Override
            public void run() {
                List<ShortVideoItem> more = null;
                try {
                    more = DiscoveryRepository.loadShorts(nextPage);
                } catch (Exception ignored) {}

                final List<ShortVideoItem> finalMore = more;
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        isLoadingFeed = false;
                        if (isDestroyedFlag) return;
                        if (finalMore == null || finalMore.isEmpty()) {
                            hasMorePages = false;
                            if (!endOfFeedToastShown) {
                                endOfFeedToastShown = true;
                                Toast.makeText(ShortsActivity.this, R.string.shorts_end_reached, Toast.LENGTH_SHORT).show();
                            }
                            return;
                        }
                        int added = 0;
                        for (int i = 0; i < finalMore.size(); i++) {
                            ShortVideoItem candidate = finalMore.get(i);
                            if (candidate != null && candidate.video != null && !containsVideoId(candidate.video.id)) {
                                items.add(candidate);
                                added++;
                            }
                        }
                        if (added > 0) {
                            currentPage = nextPage;
                            updateNavButtonStates();
                            updateMetaDisplay();
                        } else {
                            hasMorePages = false;
                            if (!endOfFeedToastShown) {
                                endOfFeedToastShown = true;
                                Toast.makeText(ShortsActivity.this, R.string.shorts_end_reached, Toast.LENGTH_SHORT).show();
                            }
                        }
                    }
                });
            }
        });
    }

    private boolean containsVideoId(String videoId) {
        if (videoId == null) return false;
        for (int i = 0; i < items.size(); i++) {
            ShortVideoItem item = items.get(i);
            if (item != null && item.video != null && videoId.equals(item.video.id)) {
                return true;
            }
        }
        return false;
    }

    private void moveToIndex(int targetIndex) {
        if (items.isEmpty()) return;
        if (targetIndex < 0 || targetIndex >= items.size()) {
            return;
        }
        recordCurrentWatchHistory();
        currentIndex = targetIndex;
        autoRetriedCurrent = false;
        forcedInstance = null;
        failedHostsForCurrent.clear();

        AlphaAnimation fade = new AlphaAnimation(0.55f, 1.0f);
        fade.setDuration(220);
        if (metaContainer != null) metaContainer.startAnimation(fade);

        playCurrentItem(false);
        loadNextPageIfNeeded();
    }

    private void stopAndResetPlayer() {
        playbackToken++;
        isResolvingStream = false;
        activeStreamUrl = null;
        activeStreamHost = null;
        mainHandler.removeCallbacks(prepareTimeoutRunnable);
        mainHandler.removeCallbacks(progressRunnable);
        isVideoPrepared = false;
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (videoView != null) {
            try {
                videoView.stopPlayback();
                videoView.setVideoURI(null);
            } catch (Exception ignored) {}
            videoView.setVideoDimensions(0, 0);
        }
        if (posterImage != null) {
            posterImage.setVisibility(View.VISIBLE);
        }
        if (playbackProgress != null) {
            playbackProgress.setProgress(0);
        }
    }

    private void playCurrentItem(final boolean bypassPreloadCache) {
        if (items.isEmpty() || currentIndex < 0 || currentIndex >= items.size()) return;

        stopAndResetPlayer();
        final int activeToken = playbackToken;
        final ShortVideoItem item = items.get(currentIndex);
        final VideoInfo video = item.video;

        updateMetaDisplay();
        updateNavButtonStates();
        loadPosterAndAvatar(video);
        refreshCurrentLikeAndSubscriptionState(video);

        loadingView.setVisibility(View.VISIBLE);
        errorOverlay.setVisibility(View.GONE);

        final String cachedUrl = !bypassPreloadCache ? preloadedUrls.get(video.id) : null;
        if (cachedUrl != null && cachedUrl.length() > 0 && forcedInstance == null) {
            activeStreamUrl = cachedUrl;
            activeStreamHost = streamHostByVideoId.get(video.id);
            startPlaybackUri(cachedUrl, activeToken);
            return;
        }

        final VideoStream specificInstance = forcedInstance;
        final String targetQuality = config.isShortsDataSaver()
                ? "360"
                : normalizeQuality(config.getPreferredQuality());
        final Set<String> excludedHosts = new HashSet<String>(failedHostsForCurrent);
        isResolvingStream = true;

        streamExecutor.execute(new Runnable() {
            @Override
            public void run() {
                String resolvedUrl = null;
                String resolvedHost = null;
                Exception error = null;
                try {
                    VideoStream[] winner = new VideoStream[1];
                    resolvedUrl = resolveStreamUrl(video.id, targetQuality, specificInstance, excludedHosts, winner);
                    if (winner[0] != null) {
                        resolvedHost = winner[0].getHost();
                    }
                } catch (Exception e) {
                    error = e;
                }

                final String finalUrl = resolvedUrl;
                final String finalHost = resolvedHost;
                final Exception finalError = error;

                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (isDestroyedFlag || activeToken != playbackToken) return;
                        isResolvingStream = false;
                        if (finalError != null || finalUrl == null || finalUrl.length() == 0) {
                            loadingView.setVisibility(View.GONE);
                            errorText.setText(R.string.shorts_error_stream);
                            errorOverlay.setVisibility(View.VISIBLE);
                            return;
                        }
                        activeStreamUrl = finalUrl;
                        activeStreamHost = finalHost;
                        preloadedUrls.put(video.id, finalUrl);
                        if (finalHost != null && finalHost.length() > 0) {
                            streamHostByVideoId.put(video.id, finalHost);
                        }
                        startPlaybackUri(finalUrl, activeToken);
                    }
                });
            }
        });
    }

    private static String normalizeQuality(String quality) {
        if (quality == null || quality.trim().length() == 0) return "360";
        return quality.trim();
    }

    private String resolveStreamUrl(
            String videoId,
            String preferredQuality,
            VideoStream specificInstance,
            Set<String> excludedHosts,
            VideoStream[] winnerOut) throws Exception {
        String quality = normalizeQuality(preferredQuality);
        if (specificInstance != null) {
            String url = specificInstance.getVideoUrl(videoId, quality, SHORTS_STREAM_TIMEOUT_MS);
            if (winnerOut != null && winnerOut.length > 0) winnerOut[0] = specificInstance;
            return url;
        }
        try {
            return Manager.getInstance().getVideoUrl(
                    videoId, quality, SHORTS_STREAM_TIMEOUT_MS, winnerOut, null, excludedHosts);
        } catch (Exception primaryErr) {
            if (!"360".equals(quality)) {
                return Manager.getInstance().getVideoUrl(
                        videoId, "360", SHORTS_STREAM_TIMEOUT_MS, winnerOut, null, excludedHosts);
            }
            throw primaryErr;
        }
    }

    private void startPlaybackUri(String streamUrl, int expectedToken) {
        if (isDestroyedFlag || expectedToken != playbackToken || videoView == null) return;
        mainHandler.removeCallbacks(prepareTimeoutRunnable);
        mainHandler.postDelayed(prepareTimeoutRunnable, STREAM_PREPARE_TIMEOUT_MS);
        try {
            videoView.setVideoURI(Uri.parse(streamUrl));
        } catch (Exception e) {
            mainHandler.removeCallbacks(prepareTimeoutRunnable);
            handlePlaybackFailure();
        }
    }

    private void preloadNextShortIfAllowed() {
        if (!config.isShortsPreloadNext() || config.isShortsDataSaver()) return;
        int nextIdx = currentIndex + 1;
        if (nextIdx >= items.size()) return;
        final ShortVideoItem nextItem = items.get(nextIdx);
        if (nextItem == null || nextItem.video == null || nextItem.video.id == null) return;
        final String nextId = nextItem.video.id;
        if (preloadedUrls.containsKey(nextId)) return;

        final String quality = normalizeQuality(config.getPreferredQuality());
        preloadExecutor.execute(new Runnable() {
            @Override
            public void run() {
                if (isDestroyedFlag || preloadedUrls.containsKey(nextId)) return;
                try {
                    VideoStream[] winner = new VideoStream[1];
                    String url = resolveStreamUrl(nextId, quality, null, null, winner);
                    if (url != null && url.length() > 0) {
                        preloadedUrls.put(nextId, url);
                        if (winner[0] != null && winner[0].getHost() != null) {
                            streamHostByVideoId.put(nextId, winner[0].getHost());
                        }
                    }
                } catch (Exception ignored) {}
            }
        });
    }

    private void togglePlayPause() {
        if (videoView == null || !isVideoPrepared) return;
        try {
            if (videoView.isPlaying()) {
                videoView.pause();
                mainHandler.removeCallbacks(progressRunnable);
                getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                flashPlayPauseIndicator(false);
            } else {
                videoView.start();
                if (posterImage != null) posterImage.setVisibility(View.GONE);
                getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                startProgressUpdates();
                flashPlayPauseIndicator(true);
            }
        } catch (Exception ignored) {}
    }

    private void flashPlayPauseIndicator(boolean playing) {
        if (playPauseIndicator == null || playPauseIcon == null) return;
        playPauseIcon.setImageResource(playing ? R.drawable.ic_orca_pause : R.drawable.ic_orca_play);
        playPauseIndicator.setVisibility(View.VISIBLE);
        mainHandler.removeCallbacks(hideIndicatorRunnable);
        if (playing) {
            mainHandler.postDelayed(hideIndicatorRunnable, 650);
        }
    }

    private void startProgressUpdates() {
        mainHandler.removeCallbacks(progressRunnable);
        mainHandler.post(progressRunnable);
    }

    private void updateProgressBar() {
        if (videoView == null || playbackProgress == null || !isVideoPrepared) return;
        try {
            int duration = videoView.getDuration();
            int pos = videoView.getCurrentPosition();
            if (duration > 0 && pos >= 0) {
                int progress = Math.min(1000, Math.max(0, (int) ((pos * 1000L) / duration)));
                playbackProgress.setProgress(progress);
            }
        } catch (Exception ignored) {}
    }

    private void updateMetaDisplay() {
        if (items.isEmpty() || currentIndex < 0 || currentIndex >= items.size()) return;
        VideoInfo v = items.get(currentIndex).video;
        if (titleView != null) {
            titleView.setText(v.title != null ? v.title : "");
        }
        if (channelNameView != null) {
            channelNameView.setText(v.channel != null && v.channel.length() > 0 ? v.channel : getString(R.string.app_name));
        }
        if (metaView != null) {
            StringBuilder sb = new StringBuilder();
            if (v.views > 0) {
                sb.append(getString(R.string.views, Utils.formatNumber(this, v.views)));
            }
            if (v.duration != null && v.duration.length() > 0) {
                if (sb.length() > 0) sb.append(" · ");
                sb.append(v.duration);
            }
            if (sb.length() > 0) sb.append(" · ");
            sb.append(currentIndex + 1).append(" / ").append(items.size());
            metaView.setText(sb.toString());
        }
    }

    private void updateNavButtonStates() {
        if (prevBtn != null) {
            boolean hasPrev = currentIndex > 0;
            prevBtn.setEnabled(hasPrev);
            prevBtn.setAlpha(hasPrev ? 1.0f : 0.35f);
        }
        if (nextBtn != null) {
            boolean hasNext = currentIndex < items.size() - 1;
            nextBtn.setEnabled(hasNext);
            nextBtn.setAlpha(hasNext ? 1.0f : 0.35f);
        }
    }

    private void loadPosterAndAvatar(VideoInfo video) {
        if (posterImage != null) {
            posterImage.setImageBitmap(null);
            if (video.thumbnail != null && video.thumbnail.length() > 0) {
                ImageLoader.loadImage(video.thumbnail, posterImage);
            }
        }
        if (channelAvatar != null) {
            channelAvatar.setImageBitmap(null);
            ChannelIconResolver.loadInto(channelAvatar, video.channelId, video.channelThumbnail, null);
        }
    }

    private void refreshCurrentLikeAndSubscriptionState(final VideoInfo video) {
        if (video == null) return;
        currentLikedLocal = OrcaDatabaseManager.isInitialized()
                && OrcaDatabaseManager.getInstance().hasInteraction(video.id, OrcaDatabaseManager.INTERACTION_LIKE);
        updateLikeButtonUi();

        boolean hasChannelId = video.channelId != null && video.channelId.length() > 0;
        subscribeBtn.setVisibility(hasChannelId ? View.VISIBLE : View.GONE);
        if (!hasChannelId) {
            currentSubscribed = false;
            return;
        }

        boolean localSub = OrcaDatabaseManager.isInitialized()
                && OrcaDatabaseManager.getInstance().isLocallySubscribed(video.channelId);
        currentSubscribed = localSub;
        subscribeBtn.setText(localSub ? R.string.subscribed : R.string.subscribe);

        if (isLoggedIn()) {
            feedExecutor.execute(new Runnable() {
                @Override
                public void run() {
                    try {
                        Account account = AuthManager.getInstance().getAccount();
                        Auth auth = AuthManager.getInstance().getAuth();
                        if (account == null || auth == null) return;
                        final boolean remoteSub = auth.isSubscribed(account, video.channelId);
                        runOnUiThread(new Runnable() {
                            @Override
                            public void run() {
                                if (isDestroyedFlag || !video.id.equals(getCurrentVideoId())) return;
                                boolean combined = remoteSub || (OrcaDatabaseManager.isInitialized()
                                        && OrcaDatabaseManager.getInstance().isLocallySubscribed(video.channelId));
                                currentSubscribed = combined;
                                subscribeBtn.setText(combined ? R.string.subscribed : R.string.subscribe);
                            }
                        });
                    } catch (Exception ignored) {}
                }
            });
        }
    }

    private void updateLikeButtonUi() {
        if (likeBtn == null) return;
        int color = getResources().getColor(currentLikedLocal ? R.color.orca_accent : R.color.orca_text_secondary);
        likeBtn.setColorFilter(color);
        if (likeLabel != null) {
            likeLabel.setText(currentLikedLocal ? R.string.liked : R.string.like);
        }
    }

    private void toggleLikeCurrent() {
        if (items.isEmpty() || currentIndex < 0 || currentIndex >= items.size()) return;
        final VideoInfo video = items.get(currentIndex).video;
        final boolean nextLiked = !currentLikedLocal;
        currentLikedLocal = nextLiked;
        updateLikeButtonUi();

        if (OrcaDatabaseManager.isInitialized()) {
            BehaviorAnalyzer analyzer = BehaviorAnalyzer.getDefault();
            if (nextLiked) {
                OrcaDatabaseManager.getInstance().recordInteractionAsync(
                        video.id, OrcaDatabaseManager.INTERACTION_LIKE, video.channel, "shorts");
                if (analyzer != null) {
                    analyzer.recordVideoInteractionAsync(BehaviorAnalyzer.EVENT_VIDEO_LIKED,
                            video.id, video.channelId, video.channel, video.title, "shorts", "shorts");
                }
            } else {
                OrcaDatabaseManager.getInstance().removeInteractionAsync(
                        video.id, OrcaDatabaseManager.INTERACTION_LIKE);
            }
        }

        if (isLoggedIn()) {
            feedExecutor.execute(new Runnable() {
                @Override
                public void run() {
                    try {
                        Account account = AuthManager.getInstance().getAccount();
                        Auth auth = AuthManager.getInstance().getAuth();
                        if (account != null && auth != null) {
                            auth.rateVideo(account, video.id, nextLiked ? 1 : 0);
                        }
                    } catch (Exception ignored) {}
                }
            });
        } else {
            Toast.makeText(
                    this,
                    nextLiked ? R.string.shorts_like_saved_local : R.string.shorts_like_removed_local,
                    Toast.LENGTH_SHORT
            ).show();
        }
    }

    private void toggleSubscribeCurrent() {
        if (items.isEmpty() || currentIndex < 0 || currentIndex >= items.size()) return;
        final VideoInfo video = items.get(currentIndex).video;
        if (video.channelId == null || video.channelId.length() == 0) return;

        final boolean targetSubscribe = !currentSubscribed;
        final String displayName = (video.channel != null && video.channel.length() > 0)
                ? video.channel : video.channelId;

        currentSubscribed = targetSubscribe;
        subscribeBtn.setText(targetSubscribe ? R.string.subscribed : R.string.subscribe);

        if (OrcaDatabaseManager.isInitialized()) {
            SubscriptionManager subManager = SubscriptionManager.getDefault();
            BehaviorAnalyzer analyzer = BehaviorAnalyzer.getDefault();
            if (targetSubscribe) {
                if (subManager != null) {
                    subManager.subscribe(video.channelId, displayName, video.channelThumbnail, 0);
                }
                OrcaDatabaseManager.getInstance().recordInteractionAsync(
                        video.id, OrcaDatabaseManager.INTERACTION_SUBSCRIBE, displayName, "shorts");
                if (analyzer != null) {
                    analyzer.recordChannelSubscriptionChangeAsync(true, video.channelId, displayName, "shorts");
                }
                Toast.makeText(this, getString(R.string.subs_channel_added, displayName), Toast.LENGTH_SHORT).show();
            } else {
                if (subManager != null) {
                    subManager.unsubscribe(video.channelId);
                }
                OrcaDatabaseManager.getInstance().removeInteractionAsync(
                        video.id, OrcaDatabaseManager.INTERACTION_SUBSCRIBE);
                if (analyzer != null) {
                    analyzer.recordChannelSubscriptionChangeAsync(false, video.channelId, displayName, "shorts");
                }
                Toast.makeText(this, getString(R.string.subs_channel_removed, displayName), Toast.LENGTH_SHORT).show();
            }
        }

        if (isLoggedIn()) {
            feedExecutor.execute(new Runnable() {
                @Override
                public void run() {
                    try {
                        Account account = AuthManager.getInstance().getAccount();
                        Auth auth = AuthManager.getInstance().getAuth();
                        if (account != null && auth != null) {
                            auth.manageSubscription(account, video.channelId, targetSubscribe);
                        }
                    } catch (Exception ignored) {}
                }
            });
        }
    }

    private void openCommentsDialog() {
        if (items.isEmpty() || currentIndex < 0 || currentIndex >= items.size()) return;
        final VideoInfo video = items.get(currentIndex).video;

        FrameLayout container = new FrameLayout(this);
        int pad = (int) (12 * getResources().getDisplayMetrics().density);
        container.setPadding(pad, pad, pad, pad);

        final ProgressBar spinner = new ProgressBar(this);
        FrameLayout.LayoutParams spinnerLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        spinnerLp.gravity = android.view.Gravity.CENTER;
        container.addView(spinner, spinnerLp);

        final TextView emptyMsg = new TextView(this);
        emptyMsg.setText(R.string.no_comments);
        emptyMsg.setTextColor(getResources().getColor(R.color.orca_text_secondary));
        emptyMsg.setGravity(android.view.Gravity.CENTER);
        emptyMsg.setVisibility(View.GONE);
        container.addView(emptyMsg);

        final ListView listView = new ListView(this);
        listView.setDivider(new android.graphics.drawable.ColorDrawable(getResources().getColor(R.color.orca_divider)));
        listView.setDividerHeight(1);
        listView.setVisibility(View.GONE);
        container.addView(listView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                (int) (360 * getResources().getDisplayMetrics().density)));

        final AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(R.string.comments)
                .setView(container)
                .setPositiveButton(android.R.string.ok, null)
                .create();
        dialog.show();

        feedExecutor.execute(new Runnable() {
            @Override
            public void run() {
                List<Comment> comments = null;
                try {
                    Metadata meta = Manager.getInstance().getMetadata();
                    comments = meta.getComments(video.id);
                } catch (Exception ignored) {}

                final List<Comment> finalComments = comments;
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (isDestroyedFlag || !dialog.isShowing()) return;
                        spinner.setVisibility(View.GONE);
                        if (finalComments == null || finalComments.isEmpty()) {
                            emptyMsg.setVisibility(View.VISIBLE);
                            return;
                        }
                        listView.setVisibility(View.VISIBLE);
                        listView.setAdapter(new ShortsCommentsAdapter(ShortsActivity.this, finalComments));
                    }
                });
            }
        });
    }

    private void shareCurrentShort() {
        if (items.isEmpty() || currentIndex < 0 || currentIndex >= items.size()) return;
        VideoInfo video = items.get(currentIndex).video;
        try {
            if (OrcaDatabaseManager.isInitialized()) {
                OrcaDatabaseManager.getInstance().recordInteractionAsync(
                        video.id, OrcaDatabaseManager.INTERACTION_SHARE, video.channel, "shorts");
            }
            startActivity(Intent.createChooser(
                    new Intent(Intent.ACTION_SEND)
                            .setType("text/plain")
                            .putExtra(Intent.EXTRA_TEXT, "https://youtu.be/" + video.id)
                            .putExtra(Intent.EXTRA_SUBJECT, video.title != null ? video.title : ""),
                    getString(R.string.share)));
        } catch (android.content.ActivityNotFoundException ignored) {}
    }

    private void openCurrentChannel() {
        if (items.isEmpty() || currentIndex < 0 || currentIndex >= items.size()) return;
        VideoInfo video = items.get(currentIndex).video;
        if (video.channelId != null && video.channelId.length() > 0) {
            Intent intent = new Intent(this, ChannelActivity.class);
            intent.putExtra("ID", video.channelId);
            startActivity(intent);
        }
    }

    private void showMoreMenu() {
        if (items.isEmpty() || currentIndex < 0 || currentIndex >= items.size()) return;
        final VideoInfo video = items.get(currentIndex).video;
        CharSequence[] options = new CharSequence[] {
                getString(R.string.shorts_open_full_player),
                getString(R.string.shorts_refresh),
                getString(R.string.shorts_select_instance),
                getString(R.string.copy_link),
                getString(R.string.shorts_open_settings)
        };
        new AlertDialog.Builder(this)
                .setItems(options, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        if (which == 0) {
                            recordCurrentWatchHistory();
                            Intent intent = new Intent(ShortsActivity.this, VideoActivity.class);
                            intent.putExtra("ID", video.id);
                            startActivity(intent);
                        } else if (which == 1) {
                            loadInitialFeed();
                        } else if (which == 2) {
                            showInstancePickerDialog();
                        } else if (which == 3) {
                            android.text.ClipboardManager clipboard =
                                    (android.text.ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                            if (clipboard != null) {
                                clipboard.setText("https://youtu.be/" + video.id);
                                Toast.makeText(ShortsActivity.this, R.string.link_copied, Toast.LENGTH_SHORT).show();
                            }
                        } else if (which == 4) {
                            Intent intent = new Intent(ShortsActivity.this, SettingsActivity.class);
                            intent.putExtra(SettingsActivity.EXTRA_START_PAGE, SettingsActivity.PAGE_SHORTS);
                            startActivity(intent);
                        }
                    }
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void showInstancePickerDialog() {
        final List<Manager.InstanceInfo> instances = Manager.getInstance().videoInstancesInfo();
        if (instances.isEmpty()) return;
        CharSequence[] labels = new CharSequence[instances.size()];
        for (int i = 0; i < instances.size(); i++) {
            Manager.InstanceInfo info = instances.get(i);
            labels[i] = info.name + " (" + info.host + ")";
        }
        new AlertDialog.Builder(this)
                .setTitle(R.string.shorts_select_instance)
                .setItems(labels, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        forcedInstance = instances.get(which).instance;
                        autoRetriedCurrent = false;
                        playCurrentItem(true);
                    }
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void recordCurrentWatchHistory() {
        if (!OrcaDatabaseManager.isInitialized()) return;
        if (items.isEmpty() || currentIndex < 0 || currentIndex >= items.size()) return;
        VideoInfo video = items.get(currentIndex).video;
        long watchedSeconds = 0L;
        float completionPct = 0f;
        try {
            if (videoView != null && isVideoPrepared) {
                int posMs = Math.max(0, videoView.getCurrentPosition());
                int durMs = videoView.getDuration();
                watchedSeconds = posMs / 1000L;
                if (durMs > 0) {
                    completionPct = Math.min(100f, (posMs * 100f) / durMs);
                }
            }
        } catch (Exception ignored) {}
        if (watchedSeconds <= 0L && isVideoPrepared) {
            watchedSeconds = 1L;
        }
        if (watchedSeconds > 0L) {
            OrcaDatabaseManager.getInstance().recordWatchProgressAsync(
                    video.id, video.title, video.channel, "shorts", watchedSeconds, completionPct);
            BehaviorAnalyzer analyzer = BehaviorAnalyzer.getDefault();
            if (analyzer != null) {
                String session = "shorts-" + currentIndex;
                if (completionPct >= 30f) {
                    analyzer.recordWatchMilestoneAsync(video.id, video.channelId, video.channel,
                            video.title, "shorts", watchedSeconds, completionPct, "shorts", session);
                } else if (watchedSeconds <= 10L) {
                    analyzer.recordVideoSkippedAsync(video.id, video.channelId, video.channel,
                            video.title, "shorts", watchedSeconds, completionPct, "shorts", session);
                }
            }
        }
    }

    private String getCurrentVideoId() {
        if (items.isEmpty() || currentIndex < 0 || currentIndex >= items.size()) return "";
        return items.get(currentIndex).video.id;
    }

    private boolean isLoggedIn() {
        try {
            return AuthManager.getInstance().isLoggedIn();
        } catch (IllegalStateException e) {
            return false;
        }
    }

    private class ShortsCommentsAdapter extends ArrayAdapter<Comment> {
        ShortsCommentsAdapter(Context context, List<Comment> comments) {
            super(context, R.layout.item_comment, comments);
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            View row = convertView;
            if (row == null) {
                row = LayoutInflater.from(getContext()).inflate(R.layout.item_comment, parent, false);
            }
            final Comment comment = getItem(position);
            TextView channelTv = (TextView) row.findViewById(R.id.channel_title);
            TextView contentTv = (TextView) row.findViewById(R.id.content);
            TextView dateTv = (TextView) row.findViewById(R.id.date);
            ImageView avatarIv = (ImageView) row.findViewById(R.id.channel_thumbnail);

            if (comment != null) {
                channelTv.setText(comment.channel);
                contentTv.setText(comment.content);
                dateTv.setText(Utils.formatTimeAgo(getContext(), comment.publishedAt));
                avatarIv.setImageBitmap(null);
                ChannelIconResolver.loadInto(avatarIv, comment.channelId, comment.channelThumbnail, null);
                View.OnClickListener openCh = new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        if (comment.channelId != null && comment.channelId.length() > 0) {
                            Intent intent = new Intent(ShortsActivity.this, ChannelActivity.class);
                            intent.putExtra("ID", comment.channelId);
                            startActivity(intent);
                        }
                    }
                };
                channelTv.setOnClickListener(openCh);
                avatarIv.setOnClickListener(openCh);
            }
            return row;
        }
    }
}
