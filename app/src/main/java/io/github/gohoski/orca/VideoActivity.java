package io.github.gohoski.orca;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.PictureInPictureParams;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ActivityInfo;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.media.PlaybackParams;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.util.Log;
import android.util.TypedValue;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.WindowManager;
import android.view.KeyEvent;
import android.widget.ArrayAdapter;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.MediaController;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TabHost;
import android.widget.TabWidget;
import android.widget.TextView;
import android.widget.Toast;
import android.widget.VideoView;

import java.io.File;
import java.io.IOException;
import java.text.DateFormat;
import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Random;

import io.github.gohoski.orca.api.Auth;
import io.github.gohoski.orca.api.Codec;
import io.github.gohoski.orca.api.ContentUnavailableException;
import io.github.gohoski.orca.api.Conversion;
import io.github.gohoski.orca.api.Manager;
import io.github.gohoski.orca.api.Metadata;
import io.github.gohoski.orca.api.VideoStream;
import io.github.gohoski.orca.auth.AuthManager;
import io.github.gohoski.orca.config.Config;
import io.github.gohoski.orca.config.ConfigManager;
import io.github.gohoski.orca.data.Account;
import io.github.gohoski.orca.data.Comment;
import io.github.gohoski.orca.data.Video;
import io.github.gohoski.orca.data.VideoInfo;
import io.github.gohoski.orca.db.OrcaDatabaseManager;
import io.github.gohoski.orca.http.HttpClient;
import io.github.gohoski.orca.intelligence.BehaviorAnalyzer;
import io.github.gohoski.orca.ui.AdapterLinearLayout;
import io.github.gohoski.orca.ui.AspectRatioVideoView;
import io.github.gohoski.orca.ui.ChannelIconRefreshable;
import io.github.gohoski.orca.ui.CommentAdapter;
import io.github.gohoski.orca.ui.VideoAdapter;
import io.github.gohoski.orca.util.ChannelIconResolver;
import io.github.gohoski.orca.util.ImageLoader;
import io.github.gohoski.orca.util.LegacyTask;
import android.util.Rational;
import io.github.gohoski.orca.data.LocalSubscription;
import io.github.gohoski.orca.download.DownloadService;
import androidx.media3.common.Player;
import androidx.media3.common.Tracks;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.ui.PlayerView;
import io.github.gohoski.orca.player.OrcaInternalPlayer;
import io.github.gohoski.orca.player.OrcaPlaybackService;
import io.github.gohoski.orca.player.PlaybackErrorMapper;
import io.github.gohoski.orca.player.PlaybackResizeMode;
import io.github.gohoski.orca.player.PlaybackSource;
import io.github.gohoski.orca.player.PlaybackSpeed;
import io.github.gohoski.orca.player.StreamSourceResolver;
import io.github.gohoski.orca.player.TrackSelectionHelper;
import io.github.gohoski.orca.util.LocaleHelper;

@UnstableApi
public class VideoActivity extends Activity {
    String videoId;
    LinearLayout videoLayout;
    FrameLayout videoFrame;
    Context context;
    ImageView thumbnail, channelThumbnail, play;
    VideoView videoView;
    View relatedList, commentsList;
    ProgressBar relatedLoading, commentsLoading;
    ScrollView scrollView;
    View tabsScrollView;

    Video video;
    List<VideoInfo> relatedVideos = new ArrayList<VideoInfo>();
    List<Comment> comments = new ArrayList<Comment>();
    VideoAdapter relatedAdapter;
    CommentAdapter commentsAdapter;

    Metadata api;
    VideoStream videoStream;
    Config config;

    boolean relatedLoaded = false;
    boolean commentsLoaded = false;
    protected boolean isOpencore = OrcaApp.SDK < 8; // OpenCORE—multimedia framework used on Android <2.2—has some bugs that need to be catched, hence this boolean

    private LoadVideoTask loadVideoTask;
    private ResolveStreamTask resolveStreamTask;
    private DownloadVideoTask downloadVideoTask;
    private UserDownloadTask userDownloadTask;
    private RateVideoTask rateVideoTask;
    private LoadRatingTask loadRatingTask;
    private LoadSubscriptionTask loadSubscriptionTask;
    private SubscribeTask subscribeTask;

    private static final int MAX_STREAM_RETRIES = 3;
    private int streamRetryCount = 0;
    private LoadCommentsTask loadCommentsTask;
    private LoadRelatedTask loadRelatedTask;
    private LoadPersonalizedRelatedTask loadPersonalizedRelatedTask;

    // Retry Handler and Runnable to manage automated recovery on I/O errors (1, -1004)
    private Handler retryHandler = new Handler();
    private Runnable retryRunnable = null;

    // Restores the video box after handing playback to an external player,
    // since there is no internal onPrepared callback to bring it back
    private static final long EXTERNAL_PLAYER_RESTORE_DELAY = 3000;
    private Handler externalPlayerHandler = new Handler();
    private Runnable externalPlayerRestoreRunnable = new Runnable() {
        @Override
        public void run() {
            restoreVideoUI();
        }
    };

    private int videoPosition = 0;
    private boolean videoPlaying = false;
    private boolean videoPrepared = false;
    private String videoUrl = null;
    private boolean isUsingMetadataUrl = false;
    private boolean isTabletFullscreen = false;
    private boolean isFullscreenMode = false; // Unified field tracking active full screen state
    private boolean userExitedFullscreen = false;
    private boolean isVideoViewNeedsReload = true; // Tracks if VideoView lost its surface bounds
    private String resolvedQuality = null;
    private boolean isActivityStopped = false;
    private String behaviorSessionKey = "";
    private long playbackStartedAtMs = 0L;

    private boolean hasAddedToHistory = false;
    private String watchtimeToken = null;
    private boolean watchtimeReady = false;
    private int lastWatchtimePosition = 0;

    public static final String EXTRA_LOCAL_URI = "EXTRA_LOCAL_URI";
    public static final String EXTRA_LOCAL_TITLE = "EXTRA_LOCAL_TITLE";
    private static final int REQ_POST_NOTIFICATIONS = 2002;

    private Button likeButton;
    private View dislikeButton;
    private Button subscribeButton;
    private Button speedButton;
    private TextView timeTextView;
    private android.widget.SeekBar playerSeekBar;
    private ImageButton playerPlayPauseButton;
    private boolean userSeeking = false;
    private int currentRating = 0;
    private int displayedLikes = 0;
    private boolean ratingTaskRunning = false;
    private boolean isSubscribedState = false;
    private boolean localSubscribedState = false;
    private boolean subscriptionTaskRunning = false;
    private boolean authStateLoaded = false;

    private float playbackSpeed = PlaybackSpeed.DEFAULT_SPEED;
    private MediaPlayer activeMediaPlayer = null;
    private OrcaInternalPlayer internalPlayer = null;
    private PlayerView orcaPlayerView = null;
    private PlaybackSource currentPlaybackSource = null;
    private PlaybackResizeMode resizeMode = PlaybackResizeMode.FIT;
    private boolean hasAttemptedSourceRefresh = false;

    // ORCA Player Overlay references
    private View overlayRoot = null;
    private View overlayControls = null;
    private View overlayErrorPanel = null;
    private TextView overlayTitleText = null;
    private TextView overlayCurrentTimeText = null;
    private TextView overlayTotalTimeText = null;
    private TextView overlayErrorText = null;
    private android.widget.SeekBar overlaySeekBar = null;
    private ImageButton overlayPlayPauseBtn = null;
    private ImageButton overlayVolumeBtn = null;
    private Button overlaySpeedBtn = null;
    private Button overlayResizeBtn = null;
    private boolean overlayVisible = true;
    private boolean overlayUserSeeking = false;
    private final Handler overlayHideHandler = new Handler();
    private final Runnable overlayHideRunnable = new Runnable() {
        @Override
        public void run() {
            if (internalPlayer != null && internalPlayer.isPlaying()
                    && !internalPlayer.isBuffering() && !isErrorPanelVisible()) {
                setOverlayControlsVisible(false);
            }
        }
    };

    private AudioManager audioManager;
    private AudioFocusRequest audioFocusRequest;
    private boolean noisyReceiverRegistered = false;
    private boolean handingOffToBackground = false;
    private boolean localPlaybackMode = false;
    private String localPlaybackUri = null;
    private boolean resumedToastShown = false;

    private final AudioManager.OnAudioFocusChangeListener audioFocusListener =
            new AudioManager.OnAudioFocusChangeListener() {
                @Override
                public void onAudioFocusChange(int focusChange) {
                    if (internalPlayer != null) {
                        if (focusChange == AudioManager.AUDIOFOCUS_LOSS
                                || focusChange == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) {
                            if (internalPlayer.isPlaying()) {
                                videoPosition = (int) internalPlayer.getCurrentPosition();
                                internalPlayer.pause();
                            }
                        } else if (focusChange == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK) {
                            internalPlayer.setVolume(0.3f);
                        } else if (focusChange == AudioManager.AUDIOFOCUS_GAIN) {
                            internalPlayer.setVolume(1.0f);
                        }
                        return;
                    }
                    if (focusChange == AudioManager.AUDIOFOCUS_LOSS
                            || focusChange == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) {
                        if (videoView != null && videoPrepared) {
                            try {
                                if (videoView.isPlaying()) {
                                    videoPosition = videoView.getCurrentPosition();
                                    videoView.pause();
                                }
                            } catch (Exception ignored) {}
                        }
                    } else if (focusChange == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK) {
                        if (activeMediaPlayer != null && videoPrepared) {
                            try { activeMediaPlayer.setVolume(0.3f, 0.3f); } catch (Exception ignored) {}
                        }
                    } else if (focusChange == AudioManager.AUDIOFOCUS_GAIN) {
                        if (activeMediaPlayer != null && videoPrepared) {
                            try { activeMediaPlayer.setVolume(1.0f, 1.0f); } catch (Exception ignored) {}
                        }
                    }
                }
            };

    private final BroadcastReceiver becomingNoisyReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context ctx, Intent intent) {
            if (AudioManager.ACTION_AUDIO_BECOMING_NOISY.equals(intent.getAction())) {
                if (internalPlayer != null && internalPlayer.isPlaying()) {
                    videoPosition = (int) internalPlayer.getCurrentPosition();
                    internalPlayer.pause();
                    videoPlaying = false;
                } else if (videoView != null && videoPrepared) {
                    try {
                        if (videoView.isPlaying()) {
                            videoPosition = videoView.getCurrentPosition();
                            videoView.pause();
                            videoPlaying = false;
                        }
                    } catch (Exception ignored) {}
                }
            }
        }
    };

    private int videoBufferTimeout = 60000;

    private Handler systemUiHandler = new Handler();
    private Runnable hideSystemUiRunnable = new Runnable() {
        @Override
        public void run() {
            if (isTabletFullscreen || isFullscreenMode) {
                hideSystemUI();
            }
        }
    };

    @Override
    protected void attachBaseContext(Context newBase) {
        super.attachBaseContext(LocaleHelper.wrapContext(newBase));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        LocaleHelper.applyWindowLayoutDirection(this);
        setContentView(R.layout.activity_video);

        api = Manager.getInstance().getMetadata();
        config = ConfigManager.getInstance().getConfig();
        context = this;

        Intent intent = getIntent();
        Uri uri = intent.getData();
        if (uri == null) {
            String rawExtraId = intent.getStringExtra("ID");
            videoId = rawExtraId != null ? rawExtraId.trim() : null;
        } else {
            videoId = extractVideoIdFromUri(uri);
        }

        relatedAdapter = new VideoAdapter(this, R.layout.item_video, relatedVideos);

        commentsAdapter = new CommentAdapter(this, R.layout.item_comment, comments);

        ChannelIconResolver.OnIconResolvedListener iconListener = createChannelIconRefreshListener();
        relatedAdapter.setChannelIconResolveListener(iconListener);
        commentsAdapter.setChannelIconResolveListener(iconListener);

        setupViewReferences();
        setupAdapters();
        setupTabHost();
        // Hide the tabs panel initially so we don't start loading tabs before the main video loads
        View tabHost = findViewById(android.R.id.tabhost);
        if (tabHost != null) {
            tabHost.setVisibility(View.GONE);
        }

        // Apply orientation configuration
        if (isTablet()) {
            applyTabletLayout(getResources().getConfiguration().orientation);
        } else {
            View fsButton = findViewById(R.id.full_screen);
            if (fsButton != null) fsButton.setVisibility(View.GONE);
        }

        videoView.setVisibility(View.GONE);
        applyOpenCoreLayoutFix();
        setupClickListeners();
        setupScrollHandler();

        if (getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE && !isTablet()) {
            enterFullscreenMode();
        }

        audioManager = (AudioManager) getSystemService(AUDIO_SERVICE);
        registerNoisyReceiver();

        localPlaybackUri = intent.getStringExtra(EXTRA_LOCAL_URI);
        if (localPlaybackUri != null && localPlaybackUri.length() > 0) {
            localPlaybackMode = true;
            String localTitle = intent.getStringExtra(EXTRA_LOCAL_TITLE);
            findViewById(R.id.loading).setVisibility(View.GONE);
            videoLayout.setVisibility(View.VISIBLE);
            TextView titleView = (TextView) findViewById(R.id.title);
            if (titleView != null && localTitle != null) {
                titleView.setText(localTitle);
            }
            TextView viewsTv = (TextView) findViewById(R.id.views);
            if (viewsTv != null) {
                viewsTv.setText(R.string.downloads_state_completed);
            }
            View tabHostView = findViewById(android.R.id.tabhost);
            if (tabHostView != null) {
                tabHostView.setVisibility(View.GONE);
            }
            View downloadBtn = findViewById(R.id.btn_download);
            if (downloadBtn != null) downloadBtn.setVisibility(View.GONE);
            View likeBtn = findViewById(R.id.like);
            if (likeBtn != null) likeBtn.setVisibility(View.GONE);
            View dislikeBtn = findViewById(R.id.dislike);
            if (dislikeBtn != null) dislikeBtn.setVisibility(View.GONE);
            View channelRow = findViewById(R.id.channel);
            if (channelRow != null) channelRow.setVisibility(View.GONE);
            restoreSavedPlaybackPosition();
            videoUrl = localPlaybackUri;
            currentPlaybackSource = PlaybackSource.fromSingleUrl(localPlaybackUri, getString(R.string.downloads_title), true);
            updatePlaybackViaText(getString(R.string.downloads_title));
            if (overlayTitleText != null && localTitle != null) {
                overlayTitleText.setText(localTitle);
            }
            videoPlaying = true;
            showVideoLoadingUI();
            if (orcaPlayerView != null) orcaPlayerView.setVisibility(View.VISIBLE);
            attachVideoListeners();
            loadVideoUri(videoUrl);
            isVideoViewNeedsReload = false;
            return;
        }

        if (OrcaPlaybackService.isRunningFor(videoId)) {
            int bgPos = OrcaPlaybackService.consumeLatestPositionMs(videoId);
            if (bgPos > 0) {
                videoPosition = bgPos;
            }
            OrcaPlaybackService.stopService(this);
        } else {
            restoreSavedPlaybackPosition();
        }

        if (videoId == null || videoId.length() == 0) {
            Log.w("VideoActivity", "Playback error: stage=" + PlaybackErrorMapper.FailureStage.DETAILS_LOADING_FAILED
                    + " reason=missing_video_id");
            View loadingView = findViewById(R.id.loading);
            if (loadingView != null) loadingView.setVisibility(View.GONE);
            Toast.makeText(context, R.string.metadata_fail, Toast.LENGTH_SHORT).show();
            return;
        }

        if (VideoCache.hasValidMetadata(videoId)) {
            api = VideoCache.getMetadataInstance();
            onVideoDataLoaded(VideoCache.getVideo());
        } else {
            if (ImageLoader.isLowRam()) {
                VideoCache.clearAll();
            }
            loadVideoTask = new LoadVideoTask();
            loadVideoTask.execute(videoId);
        }
    }

    static String extractVideoIdFromUri(Uri uri) {
        if (uri == null) return null;
        String host = uri.getHost();
        String lowerHost = host != null ? host.toLowerCase(java.util.Locale.US) : "";
        String path = uri.getPath() != null ? uri.getPath() : "";
        String extracted = null;
        if (lowerHost.contains("youtube.com") || lowerHost.contains("youtube-nocookie.com")) {
            extracted = uri.getQueryParameter("v");
            if (extracted == null || extracted.trim().length() == 0) {
                if (path.startsWith("/shorts/")) {
                    extracted = path.substring("/shorts/".length());
                } else if (path.startsWith("/live/")) {
                    extracted = path.substring("/live/".length());
                } else if (path.startsWith("/embed/")) {
                    extracted = path.substring("/embed/".length());
                } else {
                    return null;
                }
            }
        } else {
            extracted = uri.getLastPathSegment();
        }
        if (extracted == null) return null;
        extracted = extracted.trim();
        int slash = extracted.indexOf('/');
        if (slash >= 0) extracted = extracted.substring(0, slash);
        int qmark = extracted.indexOf('?');
        if (qmark >= 0) extracted = extracted.substring(0, qmark);
        return extracted.length() > 0 ? extracted : null;
    }

    /**
     * Creates a shared fallback listener that reloads channel icons of visible rows
     * in the currently active tab once a background resolution completes.
     */
    private ChannelIconResolver.OnIconResolvedListener createChannelIconRefreshListener() {
        return new ChannelIconResolver.OnIconResolvedListener() {
            @Override
            public void onIconResolved(final String channelId, final String url) {
                if (url == null || url.length() == 0) return;
                TabHost tabHost = (TabHost) findViewById(android.R.id.tabhost);
                if (tabHost == null) return;
                String currentTab = tabHost.getCurrentTabTag();
                if ("related".equals(currentTab)) {
                    refreshChannelIcons(relatedAdapter, relatedList, relatedLoaded, channelId);
                } else if ("comments".equals(currentTab)) {
                    refreshChannelIcons(commentsAdapter, commentsList, commentsLoaded, channelId);
                }
            }
        };
    }

    /**
     * Reloads channel icons of all children of the given list that belong to the resolved channel.
     */
    private void refreshChannelIcons(ChannelIconRefreshable adapter, View listView, boolean loaded, String channelId) {
        if (!loaded || !(listView instanceof ViewGroup)) return;
        ViewGroup vg = (ViewGroup) listView;
        for (int i = 0; i < vg.getChildCount(); i++) {
            View child = vg.getChildAt(i);
            if (child != null) {
                adapter.updateChannelIconForView(child, channelId);
            }
        }
    }

    private void handleVideoClick(int position) {
        Intent intent = new Intent(context, VideoActivity.class);
        intent.putExtra("ID", relatedVideos.get(position).id);
        context.startActivity(intent);
    }

    private int lastScrollY = -1;
    private int lastTabsScrollY = -1;
    private int lastListHeight = -1;
    private Handler scrollHandler = new Handler();
    private Runnable scrollCheckRunnable = new Runnable() {
        @Override
        public void run() {
            boolean shouldCheck = false;
            if (scrollView != null) {
                int currentScrollY = scrollView.getScrollY();
                if (currentScrollY != lastScrollY || lastScrollY == -1) {
                    lastScrollY = currentScrollY;
                    shouldCheck = true;
                }
            }
            if (tabsScrollView != null) {
                int currentTabsScrollY = tabsScrollView.getScrollY();
                if (currentTabsScrollY != lastTabsScrollY || lastTabsScrollY == -1) {
                    lastTabsScrollY = currentTabsScrollY;
                    shouldCheck = true;
                }
            }
            int currentListHeight = 0;
            TabHost tabHost = (TabHost) findViewById(android.R.id.tabhost);
            if (tabHost != null) {
                String currentTab = tabHost.getCurrentTabTag();
                View activeView = null;
                if ("related".equals(currentTab) && relatedLoaded) {
                    activeView = relatedList;
                } else if ("comments".equals(currentTab) && commentsLoaded) {
                    activeView = commentsList;
                }
                if (activeView != null) currentListHeight = activeView.getHeight();
            }
            if (currentListHeight != lastListHeight || lastListHeight == -1) {
                lastListHeight = currentListHeight;
                shouldCheck = true;
            }
            if (shouldCheck) checkVisibleItems();
            scrollHandler.postDelayed(this, 100);
        }
    };

    /**
     * Identifies exactly which views are on the screen and loads their images.
     */
    private void checkVisibleItems() {
        TabHost tabHost = (TabHost) findViewById(android.R.id.tabhost);
        if (tabHost == null) return;

        String currentTab = tabHost.getCurrentTabTag();
        View activeView = null;

        if ("related".equals(currentTab) && relatedLoaded) {
            activeView = relatedList;
        } else if ("comments".equals(currentTab) && commentsLoaded) {
            activeView = commentsList;
        }

        if (activeView instanceof AdapterLinearLayout) {
            AdapterLinearLayout activeList = (AdapterLinearLayout) activeView;
            if (activeList.getChildCount() == 0) return;

            // Find the outermost ScrollView ancestor of the active list.
            // In portrait, this will traverse past the inner tabs_scroll_view and select scroll_view.
            // In landscape, scroll_view is in a sibling branch, so it selects tabs_scroll_view.
            ScrollView activeScrollView = null;
            ViewParent parent = activeList.getParent();
            while (parent != null) {
                if (parent instanceof ScrollView) {
                    activeScrollView = (ScrollView) parent;
                }
                parent = parent.getParent();
            }

            if (activeScrollView == null || activeScrollView.getHeight() == 0) return;

            int visibleTop = activeScrollView.getScrollY();
            int visibleBottom = visibleTop + activeScrollView.getHeight();

            for (int i = 0; i < activeList.getChildCount(); i++) {
                View child = activeList.getChildAt(i);
                // Prevent zero-height unlaid-out children from prematurely evaluating as visible
                if (child == null || child.getHeight() == 0) continue;

                // Calculate the child's top position relative to the selected activeScrollView
                int childTop = 0;
                View curr = child;
                while (curr != null && curr != activeScrollView) {
                    childTop += curr.getTop();
                    ViewParent currParent = curr.getParent();
                    if (currParent instanceof View) {
                        curr = (View) currParent;
                    } else {
                        curr = null;
                    }
                }

                int childBottom = childTop + child.getHeight();

                if (childBottom > visibleTop && childTop < visibleBottom) {
                    if ("related".equals(currentTab)) {
                        relatedAdapter.loadImagesForView(child);
                    } else {
                        commentsAdapter.loadImagesForView(child);
                    }
                } else {
                    // Free native memory when items scroll off-screen
                    if ("related".equals(currentTab)) {
                        relatedAdapter.resetImageView(child);
                    } else {
                        commentsAdapter.resetImageView(child);
                    }
                }
            }
        }
    }

    private static final int POSITION_TRACK_INTERVAL = 1000;
    private Handler positionTrackHandler = new Handler();
    private Runnable positionTrackRunnable = new Runnable() {
        @Override
        public void run() {
            if (internalPlayer != null && internalPlayer.isInitialized()) {
                int pos = (int) internalPlayer.getCurrentPosition();
                int dur = (int) internalPlayer.getDuration();
                if (pos > 0) {
                    videoPosition = pos;
                }
                updateTimeReadout(Math.max(0, pos), Math.max(0, dur));
            } else if (videoView != null && videoPrepared) {
                try {
                    int pos = videoView.getCurrentPosition();
                    int dur = videoView.getDuration();
                    if (pos > 0) {
                        videoPosition = pos;
                    }
                    updateTimeReadout(Math.max(0, pos), Math.max(0, dur));
                } catch (Exception ignored) {}
            }
            positionTrackHandler.postDelayed(this, POSITION_TRACK_INTERVAL);
        }
    };

    private void startPositionTracking() {
        positionTrackHandler.removeCallbacks(positionTrackRunnable);
        positionTrackHandler.postDelayed(positionTrackRunnable, POSITION_TRACK_INTERVAL);
    }

    private void stopPositionTracking() {
        positionTrackHandler.removeCallbacks(positionTrackRunnable);
    }

    /**
     * Dynamically determines the video quality to request and sets the corresponding timeout.
     */
    private int getTimeoutForQuality(String quality) {
        if (video == null || "360".equals(quality)) {
            return 60000;
        } else {
            if (video.length < 1800) { // Shorter than 30 minutes
                return 180000;
            } else { // 30 minutes to 60 minutes
                return 360000;
            }
        }
    }
    private String determineQuality() {
        String quality = config.getPreferredQuality();
        if (quality == null) quality = "360";

        if (video == null) {
            videoBufferTimeout = 60000;
            return quality;
        }

        if (!"360".equals(quality)) {
            if (video.length > 3600) {
                quality = "360";
                Toast.makeText(context, R.string.long_360, Toast.LENGTH_LONG).show();
            }
        }

        videoBufferTimeout = getTimeoutForQuality(quality);
        return quality;
    }

    /**
     * Updates and displays the progress/loading label right as playback is initiated.
     */
    private void updateProgressMessage(String quality) {
        TextView progressView = (TextView) findViewById(R.id.video_progress);
        if (progressView != null) {
            if (quality == null) quality = "360";
            if (config.isConvertVideos()) {
                progressView.setText(R.string.conv_long);
                progressView.setVisibility(View.VISIBLE);
            } else if (!"360".equals(quality)) {
                progressView.setText(getString(R.string.hq_long, quality));
                progressView.setVisibility(View.VISIBLE);
            } else {
                progressView.setVisibility(View.GONE);
            }
        }
    }

    private void resetVideo() {
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        cancelVideoTimeout();
        stopPositionTracking();
        overlayHideHandler.removeCallbacks(overlayHideRunnable);
        if (internalPlayer != null) {
            internalPlayer.stop();
        }
        if (videoView != null) {
            videoView.stopPlayback();
            videoView.setVideoURI(null);
            videoView.setMediaController(null);
        }
        hideErrorPanel();
        if (overlayRoot != null) overlayRoot.setVisibility(View.GONE);
        if (orcaPlayerView != null) orcaPlayerView.setVisibility(View.GONE);
        videoPlaying = false;
        videoPrepared = false;
        videoUrl = null;
    }

    private void restoreVideoUI() {
        LinearLayout loading = (LinearLayout) findViewById(R.id.video_loading);
        if (loading != null) loading.setVisibility(View.GONE);
        if (play != null) play.setVisibility(View.VISIBLE);
        if (thumbnail != null) thumbnail.setVisibility(View.VISIBLE);
        TextView progressView = (TextView) findViewById(R.id.video_progress);
        if (progressView != null) progressView.setVisibility(View.GONE);
    }

    private void showVideoLoadingUI() {
        externalPlayerHandler.removeCallbacks(externalPlayerRestoreRunnable);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        View loading = findViewById(R.id.video_loading);
        if (loading != null) loading.setVisibility(View.VISIBLE);
        if (play != null) play.setVisibility(View.GONE);
        if (thumbnail != null) thumbnail.setVisibility(View.INVISIBLE); // Keep it INVISIBLE to maintain bounding box size
    }

    private VideoStream selectVideoStream(String quality) {
        List<VideoStream> targetList = "360".equals(quality)
                ? Manager.getInstance().getVideoInstances()
                : Manager.getInstance().getHqInstances();

        if (config.isConvertVideos()) {
            List<Conversion> conversions = Manager.getInstance().getConversion();
            List<VideoStream> convInstances = new ArrayList<VideoStream>();
            for (int i = 0; i < targetList.size(); i++) {
                VideoStream vs = targetList.get(i);
                if (vs instanceof Conversion && conversions.contains(vs)) {
                    convInstances.add(vs);
                }
            }
            if (!convInstances.isEmpty()) {
                targetList = convInstances;
            }
        }

        // Reuse the Metadata instance as the stream source whenever possible,
        // since it already served this video and can avoid a redundant request
        VideoStream metadataStream = Manager.getInstance().resolveVideoStream(api);
        if (metadataStream != null && targetList.contains(metadataStream)) {
            return metadataStream;
        }

        if (!targetList.isEmpty()) {
            return targetList.get(new Random().nextInt(targetList.size()));
        }
        return null;
    }

    private void playVideo() {
        if (video == null) return;
        streamRetryCount = 0;
        showVideoLoadingUI();
        new Handler().post(new Runnable() {
            @Override
            public void run() {
                final String runQuality = resolvedQuality != null ? resolvedQuality : "360";
                updateProgressMessage(runQuality);
                if (VideoCache.hasValidStream(videoId, runQuality)) {
                    String cachedUrl = VideoCache.getStreamUrl();
                    if (PlaybackSource.isValidPlayableUrl(cachedUrl)) {
                        videoUrl = cachedUrl;
                        videoStream = VideoCache.getVideoStreamInstance();
                        isUsingMetadataUrl = (videoStream == null);
                        currentPlaybackSource = null;
                        proceedPlay(videoUrl);
                        return;
                    } else {
                        Log.w("VideoActivity", "Playback error: stage=" + PlaybackErrorMapper.FailureStage.INVALID_STREAM_URL
                                + " reason=invalid_cached_stream");
                        VideoCache.clearStream();
                    }
                }
                boolean hasValidMetadataUrl = video.videoUrl != null && PlaybackSource.isValidPlayableUrl(video.videoUrl);
                if (config.isConvertVideos() || !"360".equals(runQuality) || !hasValidMetadataUrl) {
                    isUsingMetadataUrl = false;
                    currentPlaybackSource = null;
                    if (videoStream == null) videoStream = selectVideoStream(runQuality);
                    resolveStreamTask = new ResolveStreamTask(videoStream, runQuality);
                    resolveStreamTask.execute(videoId, runQuality);
                } else {
                    isUsingMetadataUrl = true;
                    currentPlaybackSource = null;
                    videoUrl = video.videoUrl;
                    VideoCache.putStream(videoId, videoUrl, "360", null);
                    proceedPlay(videoUrl);
                }
            }
        });
    }

    private boolean hasSoftwareKeys() {
        if (OrcaApp.SDK < 14) return false;
        try {
            // If the device has physical Menu and Back buttons, it does not use an on-screen nav bar.
            // This prevents the black bar glitch on devices like Samsung tablets.
            Class viewConfigurationClass = Class.forName("android.view.ViewConfiguration");
            android.view.ViewConfiguration viewConfig = (android.view.ViewConfiguration) viewConfigurationClass
                    .getMethod("get", Context.class).invoke(null, this);
            boolean hasMenuKey = ((Boolean) viewConfig.getClass().getMethod("hasPermanentMenuKey").invoke(viewConfig));
            Class keyCharacterMapClass = Class.forName("android.view.KeyCharacterMap");
            boolean hasBackKey = ((Boolean) keyCharacterMapClass.getMethod("deviceHasKey", int.class)
                    .invoke(null, KeyEvent.KEYCODE_BACK));
            return !hasMenuKey && !hasBackKey;
        } catch (Exception e) {
            return true;
        }
    }

    private void hideSystemUI() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                android.view.WindowInsetsController controller = getWindow().getInsetsController();
                if (controller != null) {
                    controller.setSystemBarsBehavior(
                            android.view.WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
                    controller.hide(android.view.WindowInsets.Type.systemBars());
                    return;
                }
            }
            View decorView = getWindow().getDecorView();
            if (OrcaApp.SDK >= 14) {
                int flags = 1 | 4; // SYSTEM_UI_FLAG_LOW_PROFILE | SYSTEM_UI_FLAG_FULLSCREEN
                if (hasSoftwareKeys()) {
                    flags |= 2; // SYSTEM_UI_FLAG_HIDE_NAVIGATION
                }
                if (OrcaApp.SDK >= 19) {
                    flags |= 4096; // SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                }
                decorView.getClass().getMethod("setSystemUiVisibility", int.class).invoke(decorView, flags);
            } else if (OrcaApp.SDK >= 11) {
                decorView.getClass().getMethod("setSystemUiVisibility", int.class).invoke(decorView, 1);
            }
        } catch (Exception ignored) {}
    }

    private void showSystemUI() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                android.view.WindowInsetsController controller = getWindow().getInsetsController();
                if (controller != null) {
                    controller.show(android.view.WindowInsets.Type.systemBars());
                    return;
                }
            }
            View decorView = getWindow().getDecorView();
            if (OrcaApp.SDK >= 11) {
                decorView.getClass().getMethod("setSystemUiVisibility", int.class).invoke(decorView, 0);
            }
        } catch (Exception ignored) {}
    }

    private void ensurePortraitVideoFrameHeight() {
        if (isFullscreenMode || videoFrame == null) return;
        videoFrame.post(new Runnable() {
            @Override
            public void run() {
                if (isFinishing() || isFullscreenMode || videoFrame == null) return;
                int w = videoFrame.getWidth();
                if (w > 0 && videoFrame.getHeight() < w / 3) {
                    ViewGroup.LayoutParams lp = videoFrame.getLayoutParams();
                    if (lp != null) {
                        lp.height = (w * 9) / 16;
                        videoFrame.setLayoutParams(lp);
                    }
                }
            }
        });
    }

    private void hideDummyTab() {
        // The dummy tab is only added on tablets running Android 3.0+ (see setupTabHost); elsewhere the first tab is a real one
        if (!isTablet() || OrcaApp.SDK < 11) return;
        final TabHost tabHost = (TabHost) findViewById(android.R.id.tabhost);
        if (tabHost != null && tabHost.getTabWidget() != null && tabHost.getTabWidget().getChildCount() > 0) {
            tabHost.getTabWidget().post(new Runnable() {
                @Override
                public void run() {
                    View dummyTab = tabHost.getTabWidget().getChildAt(0);
                    dummyTab.setVisibility(View.GONE);
                    ViewGroup.LayoutParams params = dummyTab.getLayoutParams();
                    if (params != null) {
                        params.width = 0;
                        params.height = 0;
                        dummyTab.setLayoutParams(params);
                    }
                }
            });
        }
    }

    private void applyOpenCoreLayoutFix() {
        if (isOpencore && videoView != null) {
            videoView.setVisibility(View.VISIBLE);
            FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.FILL_PARENT,
                    ViewGroup.LayoutParams.FILL_PARENT
            );
            params.gravity = android.view.Gravity.CENTER;
            videoView.setLayoutParams(params);
            videoView.requestLayout();
        }
    }

    private File getCachedVideoFile(String vId) {
        return VideoStorage.getVideoFile(this, vId);
    }

    private void updatePlaybackViaText(String host) {
        TextView playbackInfo = (TextView) findViewById(R.id.playback_info);
        if (playbackInfo != null) playbackInfo.setText(getString(R.string.playback_via, host));
    }

    /**
     * If the user is logged into a YouTube account, adds the current video to history
     */
    private void addToHistory() {
        if (hasAddedToHistory) return;
        try {
            if (AuthManager.getInstance().isLoggedIn()) {
                final Account account = AuthManager.getInstance().getAccount();
                final Auth auth = AuthManager.getInstance().getAuth();
                if (account != null && auth != null && videoId != null && videoId.length() > 0) {
                    hasAddedToHistory = true;
                    watchtimeReady = false;
                    watchtimeToken = null;
                    lastWatchtimePosition = 0;
                    new LegacyTask<Void, Void, Void>() {
                        @Override
                        protected Void doInBackground(Void... params) {
                            try {
                                watchtimeToken = auth.addToHistory(account, videoId);
                            } catch (Exception e) {
                                e.printStackTrace();
                            }
                            watchtimeReady = true;
                            return null;
                        }
                    }.execute();
                }
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    /**
     * Sends a watchtime update for the current video in the background.
     * Only the final report is sent (on completion/pause); there is no
     * periodic reporting during playback.
     *
     * @param positionMs current video position in milliseconds
     * @param isFinal true if this is the final report (pause/completion)
     */
    private void updateWatchtime(final int positionMs, final boolean isFinal) {
        try {
            if (!AuthManager.getInstance().isLoggedIn()) return;
            final Account account = AuthManager.getInstance().getAccount();
            final Auth auth = AuthManager.getInstance().getAuth();
            if (account == null || auth == null) return;
            if (videoId == null || videoId.length() == 0) return;
            if (!watchtimeReady) return;
            final String token = watchtimeToken;
            final String id = videoId;
            new LegacyTask<Void, Void, Void>() {
                @Override
                protected Void doInBackground(Void... params) {
                    try {
                        auth.updateWatchtime(account, id, positionMs, token, isFinal);
                    } catch (Exception e) {
                        e.printStackTrace();
                    }
                    return null;
                }
            }.execute();
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    private void recordLocalWatchHistory(int positionMs, int durationMs) {
        if (!OrcaDatabaseManager.isInitialized() || videoId == null || videoId.length() == 0) {
            return;
        }
        String title = video != null && video.title != null ? video.title : "";
        String channel = video != null && video.channel != null ? video.channel : "";
        String chId = video != null && video.channelId != null ? video.channelId : "";
        OrcaDatabaseManager.getInstance().savePlaybackPositionAsync(
                videoId, title, channel, "", Math.max(0L, positionMs), Math.max(0L, durationMs));
        if (durationMs > 0) {
            float pct = Math.min(100f, (Math.max(0, positionMs) * 100f) / durationMs);
            if (pct >= 30f) {
                BehaviorAnalyzer analyzer = BehaviorAnalyzer.getDefault();
                if (analyzer != null) {
                    analyzer.recordWatchMilestoneAsync(
                            videoId, chId, channel, title, "",
                            Math.max(0L, positionMs / 1000L), pct, "player",
                            behaviorSessionKey.length() > 0 ? behaviorSessionKey : "default");
                }
            }
        }
    }

    private void restoreSavedPlaybackPosition() {
        if (videoPosition > 0 || !OrcaDatabaseManager.isInitialized()
                || videoId == null || videoId.length() == 0) {
            return;
        }
        try {
            long savedMs = OrcaDatabaseManager.getInstance().getSavedPlaybackPositionMs(videoId);
            if (savedMs >= 3000L && savedMs < Integer.MAX_VALUE) {
                videoPosition = (int) savedMs;
            }
        } catch (Exception ignored) {}
    }

    private void updateTimeReadout(int posMs, int durMs) {
        if (timeTextView == null) {
            timeTextView = (TextView) findViewById(R.id.tv_player_time);
        }
        if (timeTextView != null) {
            String elapsed = Utils.formatDuration(Math.max(0, posMs / 1000));
            if (durMs > 0) {
                String total = Utils.formatDuration(Math.max(0, durMs / 1000));
                timeTextView.setText(elapsed + " / " + total);
            } else {
                timeTextView.setText(elapsed);
            }
        }
        if (playerSeekBar == null) {
            playerSeekBar = (android.widget.SeekBar) findViewById(R.id.player_seekbar);
        }
        if (playerSeekBar != null && !userSeeking && durMs > 0) {
            int progress = (int) ((Math.max(0L, (long) posMs) * 1000L) / (long) durMs);
            if (progress > 1000) progress = 1000;
            playerSeekBar.setProgress(progress);
        }
        if (playerPlayPauseButton == null) {
            playerPlayPauseButton = (ImageButton) findViewById(R.id.btn_player_play_pause);
        }
        boolean playing = (internalPlayer != null && internalPlayer.isInitialized())
                ? internalPlayer.isPlaying()
                : (videoPrepared && videoView != null && safeVideoViewPlaying());
        if (playerPlayPauseButton != null) {
            playerPlayPauseButton.setImageResource(playing ? R.drawable.ic_orca_pause : R.drawable.ic_orca_play);
            playerPlayPauseButton.setContentDescription(getString(playing ? R.string.player_pause : R.string.play_action));
        }
        if (overlayCurrentTimeText != null) {
            overlayCurrentTimeText.setText(Utils.formatDuration(Math.max(0, posMs / 1000)));
        }
        if (overlayTotalTimeText != null) {
            overlayTotalTimeText.setText(durMs > 0 ? Utils.formatDuration(Math.max(0, durMs / 1000)) : "0:00");
        }
        if (overlaySeekBar != null && !overlayUserSeeking && durMs > 0) {
            int progress = (int) ((Math.max(0L, (long) posMs) * 1000L) / (long) durMs);
            if (progress > 1000) progress = 1000;
            overlaySeekBar.setProgress(progress);
            if (internalPlayer != null) {
                long bufferedMs = internalPlayer.getBufferedPosition();
                int bufProgress = (int) ((Math.max(0L, bufferedMs) * 1000L) / (long) durMs);
                if (bufProgress > 1000) bufProgress = 1000;
                overlaySeekBar.setSecondaryProgress(bufProgress);
            }
        }
        if (overlayPlayPauseBtn != null) {
            overlayPlayPauseBtn.setImageResource(playing ? R.drawable.ic_orca_pause : R.drawable.ic_orca_play);
            overlayPlayPauseBtn.setContentDescription(getString(playing ? R.string.player_pause : R.string.play_action));
        }
        if (overlayVolumeBtn != null && internalPlayer != null) {
            boolean muted = internalPlayer.isMuted();
            overlayVolumeBtn.setImageResource(muted ? R.drawable.ic_orca_volume_off : R.drawable.ic_orca_volume);
            overlayVolumeBtn.setContentDescription(getString(muted ? R.string.player_unmute : R.string.player_mute));
        }
        if (overlaySpeedBtn != null) {
            overlaySpeedBtn.setText(PlaybackSpeed.formatLabel(playbackSpeed));
        }
        if (overlayResizeBtn != null) {
            overlayResizeBtn.setText(resizeMode.labelResId);
        }
    }

    private boolean safeVideoViewPlaying() {
        try {
            return videoView != null && videoView.isPlaying();
        } catch (Exception ignored) {
            return false;
        }
    }

    private int getActivePositionMs() {
        if (internalPlayer != null && internalPlayer.isInitialized()) {
            return (int) internalPlayer.getCurrentPosition();
        }
        if (videoView != null && videoPrepared) {
            try { return Math.max(0, videoView.getCurrentPosition()); } catch (Exception ignored) {}
        }
        return Math.max(0, videoPosition);
    }

    private int getActiveDurationMs() {
        if (internalPlayer != null && internalPlayer.isInitialized()) {
            return (int) internalPlayer.getDuration();
        }
        if (videoView != null && videoPrepared) {
            try { return Math.max(0, videoView.getDuration()); } catch (Exception ignored) {}
        }
        return 0;
    }

    private boolean isActivePlayerPlaying() {
        if (internalPlayer != null && internalPlayer.isInitialized()) {
            return internalPlayer.isPlaying();
        }
        return safeVideoViewPlaying();
    }

    /**
     * Returns true if a user is currently authorized via AuthManager.
     */
    private boolean isAuthorized() {
        try {
            return AuthManager.getInstance().isLoggedIn();
        } catch (IllegalStateException e) {
            return false;
        }
    }

    /**
     * Updates like/dislike icons from the current rating.
     * Like is a Button with drawableLeft, dislike is an ImageButton with src.
     */
    private void updateLikeDislikeUI() {
        if (likeButton == null) {
            likeButton = (Button) findViewById(R.id.like);
        }
        if (dislikeButton == null) {
            dislikeButton = findViewById(R.id.dislike);
        }
        int activeColor = getResources().getColor(R.color.orca_text_primary);
        int idleColor = getResources().getColor(R.color.orca_text_secondary);
        if (likeButton != null) {
            try {
                android.graphics.drawable.Drawable likeDrawable = getResources().getDrawable(R.drawable.ic_orca_like, getTheme()).mutate();
                likeDrawable.setTint(currentRating == 1 ? activeColor : idleColor);
                likeDrawable.setBounds(0, 0, likeDrawable.getIntrinsicWidth(), likeDrawable.getIntrinsicHeight());
                likeButton.setCompoundDrawablesRelative(likeDrawable, null, null, null);
                likeButton.setTextColor(currentRating == 1 ? activeColor : idleColor);
            } catch (Exception ignored) {}
        }
        if (dislikeButton instanceof ImageView) {
            try {
                ImageView iv = (ImageView) dislikeButton;
                iv.setImageResource(R.drawable.ic_orca_dislike);
                iv.setColorFilter(currentRating == -1 ? activeColor : idleColor);
            } catch (Exception ignored) {}
        }
    }

    /**
     * Enables or disables both rating buttons to prevent race conditions.
     */
    private void setRatingButtonsEnabled(boolean enabled) {
        if (likeButton != null) likeButton.setEnabled(enabled);
        if (dislikeButton != null) dislikeButton.setEnabled(enabled);
    }

    /**
     * Shows the currently displayed like count on the like button.
     * Counts of 0 or less mean the amount is unknown, so the text is left alone.
     */
    private void updateLikeCountUI() {
        if (likeButton == null) {
            likeButton = (Button) findViewById(R.id.like);
        }
        if (likeButton == null || displayedLikes <= 0) return;
        try {
            likeButton.setText(Utils.formatNumber(context, displayedLikes));
        } catch (Exception ignored) {}
    }

    /**
     * Updates the subscribe button text from the current subscription state.
     */
    private void updateSubscribeUI() {
        if (subscribeButton == null) {
            subscribeButton = (Button) findViewById(R.id.subscribe);
        }
        if (subscribeButton != null) {
            boolean subscribed = localSubscribedState || isSubscribedState;
            subscribeButton.setText(subscribed ? R.string.subscribed : R.string.subscribe);
        }
    }

    /**
     * Shows subscribe button for all channels using local ORCA subscriptions,
     * and additionally loads remote account rating/subscription state when signed in.
     */
    private void setupAuthUI() {
        if (likeButton == null) {
            likeButton = (Button) findViewById(R.id.like);
        }
        if (dislikeButton == null) {
            dislikeButton = findViewById(R.id.dislike);
        }
        if (subscribeButton == null) {
            subscribeButton = (Button) findViewById(R.id.subscribe);
        }
        boolean loggedIn = isAuthorized();
        boolean hasChannel = video != null && video.channelId != null && video.channelId.length() > 0;
        if (hasChannel && OrcaDatabaseManager.isInitialized()) {
            localSubscribedState = OrcaDatabaseManager.getInstance().isLocallySubscribed(video.channelId);
        } else {
            localSubscribedState = false;
        }
        if (subscribeButton != null) {
            subscribeButton.setVisibility(hasChannel ? View.VISIBLE : View.GONE);
            subscribeButton.setEnabled(hasChannel);
        }
        updateLikeDislikeUI();
        updateSubscribeUI();
        if (loggedIn && video != null && !authStateLoaded) {
            authStateLoaded = true;
            if (videoId != null && videoId.length() > 0) {
                loadRatingTask = new LoadRatingTask();
                loadRatingTask.execute(videoId);
            }
            if (hasChannel) {
                loadSubscriptionTask = new LoadSubscriptionTask();
                loadSubscriptionTask.execute(video.channelId);
            }
        } else if (!loggedIn) {
            currentRating = 0;
            isSubscribedState = false;
            authStateLoaded = false;
            updateLikeDislikeUI();
            updateSubscribeUI();
        }
    }

    private void restoreVideoMetadata() {
        if (video == null) return;

        ((TextView) findViewById(R.id.title)).setText(video.title);
        ((TextView) findViewById(R.id.channel_title)).setText(video.channel);
        ((TextView) findViewById(R.id.subscribers)).setText(Utils.formatNumber(context, video.subscribers));
        displayedLikes = video.likes;
        updateLikeCountUI();
        ((TextView) findViewById(R.id.views)).setText(getString(R.string.views, Utils.formatNumber(context, video.views)) +
                "   " + Utils.formatTimeAgo(context, video.publishedAt));

        ImageLoader.loadImage(video.thumbnail, thumbnail, true);
        ImageLoader.loadImage(video.channelThumbnail, channelThumbnail, true);

        if (videoStream != null) {
            updatePlaybackViaText(videoStream.getHost());
        } else if (isUsingMetadataUrl) {
            updatePlaybackViaText(api.getHost());
        }
    }

    private void ensureInternalPlayer() {
        if (internalPlayer != null) {
            if (orcaPlayerView != null) {
                internalPlayer.attachPlayerView(orcaPlayerView);
            }
            return;
        }
        internalPlayer = new OrcaInternalPlayer(this, new OrcaInternalPlayer.Listener() {
            @Override
            public void onStateChanged(int playbackState, boolean isBuffering) {
                if (isFinishing()) return;
                if (isBuffering) {
                    View loading = findViewById(R.id.video_loading);
                    if (loading != null) loading.setVisibility(View.VISIBLE);
                    overlayHideHandler.removeCallbacks(overlayHideRunnable);
                } else if (playbackState == Player.STATE_READY) {
                    cancelVideoTimeout();
                    hasAttemptedSourceRefresh = false;
                    streamRetryCount = 0;
                    videoPrepared = true;
                    hideErrorPanel();
                    View loading = findViewById(R.id.video_loading);
                    if (loading != null) loading.setVisibility(View.GONE);
                    if (thumbnail != null) thumbnail.setVisibility(View.INVISIBLE);
                    if (play != null) play.setVisibility(View.GONE);
                    if (orcaPlayerView != null) orcaPlayerView.setVisibility(View.VISIBLE);
                    if (overlayRoot != null) overlayRoot.setVisibility(View.VISIBLE);
                    if (overlayTitleText != null && video != null && video.title != null) {
                        overlayTitleText.setText(video.title);
                    }
                    if (!resumedToastShown && videoPosition >= 3000) {
                        resumedToastShown = true;
                        String label = Utils.formatDuration(videoPosition / 1000);
                        Toast.makeText(context, getString(R.string.player_resumed_at, label), Toast.LENGTH_SHORT).show();
                    }
                    boolean inPip = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && isInPictureInPictureMode();
                    if (!inPip && !userExitedFullscreen && !isFullscreenMode) {
                        enterFullscreenMode();
                    }
                    if (internalPlayer.isPlaying()) {
                        scheduleOverlayAutoHide();
                    }
                }
            }

            @Override
            public void onIsPlayingChanged(boolean isPlaying) {
                videoPlaying = isPlaying;
                updateTimeReadout(getActivePositionMs(), getActiveDurationMs());
                if (isPlaying) {
                    getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                    startPositionTracking();
                    scheduleOverlayAutoHide();
                    addToHistory();
                } else {
                    getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                    overlayHideHandler.removeCallbacks(overlayHideRunnable);
                    if (videoPrepared && !isErrorPanelVisible()) {
                        setOverlayControlsVisible(true);
                    }
                }
            }

            @Override
            public void onFirstPlaybackStarted() {
                playbackStartedAtMs = System.currentTimeMillis();
                if (behaviorSessionKey.length() == 0) {
                    behaviorSessionKey = "v-" + playbackStartedAtMs;
                }
                if (OrcaDatabaseManager.isInitialized() && videoId != null && videoId.length() > 0) {
                    BehaviorAnalyzer analyzer = BehaviorAnalyzer.getDefault();
                    if (analyzer != null) {
                        analyzer.recordVideoOpenedAsync(
                                videoId,
                                video != null ? video.channelId : "",
                                video != null ? video.channel : "",
                                video != null ? video.title : "",
                                "",
                                "player",
                                behaviorSessionKey);
                    }
                }
            }

            @Override
            public void onProgress(long positionMs, long durationMs, long bufferedPositionMs, long activeWatchedMs) {
                if (positionMs > 0L) {
                    videoPosition = (int) positionMs;
                }
                updateTimeReadout((int) Math.max(0L, positionMs), (int) Math.max(0L, durationMs));
                if (durationMs > 0L && internalPlayer != null) {
                    int bucket = internalPlayer.getWatchTimeTracker().consumeMilestoneBucket(positionMs, durationMs);
                    if (bucket > 0 && OrcaDatabaseManager.isInitialized() && videoId != null && videoId.length() > 0) {
                        BehaviorAnalyzer analyzer = BehaviorAnalyzer.getDefault();
                        if (analyzer != null) {
                            float pct = Math.min(100f, (positionMs * 100f) / durationMs);
                            analyzer.recordWatchMilestoneAsync(
                                    videoId,
                                    video != null ? video.channelId : "",
                                    video != null ? video.channel : "",
                                    video != null ? video.title : "",
                                    "",
                                    Math.max(0L, activeWatchedMs / 1000L),
                                    pct,
                                    "player",
                                    behaviorSessionKey.length() > 0 ? behaviorSessionKey : "default");
                        }
                    }
                }
            }

            @Override
            public void onTracksChanged(Tracks tracks) {
                // Tracks are inspected lazily when opening Quality / Audio / Subtitles dialogs.
            }

            @Override
            public void onVideoSizeChanged(int width, int height) {
                // Media3 PlayerView handles aspect ratio dynamically.
            }

            @Override
            public void onEnded(long finalPositionMs, long durationMs, long activeWatchedMs) {
                cancelVideoTimeout();
                videoPlaying = false;
                getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                int pos = (int) Math.max(0L, finalPositionMs);
                int dur = (int) Math.max(0L, durationMs > 0L ? durationMs : finalPositionMs);
                if (pos > 0) {
                    videoPosition = pos;
                    lastWatchtimePosition = pos;
                    updateWatchtime(pos, true);
                    if (OrcaDatabaseManager.isInitialized() && videoId != null && videoId.length() > 0) {
                        String title = video != null && video.title != null ? video.title : "";
                        String channel = video != null && video.channel != null ? video.channel : "";
                        String chId = video != null && video.channelId != null ? video.channelId : "";
                        OrcaDatabaseManager.getInstance().savePlaybackPositionAsync(videoId, title, channel, "", pos, dur);
                        if (internalPlayer != null && internalPlayer.getWatchTimeTracker().consumeCompleted()) {
                            BehaviorAnalyzer analyzer = BehaviorAnalyzer.getDefault();
                            if (analyzer != null) {
                                analyzer.recordWatchMilestoneAsync(
                                        videoId, chId, channel, title, "",
                                        Math.max(0L, activeWatchedMs / 1000L), 100f, "player",
                                        behaviorSessionKey.length() > 0 ? behaviorSessionKey : "default");
                            }
                        }
                    }
                }
                videoPosition = 0;
                setOverlayControlsVisible(true);
            }

            @Override
            public void onError(PlaybackErrorMapper.MappedError error) {
                cancelVideoTimeout();
                getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                View loading = findViewById(R.id.video_loading);
                if (loading != null) loading.setVisibility(View.GONE);
                if (internalPlayer != null) {
                    int pos = (int) internalPlayer.getCurrentPosition();
                    if (pos > 0) videoPosition = pos;
                }
                // Automatic single silent refresh for expired/forbidden or recoverable network errors.
                if (error.shouldRefreshSource && !hasAttemptedSourceRefresh && !localPlaybackMode
                        && videoId != null && videoId.length() > 0 && Utils.hasConnection(context)) {
                    hasAttemptedSourceRefresh = true;
                    Object dead = isUsingMetadataUrl ? api : videoStream;
                    if (dead != null) {
                        Manager.getInstance().removeDeadInstance(dead);
                    }
                    isUsingMetadataUrl = false;
                    currentPlaybackSource = null;
                    VideoCache.clearStream();
                    showVideoLoadingUI();
                    resolveStreamTask = new ResolveStreamTask(null);
                    resolveStreamTask.execute(videoId);
                    return;
                }
                // Never auto-launch external player — display in-player monochrome error UI with Retry.
                showErrorPanel(error.messageResId);
            }
        });
        internalPlayer.setSpeed(playbackSpeed);
        internalPlayer.setResizeMode(resizeMode);
        if (orcaPlayerView != null) {
            internalPlayer.attachPlayerView(orcaPlayerView);
        }
    }

    private void attachVideoListeners() {
        ensureInternalPlayer();
        if (videoView == null) return;
        videoView.setOnPreparedListener(new MediaPlayer.OnPreparedListener() {
            @Override
            public void onPrepared(final MediaPlayer mp) {
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        cancelVideoTimeout();
                        streamRetryCount = 0;
                        restoreVideoUI();
                        thumbnail.setVisibility(View.INVISIBLE);
                        play.setVisibility(View.GONE);

                        videoPrepared = true;
                        activeMediaPlayer = mp;
                        playbackStartedAtMs = System.currentTimeMillis();
                        if (behaviorSessionKey.length() == 0) {
                            behaviorSessionKey = "v-" + playbackStartedAtMs;
                        }
                        if (OrcaDatabaseManager.isInitialized() && videoId != null && videoId.length() > 0) {
                            BehaviorAnalyzer analyzer = BehaviorAnalyzer.getDefault();
                            if (analyzer != null) {
                                analyzer.recordVideoOpenedAsync(
                                        videoId,
                                        video != null ? video.channelId : "",
                                        video != null ? video.channel : "",
                                        video != null ? video.title : "",
                                        "",
                                        "player",
                                        behaviorSessionKey);
                            }
                        }
                        applyPlaybackSpeedInternal(mp, playbackSpeed);
                        if (videoPosition > 0) {
                            videoView.seekTo(videoPosition);
                            if (!resumedToastShown && videoPosition >= 3000) {
                                resumedToastShown = true;
                                String label = Utils.formatDuration(videoPosition / 1000);
                                Toast.makeText(context, getString(R.string.player_resumed_at, label), Toast.LENGTH_SHORT).show();
                            }
                        }
                        try {
                            updateTimeReadout(Math.max(0, videoPosition), Math.max(0, mp.getDuration()));
                        } catch (Exception ignored) {}

                        AspectRatioVideoView arvv = (AspectRatioVideoView) videoView;
                        arvv.setVideoDimensions(mp.getVideoWidth(), mp.getVideoHeight());

                        MediaController mc = new MediaController(context);
                        videoView.setMediaController(mc);

                        boolean inPip = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && isInPictureInPictureMode();
                        if (!inPip && !userExitedFullscreen && !isFullscreenMode) {
                            enterFullscreenMode();
                        }

                        if (isOpencore) {
                            videoView.postDelayed(new Runnable() {
                                @Override
                                public void run() {
                                    ((AspectRatioVideoView) videoView).forceLayoutUpdate();
                                    videoView.postDelayed(new Runnable() {
                                        @Override
                                        public void run() {
                                            if (videoPlaying && requestPlayerAudioFocus()) {
                                                mp.start();
                                                applyPlaybackSpeedInternal(mp, playbackSpeed);
                                                startPositionTracking();
                                                addToHistory();
                                            }
                                        }
                                    }, 200);
                                }
                            }, 100);
                        } else {
                            if (videoPlaying && requestPlayerAudioFocus()) {
                                mp.start();
                                applyPlaybackSpeedInternal(mp, playbackSpeed);
                                startPositionTracking();
                                addToHistory();
                            }
                        }
                    }
                });
            }
        });

        videoView.setOnCompletionListener(new MediaPlayer.OnCompletionListener() {
            @Override
            public void onCompletion(MediaPlayer mp) {
                cancelVideoTimeout();
                videoPlaying = false;
                try {
                    int finalPos = mp.getDuration();
                    if (finalPos > 0) {
                        videoPosition = finalPos;
                        lastWatchtimePosition = finalPos;
                        updateWatchtime(finalPos, true);
                        recordLocalWatchHistory(finalPos, finalPos);
                    } else if (videoPosition > 0) {
                        lastWatchtimePosition = videoPosition;
                        updateWatchtime(videoPosition, true);
                        recordLocalWatchHistory(videoPosition, videoPosition);
                    }
                } catch (Exception ignored) {}
                videoPosition = 0;
            }
        });

        videoView.setOnErrorListener(new MediaPlayer.OnErrorListener() {
            @Override
            public boolean onError(MediaPlayer mp, final int what, final int extra) {
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        cancelVideoTimeout();
                        if (what == 43 || what == -11) return; // Ignore certain framework bugs

                        // Error code indicates unsupported format
                        if (what == 1 && extra == -2147483648) {
                            resetVideo(); restoreVideoUI();
                            Toast.makeText(context, R.string.unsupported_format, Toast.LENGTH_LONG).show();
                            return;
                        }

                        // Determine if we were attempting to play a local cached file
                        boolean isLocalFile = false;
                        if (videoUrl != null && VideoStorage.isCachedVideoPath(context, videoUrl)) {
                            isLocalFile = true;
                        }

                        if (isLocalFile) {
                            // Local playback failed (often due to corrupted downloads or aborted conversions)
                            try {
                                File cachedFile = getCachedVideoFile(videoId);
                                if (cachedFile.exists()) {
                                    cachedFile.delete();
                                }
                            } catch (Exception e) {
                                e.printStackTrace();
                            }
                            VideoCache.clearAll(); // Invalidate stream cache so the corrupted path is forgotten
                            resetVideo();

                            // Force automated recovery by requesting a fresh stream and triggering download/conversion
                            showVideoLoadingUI();
                            resolveStreamTask = new ResolveStreamTask(null);
                            resolveStreamTask.execute(videoId);
                            return;
                        }

                        // Intercept network stream buffer drops (MEDIA_ERROR_UNKNOWN, MEDIA_ERROR_IO)
                        if (what == 1 && extra == -1004) {
                            final String savedUrl = videoUrl;
                            if (videoView != null) {
                                try {
                                    int pos = videoView.getCurrentPosition();
                                    if (pos > 0) {
                                        videoPosition = pos;
                                    }
                                } catch (Exception e) { e.printStackTrace(); }
                            }
                            Log.d("VideoActivity", "pos:"+videoPosition);
                            resetVideo();
                            videoUrl = savedUrl; // Retain the url to avoid losing it during resetVideo()

                            showVideoLoadingUI();

                            if (retryRunnable != null) {
                                retryHandler.removeCallbacks(retryRunnable);
                            }

                            retryRunnable = new Runnable() {
                                @Override
                                public void run() {
                                    if (isActivityStopped) {
                                        isVideoViewNeedsReload = true;
                                        return;
                                    }
                                    if (videoUrl != null) {
                                        applyOpenCoreLayoutFix();
                                        videoView.setVisibility(View.VISIBLE);
                                        attachVideoListeners();
                                        videoPlaying = true;
                                        loadVideoUri(videoUrl);
                                    } else {
                                        resolveStreamTask = new ResolveStreamTask(null);
                                        resolveStreamTask.execute(videoId);
                                    }
                                }
                            };
                            retryHandler.postDelayed(retryRunnable, 2999);
                            return;
                        }

                        resetVideo();
                        boolean isOffline = !Utils.hasConnection(context);

                        // If it's a local file error, we do not declare the server instance dead
                        if (!isLocalFile) {
                            Object instanceToRemove = isUsingMetadataUrl ? api : videoStream;
                            if (instanceToRemove != null && !isOffline) {
                                Manager.getInstance().removeDeadInstance(instanceToRemove);
                            }
                        }
                        isUsingMetadataUrl = false;

                        if (isOffline || streamRetryCount < MAX_STREAM_RETRIES) {
                            if (!isOffline) streamRetryCount++;
                            showVideoLoadingUI();
                            resolveStreamTask = new ResolveStreamTask(null);
                            resolveStreamTask.execute(videoId);
                        } else {
                            restoreVideoUI();
                            Toast.makeText(context, R.string.stream_failed_retries, Toast.LENGTH_SHORT).show();
                        }
                    }
                });
                return true;
            }
        });
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putString("videoId", videoId);

        // Save the exact position and actual playing state before destroying layout bounds
        int livePos = getActivePositionMs();
        if (livePos > 0) {
            videoPosition = livePos;
        }
        if (isActivePlayerPlaying()) {
            videoPlaying = true;
        }

        outState.putInt("videoPosition", videoPosition);
        outState.putBoolean("videoPlaying", videoPlaying);
        outState.putBoolean("videoPrepared", videoPrepared);
        outState.putFloat("playbackSpeed", playbackSpeed);
        outState.putInt("resizeModeId", resizeMode.id);
        outState.putBoolean("isUsingMetadataUrl", isUsingMetadataUrl);
        outState.putBoolean("isTabletFullscreen", isTabletFullscreen);
        outState.putBoolean("isFullscreenMode", isFullscreenMode);
        outState.putBoolean("userExitedFullscreen", userExitedFullscreen);
        outState.putBoolean("hasAddedToHistory", hasAddedToHistory);
        outState.putString("watchtimeToken", watchtimeToken);
        outState.putBoolean("watchtimeReady", watchtimeReady);
        outState.putInt("lastWatchtimePosition", lastWatchtimePosition);
        outState.putInt("currentRating", currentRating);
        outState.putBoolean("isSubscribedState", isSubscribedState);
        outState.putBoolean("authStateLoaded", authStateLoaded);
        if (video != null) {
            outState.putString("videoUrl", videoUrl);
            outState.putString("title", video.title);
            outState.putString("channel", video.channel);
            outState.putString("channelThumbnail", video.channelThumbnail);
            outState.putString("thumbnail", video.thumbnail);
        }
    }

    @Override
    protected void onRestoreInstanceState(Bundle savedInstanceState) {
        super.onRestoreInstanceState(savedInstanceState);
        videoId = savedInstanceState.getString("videoId");
        videoPosition = savedInstanceState.getInt("videoPosition");
        videoPlaying = savedInstanceState.getBoolean("videoPlaying");
        videoPrepared = savedInstanceState.getBoolean("videoPrepared");
        playbackSpeed = PlaybackSpeed.clamp(savedInstanceState.getFloat("playbackSpeed", PlaybackSpeed.DEFAULT_SPEED));
        resizeMode = PlaybackResizeMode.fromId(savedInstanceState.getInt("resizeModeId", PlaybackResizeMode.FIT.id));
        isUsingMetadataUrl = savedInstanceState.getBoolean("isUsingMetadataUrl", false);
        videoUrl = savedInstanceState.getString("videoUrl");
        isTabletFullscreen = savedInstanceState.getBoolean("isTabletFullscreen", false);
        isFullscreenMode = savedInstanceState.getBoolean("isFullscreenMode", false);
        userExitedFullscreen = savedInstanceState.getBoolean("userExitedFullscreen", false);
        hasAddedToHistory = savedInstanceState.getBoolean("hasAddedToHistory", false);
        watchtimeToken = savedInstanceState.getString("watchtimeToken");
        watchtimeReady = savedInstanceState.getBoolean("watchtimeReady", false);
        lastWatchtimePosition = savedInstanceState.getInt("lastWatchtimePosition", 0);
        currentRating = savedInstanceState.getInt("currentRating", 0);
        isSubscribedState = savedInstanceState.getBoolean("isSubscribedState", false);
        authStateLoaded = savedInstanceState.getBoolean("authStateLoaded", false);

        if (internalPlayer != null) {
            internalPlayer.setSpeed(playbackSpeed);
            internalPlayer.setResizeMode(resizeMode);
        }

        if (isFullscreenMode) {
            enterFullscreenMode();
        } else if (isTabletFullscreen && isTablet()) {
            enterFullscreenMode();
        }
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_BACK && event.getRepeatCount() == 0) {
            if (isFullscreenMode) {
                userExitedFullscreen = true;
                if (isTablet()) {
                    exitFullscreenMode();
                    return true;
                } else {
                    // Phone logic
                    int currentOrientation = getResources().getConfiguration().orientation;
                    if (currentOrientation == Configuration.ORIENTATION_LANDSCAPE) {
                        setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
                        return true;
                    } else {
                        exitFullscreenMode();
                        return true;
                    }
                }
            }
        }
        return super.onKeyDown(keyCode, event);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        systemUiHandler.removeCallbacks(hideSystemUiRunnable);
        overlayHideHandler.removeCallbacks(overlayHideRunnable);
        scrollHandler.removeCallbacks(scrollCheckRunnable);
        externalPlayerHandler.removeCallbacks(externalPlayerRestoreRunnable);
        if (retryRunnable != null) {
            retryHandler.removeCallbacks(retryRunnable);
        }
        cancelVideoTimeout();
        stopPositionTracking();
        releaseImageViews();

        if (loadVideoTask != null) loadVideoTask.cancel(true);
        if (resolveStreamTask != null) resolveStreamTask.cancel(true);
        if (downloadVideoTask != null) downloadVideoTask.cancel(true);
        if (userDownloadTask != null) userDownloadTask.cancel(true);
        if (loadCommentsTask != null) loadCommentsTask.cancel(true);
        if (loadRelatedTask != null) loadRelatedTask.cancel(true);
        if (loadPersonalizedRelatedTask != null) loadPersonalizedRelatedTask.cancel(true);
        if (rateVideoTask != null) rateVideoTask.cancel(true);
        if (loadRatingTask != null) loadRatingTask.cancel(true);
        if (loadSubscriptionTask != null) loadSubscriptionTask.cancel(true);
        if (subscribeTask != null) subscribeTask.cancel(true);
        if (internalPlayer != null) {
            internalPlayer.release();
            internalPlayer = null;
        }
        abandonPlayerAudioFocus();
        unregisterNoisyReceiver();
    }

    @Override
    protected void onPause() {
        super.onPause();
        boolean inPip = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && isInPictureInPictureMode();
        if (!inPip) {
            stopPositionTracking();
            overlayHideHandler.removeCallbacks(overlayHideRunnable);
        }
        if (!inPip && !handingOffToBackground) {
            if (internalPlayer != null && internalPlayer.isInitialized()) {
                int pos = (int) internalPlayer.getCurrentPosition();
                if (pos > 0) videoPosition = pos;
                if (internalPlayer.isPlaying()) {
                    videoPlaying = true;
                    internalPlayer.pause();
                }
            } else if (videoView != null && videoPrepared) {
                try {
                    int pos = videoView.getCurrentPosition();
                    if (pos > 0) videoPosition = pos;
                    if (videoView.isPlaying()) {
                        videoPlaying = true;
                        videoView.pause();
                    }
                } catch (Exception ignored) {}
            }
        }
        if (videoPrepared && videoPosition > 0 && videoPosition != lastWatchtimePosition) {
            lastWatchtimePosition = videoPosition;
            updateWatchtime(videoPosition, true);
            int totalMs = getActiveDurationMs();
            if (OrcaDatabaseManager.isInitialized() && videoId != null && videoId.length() > 0) {
                String title = video != null && video.title != null ? video.title : "";
                String channel = video != null && video.channel != null ? video.channel : "";
                String chId = video != null && video.channelId != null ? video.channelId : "";
                OrcaDatabaseManager.getInstance().savePlaybackPositionAsync(
                        videoId, title, channel, "", Math.max(0L, videoPosition), Math.max(0L, totalMs));
                if (isFinishing() && totalMs > 0 && internalPlayer != null) {
                    long nowMs = android.os.SystemClock.elapsedRealtime();
                    if (internalPlayer.getWatchTimeTracker().consumeSkipped(videoPosition, totalMs, nowMs)) {
                        float pct = Math.min(100f, (videoPosition * 100f) / totalMs);
                        long watchedSec = internalPlayer.getWatchTimeTracker().getActiveWatchedSec(nowMs);
                        BehaviorAnalyzer analyzer = BehaviorAnalyzer.getDefault();
                        if (analyzer != null) {
                            analyzer.recordVideoSkippedAsync(
                                    videoId, chId, channel, title, "",
                                    watchedSec, pct, "player",
                                    behaviorSessionKey.length() > 0 ? behaviorSessionKey : "default");
                        }
                    }
                }
            }
        }
    }

    @Override
    protected void onStart() {
        super.onStart();
        isActivityStopped = false;
        handingOffToBackground = false;
    }

    @Override
    protected void onStop() {
        super.onStop();
        isActivityStopped = true;
        cancelVideoTimeout();
        scrollHandler.removeCallbacks(scrollCheckRunnable);
        releaseImageViews();

        boolean inPip = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && isInPictureInPictureMode();
        if (!inPip && !handingOffToBackground && videoUrl != null) {
            if (internalPlayer != null) {
                internalPlayer.stop();
            }
            if (videoView != null) {
                videoView.stopPlayback();
                videoView.setVisibility(View.GONE);
            }
            activeMediaPlayer = null;
            isVideoViewNeedsReload = true;
            videoPrepared = false;
        }
    }

    @Override
    protected void onUserLeaveHint() {
        super.onUserLeaveHint();
        if (!handingOffToBackground && videoPrepared && videoPlaying && !isChangingConfigurations()) {
            if (isActivePlayerPlaying()) {
                enterPipMode(true);
            }
        }
    }

    @Override
    public void onPictureInPictureModeChanged(boolean isInPictureInPictureMode, Configuration newConfig) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig);
        View topBar = findViewById(R.id.orca_video_topbar);
        View quickBar = findViewById(R.id.orca_player_quick_bar);
        View quickDiv = findViewById(R.id.orca_player_quick_divider);
        if (isInPictureInPictureMode) {
            if (topBar != null) topBar.setVisibility(View.GONE);
            if (quickBar != null) quickBar.setVisibility(View.GONE);
            if (quickDiv != null) quickDiv.setVisibility(View.GONE);
            if (scrollView != null) scrollView.setVisibility(View.GONE);
            setOverlayControlsVisible(false);
            if (videoFrame != null) {
                videoFrame.setLayoutParams(new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT, 1.0f));
            }
            if (videoView instanceof AspectRatioVideoView) {
                ((AspectRatioVideoView) videoView).setFullscreen(true);
            }
        } else {
            if (!isFullscreenMode) {
                if (topBar != null) topBar.setVisibility(View.VISIBLE);
                if (quickBar != null) quickBar.setVisibility(View.VISIBLE);
                if (quickDiv != null) quickDiv.setVisibility(View.VISIBLE);
                if (scrollView != null) scrollView.setVisibility(View.VISIBLE);
                if (videoFrame != null) {
                    videoFrame.setLayoutParams(new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                }
                if (videoView instanceof AspectRatioVideoView) {
                    ((AspectRatioVideoView) videoView).setFullscreen(false);
                }
            }
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (video != null) {
            setupAuthUI();
            if (!videoPlaying && thumbnail != null) {
                ImageLoader.loadImage(video.thumbnail, thumbnail, false);
            }
            if (channelThumbnail != null) {
                ImageLoader.loadImage(video.channelThumbnail, channelThumbnail, false);
            }
        }
        if (videoUrl != null) {
            if (config.isStreamPlayback() || VideoStorage.isCachedVideoPath(this, videoUrl) || localPlaybackMode) {
                if (isVideoViewNeedsReload) {
                    showVideoLoadingUI();
                    updateProgressMessage(resolvedQuality);
                    if (orcaPlayerView != null) orcaPlayerView.setVisibility(View.VISIBLE);
                    attachVideoListeners();
                    loadVideoUri(videoUrl);
                    isVideoViewNeedsReload = false;
                }
            }
        }
        lastScrollY = -1;
        lastTabsScrollY = -1;
        scrollHandler.removeCallbacks(scrollCheckRunnable);
        scrollHandler.post(scrollCheckRunnable);
        if (relatedLoaded || commentsLoaded) {
            checkVisibleItems();
        }
    }

    /**
     * Detaches image views and cancels their pending loads so this activity
     * can be collected after navigation. Bitmaps held by the shared
     * ImageLoader cache are kept for the next activity to reuse.
     */
    private void releaseImageViews() {
        ImageLoader.releaseView(thumbnail);
        ImageLoader.releaseView(channelThumbnail);
        if (relatedList instanceof ViewGroup) {
            ViewGroup relatedViewGroup = (ViewGroup) relatedList;
            for (int i = 0; i < relatedViewGroup.getChildCount(); i++) {
                relatedAdapter.resetImageView(relatedViewGroup.getChildAt(i));
            }
        }
        if (commentsList instanceof ViewGroup) {
            ViewGroup commentsViewGroup = (ViewGroup) commentsList;
            for (int i = 0; i < commentsViewGroup.getChildCount(); i++) {
                commentsAdapter.resetImageView(commentsViewGroup.getChildAt(i));
            }
        }
    }

    @Override
    public void onLowMemory() {
        super.onLowMemory();
        ImageLoader.clearCache();
        VideoCache.clearAll();
    }

    private boolean isTablet() {
        return "true".equals(getResources().getString(R.string.is_tablet));
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);

        // Only release sensor locks once back in normal portrait orientation
        if (newConfig.orientation == Configuration.ORIENTATION_PORTRAIT && !isFullscreenMode) {
            setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED);
        }

        if (isTablet()) {
            applyTabletLayout(newConfig.orientation);

            // Tablets stay in fullscreen on rotation if manually toggled
            if (isFullscreenMode) {
                enterFullscreenMode();
            } else {
                if (videoView != null) {
                    videoView.requestLayout();
                    videoView.invalidate();
                    ((AspectRatioVideoView) videoView).forceLayoutUpdate();
                }
            }
        } else {
            // For phones:
            if (newConfig.orientation == Configuration.ORIENTATION_LANDSCAPE) {
                if (!userExitedFullscreen) {
                    enterFullscreenMode();
                }
            } else {
                // Keep fullscreen in portrait when auto-fullscreen is active unless the user explicitly exited
                if (isFullscreenMode && !userExitedFullscreen) {
                    enterFullscreenMode();
                } else {
                    exitFullscreenMode();
                }
            }
        }
    }

    private void applyTabletLayout(int orientation) {
        LinearLayout mainContentLayout = (LinearLayout) findViewById(R.id.main_content_layout);
        View videoLayout = findViewById(R.id.video_layout);
        ViewGroup portraitTabContainer = (ViewGroup) findViewById(R.id.portrait_tab_container);
        ViewGroup landscapeTabContainer = (ViewGroup) findViewById(R.id.landscape_tab_container);
        TabHost tabHost = (TabHost) findViewById(android.R.id.tabhost);
        View tabsScrollView = findViewById(R.id.tabs_scroll_view);
        View fsButton = findViewById(R.id.full_screen);

        if (mainContentLayout == null || videoLayout == null || portraitTabContainer == null
                || landscapeTabContainer == null || tabHost == null) {
            return;
        }

        if (fsButton != null) {
            // Only visible in tablet landscape layout, and only if NOT currently in fullscreen
            if (orientation == Configuration.ORIENTATION_LANDSCAPE && !isFullscreenMode) {
                fsButton.setVisibility(View.VISIBLE);
            } else {
                fsButton.setVisibility(View.GONE);
            }
        }

        // Detach TabHost from its current parent
        ViewGroup currentParent = (ViewGroup) tabHost.getParent();
        if (currentParent != null) {
            currentParent.removeView(tabHost);
        }

        if (orientation == Configuration.ORIENTATION_LANDSCAPE) {
            mainContentLayout.setOrientation(LinearLayout.HORIZONTAL);

            LinearLayout.LayoutParams videoParams = new LinearLayout.LayoutParams(
                    0,
                    ViewGroup.LayoutParams.FILL_PARENT,
                    6.0f
            );
            videoLayout.setLayoutParams(videoParams);

            LinearLayout.LayoutParams tabParams = new LinearLayout.LayoutParams(
                    0,
                    ViewGroup.LayoutParams.FILL_PARENT,
                    3.5f
            );
            landscapeTabContainer.setLayoutParams(tabParams);

            landscapeTabContainer.setVisibility(isFullscreenMode ? View.GONE : View.VISIBLE);
            portraitTabContainer.setVisibility(View.GONE);

            landscapeTabContainer.addView(tabHost, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.FILL_PARENT,
                    ViewGroup.LayoutParams.FILL_PARENT
            ));

            if (tabsScrollView != null) {
                tabsScrollView.getLayoutParams().height = ViewGroup.LayoutParams.FILL_PARENT;
                tabsScrollView.requestLayout();
            }
        } else {
            mainContentLayout.setOrientation(LinearLayout.VERTICAL);

            LinearLayout.LayoutParams videoParams = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.FILL_PARENT,
                    ViewGroup.LayoutParams.FILL_PARENT,
                    1.0f
            );
            videoLayout.setLayoutParams(videoParams);

            landscapeTabContainer.setVisibility(View.GONE);
            portraitTabContainer.setVisibility(isFullscreenMode ? View.GONE : View.VISIBLE);

            portraitTabContainer.addView(tabHost, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.FILL_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
            ));

            if (tabsScrollView != null) {
                tabsScrollView.getLayoutParams().height = ViewGroup.LayoutParams.WRAP_CONTENT;
                tabsScrollView.requestLayout();
            }
        }

        hideDummyTab();
        triggerLayoutFix(tabHost);
    }

    private void toggleActionBar(boolean show) {
        if (OrcaApp.SDK >= 11) {
            try {
                Object actionBar = Activity.class.getMethod("getActionBar").invoke(this);
                if (actionBar != null) {
                    actionBar.getClass().getMethod(show ? "show" : "hide").invoke(actionBar);
                }
            } catch (Exception ignored) {}
        }
        try {
            View titleView = getWindow().findViewById(android.R.id.title);
            if (titleView != null) {
                titleView.setVisibility(show ? View.VISIBLE : View.GONE);
                if (titleView.getParent() instanceof View) {
                    ((View) titleView.getParent()).setVisibility(show ? View.VISIBLE : View.GONE);
                }
            }
        } catch (Exception ignored) {}
        View orcaTopBar = findViewById(R.id.orca_video_topbar);
        if (orcaTopBar != null) {
            orcaTopBar.setVisibility(show ? View.VISIBLE : View.GONE);
        }
        View quickBar = findViewById(R.id.orca_player_quick_bar);
        if (quickBar != null) {
            quickBar.setVisibility(show ? View.VISIBLE : View.GONE);
        }
        View quickDiv = findViewById(R.id.orca_player_quick_divider);
        if (quickDiv != null) {
            quickDiv.setVisibility(show ? View.VISIBLE : View.GONE);
        }
    }

    private void enterFullscreenMode() {
        isFullscreenMode = true;
        isTabletFullscreen = true;
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_FORCE_NOT_FULLSCREEN);
        toggleActionBar(false);

        hideSystemUI();
        systemUiHandler.removeCallbacks(hideSystemUiRunnable);
        systemUiHandler.postDelayed(hideSystemUiRunnable, 5000);

        if (scrollView != null) scrollView.setVisibility(View.GONE);
        View quickBar = findViewById(R.id.orca_player_quick_bar);
        if (quickBar != null) quickBar.setVisibility(View.GONE);
        if (videoFrame != null) videoFrame.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.FILL_PARENT, ViewGroup.LayoutParams.FILL_PARENT, 1.0f));

        View tabHost = findViewById(android.R.id.tabhost);
        if (tabHost != null && tabHost.getParent() instanceof View) {
            ((View) tabHost.getParent()).setVisibility(View.GONE);
        }

        FrameLayout.LayoutParams videoParams = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.FILL_PARENT, ViewGroup.LayoutParams.FILL_PARENT);
        videoParams.gravity = android.view.Gravity.CENTER;
        if (orcaPlayerView != null) {
            orcaPlayerView.setLayoutParams(videoParams);
            orcaPlayerView.requestLayout();
        }
        if (videoView != null) {
            videoView.setLayoutParams(videoParams);
            if (videoView instanceof AspectRatioVideoView) {
                ((AspectRatioVideoView) videoView).setFullscreen(true);
            }
        }

        // Fix for the Action Bar Gap & SurfaceView bug.
        // Wait ~300ms for the Action Bar hide animation to finish, then force the layout to snap to the new bounds.
        if (OrcaApp.SDK >= 11 && videoFrame != null) {
            videoFrame.postDelayed(new Runnable() {
                @Override
                public void run() {
                    if (videoLayout != null) {
                        videoLayout.requestLayout();
                        videoLayout.invalidate();
                    }
                    if (videoFrame != null) {
                        videoFrame.requestLayout();
                        videoFrame.invalidate();
                    }
                    if (orcaPlayerView != null) {
                        orcaPlayerView.requestLayout();
                        orcaPlayerView.invalidate();
                    }
                    if (videoView != null) {
                        videoView.requestLayout();
                        videoView.invalidate();
                        if (videoView instanceof AspectRatioVideoView) {
                            ((AspectRatioVideoView) videoView).forceLayoutUpdate();
                        }
                    }
                }
            }, 300);
        }
    }

    private void exitFullscreenMode() {
        isFullscreenMode = false;
        isTabletFullscreen = false;
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_FORCE_NOT_FULLSCREEN);
        toggleActionBar(true);
        showSystemUI();
        systemUiHandler.removeCallbacks(hideSystemUiRunnable);
        if (scrollView != null) scrollView.setVisibility(View.VISIBLE);
        View quickBar = findViewById(R.id.orca_player_quick_bar);
        if (quickBar != null) quickBar.setVisibility(View.VISIBLE);
        if (videoFrame != null) videoFrame.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.FILL_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        View tabHost = findViewById(android.R.id.tabhost);
        if (tabHost != null && tabHost.getParent() instanceof View) {
            ((View) tabHost.getParent()).setVisibility(View.VISIBLE);
        }
        if (isTablet()) {
            applyTabletLayout(getResources().getConfiguration().orientation);
        }
        FrameLayout.LayoutParams videoParams = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.FILL_PARENT, ViewGroup.LayoutParams.FILL_PARENT);
        videoParams.gravity = android.view.Gravity.CENTER;
        if (orcaPlayerView != null) {
            orcaPlayerView.setLayoutParams(videoParams);
        }
        if (videoView != null) {
            videoView.setLayoutParams(videoParams);
        }
        Runnable updateLayout = new Runnable() {
            @Override
            public void run() {
                if (videoLayout != null) {
                    videoLayout.requestLayout();
                    videoLayout.invalidate();
                }
                if (orcaPlayerView != null) {
                    orcaPlayerView.requestLayout();
                    orcaPlayerView.invalidate();
                }
                if (videoView != null) {
                    videoView.requestLayout();
                    videoView.invalidate();
                    if (videoView instanceof AspectRatioVideoView) {
                        ((AspectRatioVideoView) videoView).forceLayoutUpdate();
                    }
                }
                ensurePortraitVideoFrameHeight();
            }
        };
        if (videoFrame != null) {
            if (isOpencore) {
                videoFrame.post(updateLayout);
            } else {
                // Force re-layout after Action Bar expands so bounds snap properly
                videoFrame.postDelayed(updateLayout, 300);
            }
            videoFrame.postDelayed(new Runnable() {
                @Override
                public void run() {
                    if (!isActivityStopped) setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED);
                }
            }, 3000);
        }
        if (videoView instanceof AspectRatioVideoView) {
            ((AspectRatioVideoView) videoView).setFullscreen(false);
        }
    }

    private void setupViewReferences() {
        videoView = (VideoView) findViewById(R.id.video);
        orcaPlayerView = (PlayerView) findViewById(R.id.orca_player_view);
        videoLayout = (LinearLayout) findViewById(R.id.video_layout);
        videoFrame = (FrameLayout) findViewById(R.id.video_frame);
        thumbnail = (ImageView) findViewById(R.id.thumbnail);
        channelThumbnail = (ImageView) findViewById(R.id.channel_thumbnail);
        play = (ImageView) findViewById(R.id.play);
        relatedList = findViewById(R.id.related_list);
        commentsList = findViewById(R.id.comments_list);
        relatedLoading = (ProgressBar) findViewById(R.id.related_loading);
        commentsLoading = (ProgressBar) findViewById(R.id.comments_loading);
        scrollView = (ScrollView) findViewById(R.id.scroll_view);
        tabsScrollView = findViewById(R.id.tabs_scroll_view);

        overlayRoot = findViewById(R.id.orca_player_overlay_root);
        overlayControls = findViewById(R.id.orca_overlay_controls);
        overlayErrorPanel = findViewById(R.id.orca_player_error_panel);
        overlayTitleText = (TextView) findViewById(R.id.tv_overlay_title);
        overlayCurrentTimeText = (TextView) findViewById(R.id.tv_overlay_current_time);
        overlayTotalTimeText = (TextView) findViewById(R.id.tv_overlay_total_time);
        overlayErrorText = (TextView) findViewById(R.id.tv_player_error_message);
        overlaySeekBar = (android.widget.SeekBar) findViewById(R.id.overlay_seekbar);
        overlayPlayPauseBtn = (ImageButton) findViewById(R.id.btn_overlay_play_pause);
        overlayVolumeBtn = (ImageButton) findViewById(R.id.btn_overlay_volume);
        overlaySpeedBtn = (Button) findViewById(R.id.btn_overlay_speed);
        overlayResizeBtn = (Button) findViewById(R.id.btn_overlay_resize);

        setupOverlayListeners();
        applyEdgeToEdgeInsets();
    }

    private void applyEdgeToEdgeInsets() {
        final View topBar = findViewById(R.id.orca_overlay_top_bar);
        final View bottomBar = findViewById(R.id.orca_overlay_bottom_bar);
        if (overlayRoot == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return;
        final int topBaseStart = topBar != null ? topBar.getPaddingStart() : 0;
        final int topBaseTop = topBar != null ? topBar.getPaddingTop() : 0;
        final int topBaseEnd = topBar != null ? topBar.getPaddingEnd() : 0;
        final int topBaseBottom = topBar != null ? topBar.getPaddingBottom() : 0;
        final int botBaseStart = bottomBar != null ? bottomBar.getPaddingStart() : 0;
        final int botBaseTop = bottomBar != null ? bottomBar.getPaddingTop() : 0;
        final int botBaseEnd = bottomBar != null ? bottomBar.getPaddingEnd() : 0;
        final int botBaseBottom = bottomBar != null ? bottomBar.getPaddingBottom() : 0;
        overlayRoot.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            @Override
            public android.view.WindowInsets onApplyWindowInsets(View v, android.view.WindowInsets insets) {
                android.graphics.Insets safe = insets.getInsets(
                        android.view.WindowInsets.Type.systemBars()
                                | android.view.WindowInsets.Type.displayCutout());
                if (topBar != null) {
                    int padTop = isFullscreenMode ? Math.max(topBaseTop, safe.top) : topBaseTop;
                    int padStart = isFullscreenMode ? Math.max(topBaseStart, safe.left) : topBaseStart;
                    int padEnd = isFullscreenMode ? Math.max(topBaseEnd, safe.right) : topBaseEnd;
                    topBar.setPaddingRelative(padStart, padTop, padEnd, topBaseBottom);
                }
                if (bottomBar != null) {
                    int padBottom = isFullscreenMode ? Math.max(botBaseBottom, safe.bottom) : botBaseBottom;
                    int padStart = isFullscreenMode ? Math.max(botBaseStart, safe.left) : botBaseStart;
                    int padEnd = isFullscreenMode ? Math.max(botBaseEnd, safe.right) : botBaseEnd;
                    bottomBar.setPaddingRelative(padStart, botBaseTop, padEnd, padBottom);
                }
                return insets;
            }
        });
    }

    private void setupOverlayListeners() {
        View.OnClickListener toggleOverlayListener = new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (isErrorPanelVisible()) return;
                setOverlayControlsVisible(!overlayVisible);
                if (overlayVisible && internalPlayer != null && internalPlayer.isPlaying()) {
                    scheduleOverlayAutoHide();
                }
            }
        };
        if (orcaPlayerView != null) {
            orcaPlayerView.setUseController(false);
            orcaPlayerView.setOnClickListener(toggleOverlayListener);
        }
        if (overlayControls != null) {
            overlayControls.setOnClickListener(toggleOverlayListener);
        }
        View backBtn = findViewById(R.id.btn_overlay_back);
        if (backBtn != null) {
            backBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (isFullscreenMode) {
                        userExitedFullscreen = true;
                        exitFullscreenMode();
                    } else {
                        onBackPressed();
                    }
                }
            });
        }
        View settingsBtn = findViewById(R.id.btn_overlay_settings);
        if (settingsBtn != null) {
            settingsBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    showPlaybackSettingsDialog();
                }
            });
        }
        View.OnClickListener toggleFsListener = new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (isFullscreenMode) {
                    userExitedFullscreen = true;
                    exitFullscreenMode();
                } else {
                    enterFullscreenByConfig();
                }
            }
        };
        View fsTop = findViewById(R.id.btn_overlay_fullscreen_top);
        if (fsTop != null) fsTop.setOnClickListener(toggleFsListener);
        View fsBottom = findViewById(R.id.btn_overlay_fullscreen);
        if (fsBottom != null) fsBottom.setOnClickListener(toggleFsListener);

        if (overlayPlayPauseBtn != null) {
            overlayPlayPauseBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (internalPlayer != null && internalPlayer.isInitialized()) {
                        internalPlayer.togglePlayPause();
                        scheduleOverlayAutoHide();
                    }
                }
            });
        }
        View rewBtn = findViewById(R.id.btn_overlay_rewind_10);
        if (rewBtn != null) {
            rewBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (internalPlayer != null && internalPlayer.isInitialized()) {
                        internalPlayer.seekBy(-10000L);
                        updateTimeReadout(getActivePositionMs(), getActiveDurationMs());
                        scheduleOverlayAutoHide();
                    }
                }
            });
        }
        View fwdBtn = findViewById(R.id.btn_overlay_forward_10);
        if (fwdBtn != null) {
            fwdBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (internalPlayer != null && internalPlayer.isInitialized()) {
                        internalPlayer.seekBy(10000L);
                        updateTimeReadout(getActivePositionMs(), getActiveDurationMs());
                        scheduleOverlayAutoHide();
                    }
                }
            });
        }
        if (overlayVolumeBtn != null) {
            overlayVolumeBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (internalPlayer != null) {
                        internalPlayer.toggleMute();
                        updateTimeReadout(getActivePositionMs(), getActiveDurationMs());
                        scheduleOverlayAutoHide();
                    }
                }
            });
        }
        if (overlaySpeedBtn != null) {
            overlaySpeedBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    showPlaybackSpeedDialog();
                }
            });
        }
        if (overlayResizeBtn != null) {
            overlayResizeBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    cycleResizeMode();
                }
            });
        }
        if (overlaySeekBar != null) {
            overlaySeekBar.setOnSeekBarChangeListener(new android.widget.SeekBar.OnSeekBarChangeListener() {
                @Override
                public void onProgressChanged(android.widget.SeekBar seekBar, int progress, boolean fromUser) {
                    if (fromUser) {
                        int dur = getActiveDurationMs();
                        if (dur > 0 && overlayCurrentTimeText != null) {
                            int target = (int) (((long) progress * (long) dur) / 1000L);
                            overlayCurrentTimeText.setText(Utils.formatDuration(target / 1000));
                        }
                    }
                }

                @Override
                public void onStartTrackingTouch(android.widget.SeekBar seekBar) {
                    overlayUserSeeking = true;
                    overlayHideHandler.removeCallbacks(overlayHideRunnable);
                }

                @Override
                public void onStopTrackingTouch(android.widget.SeekBar seekBar) {
                    overlayUserSeeking = false;
                    int dur = getActiveDurationMs();
                    if (dur > 0) {
                        int target = (int) (((long) seekBar.getProgress() * (long) dur) / 1000L);
                        videoPosition = target;
                        if (internalPlayer != null && internalPlayer.isInitialized()) {
                            internalPlayer.seekTo(target);
                        }
                        updateTimeReadout(target, dur);
                    }
                    scheduleOverlayAutoHide();
                }
            });
        }
        View retryBtn = findViewById(R.id.btn_player_error_retry);
        if (retryBtn != null) {
            retryBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    hideErrorPanel();
                    hasAttemptedSourceRefresh = false;
                    if (localPlaybackMode && localPlaybackUri != null) {
                        showVideoLoadingUI();
                        loadVideoUri(localPlaybackUri);
                    } else if (videoId != null && videoId.length() > 0) {
                        showVideoLoadingUI();
                        resolveStreamTask = new ResolveStreamTask(null);
                        resolveStreamTask.execute(videoId);
                    }
                }
            });
        }
        View externalBtn = findViewById(R.id.btn_player_error_external);
        if (externalBtn != null) {
            externalBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (videoUrl != null && videoUrl.length() > 0) {
                        launchExternalPlayer(Uri.parse(videoUrl));
                    } else if (currentPlaybackSource != null && currentPlaybackSource.url.length() > 0) {
                        launchExternalPlayer(Uri.parse(currentPlaybackSource.url));
                    } else {
                        Toast.makeText(context, R.string.wait_for_load, Toast.LENGTH_SHORT).show();
                    }
                }
            });
        }
    }

    private void setOverlayControlsVisible(boolean visible) {
        overlayVisible = visible;
        if (overlayControls != null) {
            overlayControls.setVisibility(visible ? View.VISIBLE : View.GONE);
        }
    }

    private void scheduleOverlayAutoHide() {
        overlayHideHandler.removeCallbacks(overlayHideRunnable);
        overlayHideHandler.postDelayed(overlayHideRunnable, 3500L);
    }

    private void showErrorPanel(int messageResId) {
        if (overlayRoot != null) overlayRoot.setVisibility(View.VISIBLE);
        if (overlayControls != null) overlayControls.setVisibility(View.GONE);
        if (overlayErrorPanel != null) overlayErrorPanel.setVisibility(View.VISIBLE);
        if (overlayErrorText != null) overlayErrorText.setText(messageResId);
        overlayHideHandler.removeCallbacks(overlayHideRunnable);
    }

    private void hideErrorPanel() {
        if (overlayErrorPanel != null) overlayErrorPanel.setVisibility(View.GONE);
    }

    private boolean isErrorPanelVisible() {
        return overlayErrorPanel != null && overlayErrorPanel.getVisibility() == View.VISIBLE;
    }

    private void cycleResizeMode() {
        resizeMode = resizeMode.next();
        if (internalPlayer != null) {
            internalPlayer.setResizeMode(resizeMode);
        }
        if (overlayResizeBtn != null) {
            overlayResizeBtn.setText(resizeMode.labelResId);
        }
        Toast.makeText(context, resizeMode.labelResId, Toast.LENGTH_SHORT).show();
        scheduleOverlayAutoHide();
    }

    private void setupAdapters() {
        if (relatedList instanceof android.widget.ListView) {
            android.widget.ListView lv = (android.widget.ListView) relatedList;
            lv.setAdapter(relatedAdapter);
            lv.setOnItemClickListener(new android.widget.AdapterView.OnItemClickListener() {
                @Override
                public void onItemClick(android.widget.AdapterView<?> parent, View view, int position, long id) {
                    handleVideoClick(position);
                }
            });
        } else if (relatedList instanceof AdapterLinearLayout) {
            AdapterLinearLayout all = (AdapterLinearLayout) relatedList;
            all.setAdapter(relatedAdapter);
            all.setOnItemClickListener(new AdapterLinearLayout.OnItemClickListener() {
                @Override
                public void onItemClick(AdapterLinearLayout parent, View view, int position, long id) {
                    handleVideoClick(position);
                }
            });
        }

        if (commentsList instanceof android.widget.ListView) {
            ((android.widget.ListView) commentsList).setAdapter(commentsAdapter);
        } else if (commentsList instanceof AdapterLinearLayout) {
            ((AdapterLinearLayout) commentsList).setAdapter(commentsAdapter);
        }

        commentsAdapter.setOnChannelClickListener(new io.github.gohoski.orca.ui.CommentAdapter.OnChannelClickListener() {
            @Override
            public void onChannelClick(String channelId) {
                openChannel(channelId);
            }
        });
    }

    private void openChannel(String channelId) {
        if (channelId == null || channelId.length() == 0) return;
        Intent intent = new Intent(VideoActivity.this, ChannelActivity.class);
        intent.putExtra("ID", channelId);
        startActivity(intent);
    }

    private void setupClickListeners() {
        likeButton = (Button) findViewById(R.id.like);
        dislikeButton = findViewById(R.id.dislike);
        subscribeButton = (Button) findViewById(R.id.subscribe);
        updateLikeDislikeUI();
        updateSubscribeUI();

        if (likeButton != null) {
            likeButton.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View view) {
                    if (!isAuthorized() || ratingTaskRunning) return;
                    int newRating = (currentRating == 1) ? 0 : 1;
                    rateVideoTask = new RateVideoTask(newRating);
                    rateVideoTask.execute(videoId);
                }
            });
        }
        if (dislikeButton != null) {
            dislikeButton.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View view) {
                    if (!isAuthorized() || ratingTaskRunning) return;
                    int newRating = (currentRating == -1) ? 0 : -1;
                    rateVideoTask = new RateVideoTask(newRating);
                    rateVideoTask.execute(videoId);
                }
            });
        }
        if (subscribeButton != null) {
            subscribeButton.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View view) {
                    if (video == null || video.channelId == null || video.channelId.length() == 0) return;
                    boolean targetSubscribe = !(localSubscribedState || isSubscribedState);
                    if (OrcaDatabaseManager.isInitialized()) {
                        if (targetSubscribe) {
                            OrcaDatabaseManager.getInstance().addLocalSubscription(new LocalSubscription(
                                    video.channelId,
                                    video.channel != null ? video.channel : video.channelId,
                                    video.channelThumbnail != null ? video.channelThumbnail : "",
                                    video.subscribers,
                                    System.currentTimeMillis()));
                            localSubscribedState = true;
                            Toast.makeText(context, getString(R.string.subs_channel_added, video.channel), Toast.LENGTH_SHORT).show();
                        } else {
                            OrcaDatabaseManager.getInstance().removeLocalSubscription(video.channelId);
                            localSubscribedState = false;
                            Toast.makeText(context, getString(R.string.subs_channel_removed, video.channel), Toast.LENGTH_SHORT).show();
                        }
                    }
                    updateSubscribeUI();
                    if (isAuthorized() && !subscriptionTaskRunning) {
                        subscribeTask = new SubscribeTask(targetSubscribe);
                        subscribeTask.execute(video.channelId);
                    }
                }
            });
        }

        findViewById(R.id.share).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                showShareMenuDialog();
            }
        });

        View downloadBtn = findViewById(R.id.btn_download);
        if (downloadBtn != null) {
            downloadBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View view) {
                    showDownloadOptionsDialog();
                }
            });
        }
        View backBtn = findViewById(R.id.btn_video_back);
        if (backBtn != null) {
            backBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View view) {
                    onBackPressed();
                }
            });
        }
        View qualityBtn = findViewById(R.id.btn_video_quality);
        if (qualityBtn != null) {
            qualityBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View view) {
                    showQualityDialog();
                }
            });
        }
        View fullscreenTopBtn = findViewById(R.id.btn_video_fullscreen_top);
        if (fullscreenTopBtn != null) {
            fullscreenTopBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View view) {
                    enterFullscreenByConfig();
                }
            });
        }
        View bgBtn = findViewById(R.id.btn_video_background);
        if (bgBtn != null) {
            bgBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View view) {
                    startBackgroundPlayback();
                }
            });
        }
        View pipBtn = findViewById(R.id.btn_video_pip);
        if (pipBtn != null) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
                pipBtn.setVisibility(View.GONE);
            } else {
                pipBtn.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View view) {
                        enterPipMode(false);
                    }
                });
            }
        }
        speedButton = (Button) findViewById(R.id.btn_video_speed);
        timeTextView = (TextView) findViewById(R.id.tv_player_time);
        playerSeekBar = (android.widget.SeekBar) findViewById(R.id.player_seekbar);
        playerPlayPauseButton = (ImageButton) findViewById(R.id.btn_player_play_pause);
        if (playerSeekBar != null) {
            playerSeekBar.setOnSeekBarChangeListener(new android.widget.SeekBar.OnSeekBarChangeListener() {
                @Override
                public void onProgressChanged(android.widget.SeekBar seekBar, int progress, boolean fromUser) {
                    if (fromUser) {
                        int dur = getActiveDurationMs();
                        if (dur > 0 && timeTextView != null) {
                            int target = (int) (((long) progress * (long) dur) / 1000L);
                            timeTextView.setText(Utils.formatDuration(target / 1000) + " / " + Utils.formatDuration(dur / 1000));
                        }
                    }
                }

                @Override
                public void onStartTrackingTouch(android.widget.SeekBar seekBar) {
                    userSeeking = true;
                }

                @Override
                public void onStopTrackingTouch(android.widget.SeekBar seekBar) {
                    userSeeking = false;
                    int dur = getActiveDurationMs();
                    if (dur > 0) {
                        int target = (int) (((long) seekBar.getProgress() * (long) dur) / 1000L);
                        videoPosition = target;
                        if (internalPlayer != null && internalPlayer.isInitialized()) {
                            internalPlayer.seekTo(target);
                        } else if (videoView != null && videoPrepared) {
                            try { videoView.seekTo(target); } catch (Exception ignored) {}
                        }
                        updateTimeReadout(target, dur);
                    }
                }
            });
        }
        if (playerPlayPauseButton != null) {
            playerPlayPauseButton.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View view) {
                    if (internalPlayer != null && internalPlayer.isInitialized()) {
                        internalPlayer.togglePlayPause();
                        updateTimeReadout(getActivePositionMs(), getActiveDurationMs());
                        return;
                    }
                    if (videoView == null || !videoPrepared) return;
                    try {
                        if (videoView.isPlaying()) {
                            videoPosition = videoView.getCurrentPosition();
                            videoView.pause();
                        } else {
                            videoView.start();
                        }
                        updateTimeReadout(Math.max(0, videoView.getCurrentPosition()), Math.max(0, videoView.getDuration()));
                    } catch (Exception ignored) {}
                }
            });
        }
        View rewindBtn = findViewById(R.id.btn_player_rewind_10);
        if (rewindBtn != null) {
            rewindBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View view) {
                    if (internalPlayer != null && internalPlayer.isInitialized()) {
                        internalPlayer.seekBy(-10000L);
                        updateTimeReadout(getActivePositionMs(), getActiveDurationMs());
                        return;
                    }
                    if (videoView == null || !videoPrepared) return;
                    try {
                        int target = Math.max(0, videoView.getCurrentPosition() - 10000);
                        videoPosition = target;
                        videoView.seekTo(target);
                        updateTimeReadout(target, Math.max(0, videoView.getDuration()));
                    } catch (Exception ignored) {}
                }
            });
        }
        View forwardBtn = findViewById(R.id.btn_player_forward_10);
        if (forwardBtn != null) {
            forwardBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View view) {
                    if (internalPlayer != null && internalPlayer.isInitialized()) {
                        internalPlayer.seekBy(10000L);
                        updateTimeReadout(getActivePositionMs(), getActiveDurationMs());
                        return;
                    }
                    if (videoView == null || !videoPrepared) return;
                    try {
                        int dur = Math.max(0, videoView.getDuration());
                        int target = videoView.getCurrentPosition() + 10000;
                        if (dur > 0 && target > dur) target = dur;
                        videoPosition = target;
                        videoView.seekTo(target);
                        updateTimeReadout(target, dur);
                    } catch (Exception ignored) {}
                }
            });
        }
        if (speedButton != null) {
            speedButton.setText(PlaybackSpeed.formatLabel(playbackSpeed));
            speedButton.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View view) {
                    showPlaybackSpeedDialog();
                }
            });
        }
        View openDownloadsBtn = findViewById(R.id.btn_video_downloads);
        if (openDownloadsBtn != null) {
            openDownloadsBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View view) {
                    startActivity(new Intent(VideoActivity.this, DownloadsActivity.class));
                }
            });
        }

        TextView playbackInfo = (TextView) findViewById(R.id.playback_info);
        playbackInfo.setText(getString(R.string.playback_via, getString(R.string.loading_)));
        playbackInfo.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                List<Manager.InstanceInfo> instances = Manager.getInstance().videoInstancesInfo();
                if (instances.isEmpty()) return;
                final List<Object> dialogItems = new ArrayList<Object>();
                String preferredQuality = config.getPreferredQuality();
                String currentApiType = "";
                for (int i = 0; i < instances.size(); i++) {
                    Manager.InstanceInfo info = instances.get(i);
                    if (!info.name.equals(currentApiType)) {
                        currentApiType = info.name;
                        if (!info.supportsAllQualities && !"360".equals(preferredQuality)) {
                            dialogItems.add(currentApiType + " (360p)");
                        } else {
                            dialogItems.add(currentApiType);
                        }
                    }
                    dialogItems.add(info);
                }

                BaseAdapter adapter = new BaseAdapter() {
                    @Override
                    public int getCount() {
                        return dialogItems.size();
                    }

                    @Override
                    public Object getItem(int position) {
                        return dialogItems.get(position);
                    }

                    @Override
                    public long getItemId(int position) {
                        return position;
                    }

                    @Override
                    public boolean isEnabled(int position) {
                        return !(dialogItems.get(position) instanceof String);
                    }

                    @Override
                    public View getView(int position, View convertView, ViewGroup parent) {
                        Object item = dialogItems.get(position);
                        TextView textView = new TextView(context);
                        int padding = (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 12, getResources().getDisplayMetrics());
                        if (item instanceof String) {
                            textView.setText((String) item);
                            textView.setPadding(padding, padding, padding, padding / 2);
                            textView.setTypeface(null, Typeface.BOLD);
                            textView.setTextColor(Color.WHITE);
                            textView.setBackgroundColor(Color.DKGRAY);
                            textView.setTextSize(12);
                        } else {
                            Manager.InstanceInfo info = (Manager.InstanceInfo) item;
                            textView.setText(info.host);
                            textView.setPadding(padding * 2, padding, padding, padding);
                            textView.setTextSize(16);
                            if (OrcaApp.SDK < 11) textView.setTextColor(Color.BLACK);
                        }
                        return textView;
                    }
                };

                new AlertDialog.Builder(context)
                        .setTitle(R.string.select_ins)
                        .setAdapter(adapter, new DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(DialogInterface dialog, int which) {
                                Object selected = dialogItems.get(which);
                                if (selected instanceof Manager.InstanceInfo) {
                                    Manager.InstanceInfo info = (Manager.InstanceInfo) selected;
                                    videoStream = info.instance;
                                    updatePlaybackViaText(info.host);

                                    thumbnail.setVisibility(View.INVISIBLE);
                                    play.setVisibility(View.GONE);
                                    findViewById(R.id.video_loading).setVisibility(View.VISIBLE);

                                    if (videoPlaying || (internalPlayer != null && internalPlayer.isInitialized())) {
                                        resetVideo();
                                    }
                                    findViewById(R.id.video_loading).setVisibility(View.VISIBLE);
                                    resolveStreamTask = new ResolveStreamTask(info.instance);
                                    resolveStreamTask.execute(videoId);
                                }
                            }
                        }).show();
            }
        });

        findViewById(R.id.video_meta).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                if (video == null) return;
                LinearLayout layout = new LinearLayout(context);
                layout.setOrientation(LinearLayout.VERTICAL);
                layout.setPadding(15, 15, 15, 15);

                TextView viewsAndDate = new TextView(context);
                viewsAndDate.setText(getString(R.string.views, NumberFormat.getNumberInstance().format(video.views))
                        + "   " + DateFormat.getDateInstance(DateFormat.LONG, Locale.getDefault()).format(video.publishedAt));
                viewsAndDate.setTypeface(null, Typeface.BOLD);
                viewsAndDate.setPadding(0, 0, 0, 10);
                layout.addView(viewsAndDate);

                TextView desc = new TextView(context);
                desc.setText(video.description);
                desc.setLayoutParams(new ViewGroup.LayoutParams(ViewGroup.LayoutParams.FILL_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                layout.addView(desc);

                ScrollView scroll = new ScrollView(context);
                scroll.addView(layout);

                new AlertDialog.Builder(context).setTitle(R.string.desc).setView(scroll).show();
            }
        });

        findViewById(R.id.channel).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                if (video == null || video.channelId == null || video.channelId.length() == 0) return;
                Intent intent = new Intent(VideoActivity.this, ChannelActivity.class);
                intent.putExtra("ID", video.channelId);
                startActivity(intent);
            }
        });

        View.OnClickListener playVideoListener = new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                playVideo();
            }
        };
        if (thumbnail != null) thumbnail.setOnClickListener(playVideoListener);
        if (play != null) play.setOnClickListener(playVideoListener);

        View fullScreenBtn = findViewById(R.id.full_screen);
        if (fullScreenBtn != null) {
            fullScreenBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View view) {
                    enterFullscreenByConfig();
                }
            });
        }

        if (videoFrame != null) {
            videoFrame.setOnTouchListener(new View.OnTouchListener() {
                @Override
                public boolean onTouch(View v, android.view.MotionEvent event) {
                    if (isFullscreenMode && event.getAction() == android.view.MotionEvent.ACTION_DOWN) {
                        showSystemUI();
                        systemUiHandler.removeCallbacks(hideSystemUiRunnable);
                        systemUiHandler.postDelayed(hideSystemUiRunnable, 5000);
                    }
                    return false;
                }
            });
        }
    }

    private void setupTabHost() {
        final TabHost tabHost = (TabHost) findViewById(android.R.id.tabhost);
        if (tabHost == null) return;
        if (tabHost.getTabWidget() != null && tabHost.getTabWidget().getChildCount() > 0) {
            tabHost.clearAllTabs();
        }
        tabHost.setup();
        // Android Holo has a bug where the first tab gets randomly removed in landscape orientation. It gets back again when the user enters and
        // exits full screen mode, and it isn't present in normal non-tablet UI, so we use a dummy tab as a tablet workaround
        boolean hasDummy = false;
        if (isTablet() && OrcaApp.SDK >= 11) {
            tabHost.addTab(tabHost.newTabSpec("dummy").setIndicator("").setContent(new TabHost.TabContentFactory() {
                public View createTabContent(String tag) {
                    return new View(VideoActivity.this);
                }
            }));
            hasDummy = true;
        }
        tabHost.addTab(tabHost.newTabSpec("related").setIndicator(getString(R.string.related)).setContent(R.id.related));
        tabHost.addTab(tabHost.newTabSpec("comments").setIndicator(getString(R.string.comments)).setContent(R.id.comments));

        TabWidget widget = tabHost.getTabWidget();
        if (widget != null) {
            if (isTablet() && OrcaApp.SDK >= 11) {
                hideDummyTab();
            } else if (OrcaApp.SDK < 11) {
                int height = (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 33f, getResources().getDisplayMetrics());
                for (int i = 0; i < widget.getChildCount(); i++) {
                    View child = widget.getChildAt(i);
                    if (child != null && child.getLayoutParams() != null) {
                        child.getLayoutParams().height = height;
                    }
                }
            }
        }
        tabHost.setOnTabChangedListener(new TabHost.OnTabChangeListener() {
            public void onTabChanged(final String tabId) {
                tabHost.post(new Runnable() {
                    @Override
                    public void run() {
                        if ("related".equals(tabId)) loadRelatedVideos();
                        else loadComments();
                    }
                });

                Runnable layoutFix = new Runnable() {
                    @Override
                    public void run() {
                        if (scrollView != null) {
                            scrollView.requestLayout();
                            scrollView.invalidate();
                        }
                        if (tabsScrollView != null) {
                            tabsScrollView.requestLayout();
                            tabsScrollView.invalidate();
                        }
                        checkVisibleItems();
                    }
                };
                if (tabsScrollView != null) {
                    tabsScrollView.post(layoutFix);
                } else if (scrollView != null) {
                    scrollView.post(layoutFix);
                }
            }
        });

        // If a dummy tab was inserted at index 0, select the "related" tab (index 1) explicitly
        if (hasDummy) tabHost.setCurrentTab(1);
    }

    private void setupScrollHandler() {
        scrollHandler.post(scrollCheckRunnable);
    }

    private android.os.Handler videoTimeoutHandler = new android.os.Handler();
    private Runnable videoTimeoutRunnable = null;

    private void setupVideoTimeout() {
        cancelVideoTimeout();
        videoTimeoutRunnable = new Runnable() {
            @Override
            public void run() {
                if (isFinishing() || (internalPlayer != null && (internalPlayer.isPlaying() || internalPlayer.isReady()))) {
                    return;
                }
                final boolean isOffline = !Utils.hasConnection(context);
                Object instanceToRemove = isUsingMetadataUrl ? api : videoStream;
                if (instanceToRemove != null && !isOffline)
                    Manager.getInstance().removeDeadInstance(instanceToRemove);
                isUsingMetadataUrl = false;
                resetVideo();

                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (isOffline || streamRetryCount < MAX_STREAM_RETRIES) {
                            if (!isOffline) streamRetryCount++;
                            showVideoLoadingUI();
                            resolveStreamTask = new ResolveStreamTask(null);
                            resolveStreamTask.execute(videoId);
                        } else {
                            restoreVideoUI();
                            Toast.makeText(context, R.string.stream_timeout_retries, Toast.LENGTH_SHORT).show();
                        }
                    }
                });
            }
        };
        videoTimeoutHandler.postDelayed(videoTimeoutRunnable, videoBufferTimeout);
    }

    private void cancelVideoTimeout() {
        if (videoTimeoutRunnable != null) {
            videoTimeoutHandler.removeCallbacks(videoTimeoutRunnable);
            videoTimeoutRunnable = null;
        }
    }

    private void loadRelatedVideos() {
        if (relatedLoaded || video == null) return;
        TextView noRelatedView = (TextView) findViewById(R.id.no_related);
        if (isAuthorized()) {
            if (loadPersonalizedRelatedTask != null
                    && loadPersonalizedRelatedTask.getStatus() != LegacyTask.Status.FINISHED) return;
            relatedLoading.setVisibility(View.VISIBLE);
            if (noRelatedView != null) noRelatedView.setVisibility(View.GONE);
            triggerLayoutFix(relatedLoading);
            loadPersonalizedRelatedTask = new LoadPersonalizedRelatedTask();
            loadPersonalizedRelatedTask.execute(videoId);
            return;
        }
        if (video.related != null && !video.related.isEmpty()) {
            relatedVideos.clear();
            relatedVideos.addAll(video.related);
            relatedAdapter.notifyDataSetChanged();
            relatedLoading.setVisibility(View.GONE);
            relatedLoaded = true;
            if (noRelatedView != null) noRelatedView.setVisibility(View.GONE);
            triggerLayoutFix(relatedList);
        } else {
        if (loadRelatedTask != null && loadRelatedTask.getStatus() != LegacyTask.Status.FINISHED) return;
            relatedLoading.setVisibility(View.VISIBLE);
            if (noRelatedView != null) noRelatedView.setVisibility(View.GONE);
            triggerLayoutFix(relatedLoading);
            loadRelatedTask = new LoadRelatedTask();
            loadRelatedTask.execute(videoId);
        }
    }

    private void loadComments() {
        if (commentsLoaded || video == null) return;
        if (video.comments != null && !video.comments.isEmpty()) {
            comments.clear();
            comments.addAll(video.comments);
            commentsAdapter.notifyDataSetChanged();
            commentsLoading.setVisibility(View.GONE);
            commentsLoaded = true;
            triggerLayoutFix(commentsList);
        } else {
            if (loadCommentsTask != null && loadCommentsTask.getStatus() != LegacyTask.Status.FINISHED) return;
            commentsLoading.setVisibility(View.VISIBLE);
            triggerLayoutFix(commentsLoading);
            loadCommentsTask = new LoadCommentsTask();
            loadCommentsTask.execute(videoId);
        }
    }

    /**
     * Fixes hangup found on Android 4.0-4.3 when the MediaPlayer hangs the whole UI before the server responds with a video stream
     */
    private void executeAsyncSetVideoUri(final String targetUrl) {
        new Thread(new Runnable() {
            @Override
            public void run() {
                boolean needsFallback = false;
                try {
                    videoView.setVideoURI(Uri.parse(targetUrl));
                } catch (RuntimeException e) {
                    if (!e.getClass().getSimpleName().contains("CalledFromWrongThreadException")) {
                        needsFallback = true;
                    }
                } catch (Exception e) {
                    needsFallback = true;
                }

                if (needsFallback) {
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            try {
                                videoView.setVideoURI(Uri.parse(targetUrl));
                            } catch (Exception e) { e.printStackTrace(); }
                            videoView.requestFocus(0);
                            setupVideoTimeout();
                            videoView.requestLayout();
                            videoView.invalidate();
                        }
                    });
                } else {
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            videoView.requestFocus(0);
                            setupVideoTimeout();
                            videoView.requestLayout();
                            videoView.invalidate();
                        }
                    });
                }
            }
        }).start();
    }

    private void loadVideoUri(final String targetUrl) {
        if (!PlaybackSource.isValidPlayableUrl(targetUrl)) {
            Log.w("VideoActivity", "Playback error: stage=" + PlaybackErrorMapper.FailureStage.INVALID_STREAM_URL
                    + " reason=loadVideoUri_invalid_url");
            View loading = findViewById(R.id.video_loading);
            if (loading != null) loading.setVisibility(View.GONE);
            showErrorPanel(R.string.player_err_invalid_source);
            return;
        }
        try {
            ensureInternalPlayer();
            hideErrorPanel();
            if (videoView != null) {
                videoView.setVisibility(View.GONE);
            }
            if (orcaPlayerView != null) {
                orcaPlayerView.setVisibility(View.VISIBLE);
            }
            if (overlayRoot != null) {
                overlayRoot.setVisibility(View.VISIBLE);
            }
            if (overlayTitleText != null) {
                if (video != null && video.title != null) {
                    overlayTitleText.setText(video.title);
                }
            }

            PlaybackSource source = currentPlaybackSource;
            if (source == null || !targetUrl.equals(source.url)) {
                boolean isLocal = localPlaybackMode || PlaybackSource.isLocalUri(targetUrl);
                String host = isLocal ? getString(R.string.downloads_title)
                        : (videoStream != null ? videoStream.getHost() : (api != null ? api.getHost() : ""));
                source = PlaybackSource.fromSingleUrl(targetUrl, host, isLocal);
                currentPlaybackSource = source;
            }
            Log.d("VideoActivity", "Loading internal Media3 player: " + source.toSafeDebugString());
            internalPlayer.setSpeed(playbackSpeed);
            internalPlayer.setResizeMode(resizeMode);
            internalPlayer.load(source, Math.max(0L, videoPosition), true);
            ensurePortraitVideoFrameHeight();
            setupVideoTimeout();
        } catch (Exception e) {
            Log.e("VideoActivity", "Playback error: stage=" + PlaybackErrorMapper.FailureStage.PLAYER_INITIALIZATION_FAILED
                    + " exception=" + e.getClass().getSimpleName());
            View loading = findViewById(R.id.video_loading);
            if (loading != null) loading.setVisibility(View.GONE);
            showErrorPanel(R.string.player_err_init_failed);
        }
    }

    /**
     * Android 4.1 has a weird bug with tabs, where if the video is currently playing, the tab contents can disappear.
     * This is especially visible on TouchWiz. This method fixes this issue.
     * @param targetView view to fix
     */
    private void triggerLayoutFix(final View targetView) {
        if (targetView == null) return;
        targetView.post(new Runnable() {
            @Override
            public void run() {
                // 1. Invalidate and lay out the target view
                targetView.requestLayout();
                targetView.invalidate();

                // On tablets, the layout is side-by-side and more stable.
                // We bypass the scroll-nudge and full decor-view invalidations to prevent scrolling stutter.
                if (!isTablet()) {
                    // 2. Invalidate parent scroll views & execute a 1-pixel scroll nudge to force rendering
                    if (scrollView != null) {
                        scrollView.requestLayout();
                        scrollView.invalidate();
                        scrollView.scrollBy(0, 1);
                        scrollView.scrollBy(0, -1);
                    }
                    if (tabsScrollView != null) {
                        tabsScrollView.requestLayout();
                        tabsScrollView.invalidate();
                        tabsScrollView.scrollBy(0, 1);
                        tabsScrollView.scrollBy(0, -1);
                    }

                    // 3. Force the absolute window root to re-evaluate all child views
                    if (getWindow() != null && getWindow().getDecorView() != null) {
                        getWindow().getDecorView().requestLayout();
                        getWindow().getDecorView().invalidate();
                    }
                }

                checkVisibleItems();
            }
        });
    }

    private void onVideoDataLoaded(final Video fetchedVideo) {
        video = fetchedVideo;

        if (video.channelId != null && video.channelThumbnail != null && video.channelThumbnail.length() > 0)
            ChannelIconResolver.setResolved(video.channelId, video.channelThumbnail);
        findViewById(R.id.loading).setVisibility(View.GONE);
        videoLayout.setVisibility(View.VISIBLE);

        ((TextView) findViewById(R.id.title)).setText(video.title);
        ((TextView) findViewById(R.id.channel_title)).setText(video.channel);
        ((TextView) findViewById(R.id.subscribers)).setText(Utils.formatNumber(context, video.subscribers));
        displayedLikes = video.likes;
        updateLikeCountUI();
        ((TextView) findViewById(R.id.views)).setText(getString(R.string.views, Utils.formatNumber(context, video.views)) +
                "   " + Utils.formatTimeAgo(context, video.publishedAt));

        resolvedQuality = determineQuality();
        final String quality = resolvedQuality;
        if (!VideoCache.hasValidStream(videoId, quality)) {
            if (config.isConvertVideos() || !"360".equals(quality) || video.videoUrl == null || video.videoUrl.length() == 0) {
                isUsingMetadataUrl = false;
                if (videoStream == null) {
                    videoStream = selectVideoStream(quality);
                } if (videoStream != null) {
                    updatePlaybackViaText(videoStream.getHost());
                }
            } else {
                isUsingMetadataUrl = true;
                updatePlaybackViaText(api.getHost());
            }
        } else {
            videoStream = VideoCache.getVideoStreamInstance();
            isUsingMetadataUrl = (videoStream == null);
            if (videoStream != null) {
                updatePlaybackViaText(videoStream.getHost());
            } else {
                updatePlaybackViaText(api.getHost());
            }
        }

        ImageLoader.loadImage(video.thumbnail, thumbnail, false);
        ImageLoader.loadImage(video.channelThumbnail, channelThumbnail, false);

        View tabHostView = findViewById(android.R.id.tabhost);
        if (tabHostView != null) {
            tabHostView.setVisibility(View.VISIBLE);
        }

        setupAuthUI();
        loadRelatedVideos();
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        getMenuInflater().inflate(R.menu.menu_video, menu);
        return true;
    }

    @Override
    public boolean onPrepareOptionsMenu(Menu menu) {
        MenuItem qualityItem = menu.findItem(R.id.action_video_quality);
        if (qualityItem != null) {
            qualityItem.setVisible(!config.isConvertVideos());
        }

        MenuItem fullscreenItem = menu.findItem(R.id.action_full_screen);
        if (fullscreenItem != null) {
            boolean isPortrait = getResources().getConfiguration().orientation == Configuration.ORIENTATION_PORTRAIT;
            fullscreenItem.setVisible(isPortrait && !isFullscreenMode);
        }
        return super.onPrepareOptionsMenu(menu);
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        int itemId = item.getItemId();

        if (itemId == R.id.action_video_quality) {
            showQualityDialog();
            return true;
        } else if (itemId == R.id.action_full_screen) {
            enterFullscreenByConfig();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    private void enterFullscreenByConfig() {
        userExitedFullscreen = false;
        isFullscreenMode = true;
        isTabletFullscreen = true;
        if (config.isFullscreenRotateLandscape()) {
            // Lock the orientation to landscape first to block sensor rotation
            setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE);
            if (getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE) {
                // Already in landscape, enter fullscreen directly
                enterFullscreenMode();
            }
            // If in portrait, setRequestedOrientation will trigger onConfigurationChanged,
            // which will subsequently handle entering fullscreen.
        } else {
            enterFullscreenMode();
        }
    }

    private void showShareMenuDialog() {
        final String[] options = new String[] {
                getString(R.string.copy_link),
                getString(R.string.download),
                getString(R.string.share)
        };

        new AlertDialog.Builder(context)
                .setTitle(R.string.share_menu_title)
                .setItems(options, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        dialog.dismiss();
                        switch (which) {
                            case 0: // Copy link
                                copyVideoLink();
                                break;
                            case 1: // Download
                                showDownloadOptionsDialog();
                                break;
                            case 2: // Share in apps
                                shareVideoIntent();
                                break;
                        }
                    }
                })
                .show();
    }

    @SuppressWarnings("deprecation")
    private void copyVideoLink() {
        String url = "https://youtu.be/" + videoId;
        // android.text.ClipboardManager is compatible from Android 1.5 all the way to modern Android
        android.text.ClipboardManager clipboard = (android.text.ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (clipboard != null) {
            clipboard.setText(url);
            Toast.makeText(context, R.string.link_copied, Toast.LENGTH_SHORT).show();
        }
    }

    private void shareVideoIntent() {
        try {
            if (OrcaDatabaseManager.isInitialized() && videoId != null && videoId.length() > 0) {
                String ch = video != null && video.channel != null ? video.channel : "";
                OrcaDatabaseManager.getInstance().recordInteractionAsync(
                        videoId, OrcaDatabaseManager.INTERACTION_SHARE, ch, "");
            }
            startActivity(Intent.createChooser(
                    new Intent(Intent.ACTION_SEND)
                            .setType("text/plain")
                            .putExtra(Intent.EXTRA_TEXT, "https://youtu.be/" + videoId)
                            .putExtra(Intent.EXTRA_SUBJECT, video != null ? video.title : ""),
                    getString(R.string.share)));
        } catch (android.content.ActivityNotFoundException ignored) {}
    }

    /**
     * Renders the download options dialog: a folder path input persisted into the
     * configuration, quality spinner, and an instance picker button that opens a selection dialog.
     */
    private void showDownloadOptionsDialog() {
        if (video == null) {
            Toast.makeText(context, R.string.wait_for_load, Toast.LENGTH_SHORT).show();
            return;
        }

        int pad = (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 16, getResources().getDisplayMetrics());

        LinearLayout layout = new LinearLayout(context);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(pad, pad / 2, pad, 0);

        TextView folderLabel = new TextView(context);
        folderLabel.setText(R.string.download_folder);
        folderLabel.setTypeface(null, Typeface.BOLD);
        folderLabel.setPadding(0, pad / 2, 0, 0);
        layout.addView(folderLabel);

        String savedFolder = config.getDownloadFolder();
        if (savedFolder == null || savedFolder.trim().length() == 0) {
            savedFolder = Config.DEFAULT_DOWNLOAD_FOLDER;
        }
        final EditText folderEdit = new EditText(context);
        folderEdit.setSingleLine(true);
        folderEdit.setText(savedFolder);
        folderEdit.setSelection(savedFolder.length());
        layout.addView(folderEdit);

        final String[] displayQualities = getResources().getStringArray(R.array.qualities);
        final String[] qualities = new String[displayQualities.length];
        for (int i = 0; i < displayQualities.length; i++) {
            qualities[i] = displayQualities[i].replace("p", "");
        }

        LinearLayout qualityRow = new LinearLayout(context);
        qualityRow.setOrientation(LinearLayout.HORIZONTAL);
        qualityRow.setGravity(android.view.Gravity.CENTER_VERTICAL);
        TextView qualityLabel = new TextView(context);
        qualityLabel.setText(R.string.video_quality);
        qualityLabel.setTypeface(null, Typeface.BOLD);
        qualityLabel.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.0f));
        qualityRow.addView(qualityLabel);
        final Spinner qualitySpinner = new Spinner(context);
        ArrayAdapter<CharSequence> qualityAdapter = ArrayAdapter.createFromResource(context, R.array.qualities, android.R.layout.simple_spinner_item);
        qualityAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        qualitySpinner.setAdapter(qualityAdapter);
        setSpinnerSelection(qualitySpinner, config.getPreferredQuality() + "p");
        qualityRow.addView(qualitySpinner, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        layout.addView(qualityRow);

        final List<Manager.InstanceInfo> instances = Manager.getInstance().videoInstancesInfo();
        final List<Object> instanceItems = new ArrayList<Object>();
        Manager.InstanceInfo autoEntry = new Manager.InstanceInfo();
        autoEntry.host = getString(R.string.auto);
        instanceItems.add(autoEntry);
        String currentApiType = "";
        for (int i = 0; i < instances.size(); i++) {
            Manager.InstanceInfo info = instances.get(i);
            if (!info.name.equals(currentApiType)) {
                currentApiType = info.name;
                instanceItems.add(currentApiType);
            }
            instanceItems.add(info);
        }

        int initialPos = resolvePinnedInstancePosition(instanceItems);
        final Manager.InstanceInfo[] selectedInstance = new Manager.InstanceInfo[] {
                (Manager.InstanceInfo) instanceItems.get(initialPos)
        };

        LinearLayout instanceRow = new LinearLayout(context);
        instanceRow.setOrientation(LinearLayout.HORIZONTAL);
        instanceRow.setGravity(android.view.Gravity.CENTER_VERTICAL);
        TextView instanceLabel = new TextView(context);
        instanceLabel.setText(R.string.instance);
        instanceLabel.setTypeface(null, Typeface.BOLD);
        instanceLabel.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.0f));
        instanceRow.addView(instanceLabel);

        final Button instanceButton = new Button(context);
        instanceButton.setText(selectedInstance[0].host);
        instanceButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                BaseAdapter instanceAdapter = new BaseAdapter() {
                    @Override
                    public int getCount() {
                        return instanceItems.size();
                    }

                    @Override
                    public Object getItem(int position) {
                        return instanceItems.get(position);
                    }

                    @Override
                    public long getItemId(int position) {
                        return position;
                    }

                    @Override
                    public boolean isEnabled(int position) {
                        return instanceItems.get(position) instanceof Manager.InstanceInfo;
                    }

                    @Override
                    public View getView(int position, View convertView, ViewGroup parent) {
                        Object item = instanceItems.get(position);
                        TextView textView = new TextView(context);
                        int padding = (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 12, getResources().getDisplayMetrics());
                        if (item instanceof String) {
                            textView.setText((String) item);
                            textView.setPadding(padding, padding, padding, padding / 2);
                            textView.setTypeface(null, Typeface.BOLD);
                            textView.setTextColor(Color.WHITE);
                            textView.setBackgroundColor(Color.DKGRAY);
                            textView.setTextSize(12);
                        } else {
                            Manager.InstanceInfo info = (Manager.InstanceInfo) item;
                            textView.setText(info.host);
                            textView.setPadding(padding * 2, padding, padding, padding);
                            textView.setTextSize(16);
                            if (OrcaApp.SDK < 11) textView.setTextColor(Color.BLACK);
                        }
                        return textView;
                    }
                };

                new AlertDialog.Builder(context)
                        .setTitle(R.string.select_ins)
                        .setAdapter(instanceAdapter, new DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(DialogInterface dialog, int which) {
                                Object selected = instanceItems.get(which);
                                if (selected instanceof Manager.InstanceInfo) {
                                    selectedInstance[0] = (Manager.InstanceInfo) selected;
                                    instanceButton.setText(selectedInstance[0].host);
                                }
                            }
                        })
                        .show();
            }
        });
        instanceRow.addView(instanceButton, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        layout.addView(instanceRow);

        final Button confirmButton = new Button(context);
        confirmButton.setText(android.R.string.ok);
        layout.addView(confirmButton);

        ScrollView scroll = new ScrollView(context);
        scroll.addView(layout);

        AlertDialog.Builder builder = new AlertDialog.Builder(context)
                .setTitle(R.string.download)
                .setView(scroll)
                .setNegativeButton(android.R.string.cancel, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface dialogInterface, int i) {}
                });
        final AlertDialog dialog = builder.create();
        dialog.show();

        confirmButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String path = folderEdit.getText().toString().trim();
                if (path.length() == 0 || !path.startsWith("/")) {
                    Toast.makeText(context, R.string.invalid_path, Toast.LENGTH_SHORT).show();
                    return;
                }
                if (!path.equals(config.getDownloadFolder())) {
                    config.setDownloadFolder(path);
                    ConfigManager.getInstance().saveConfig(config);
                    config = ConfigManager.getInstance().getConfig();
                }
                String selectedQuality = qualities[qualitySpinner.getSelectedItemPosition()];
                VideoStream pinnedInstance = selectedInstance[0] != null ? selectedInstance[0].instance : null;
                dialog.dismiss();
                startVideoDownload(selectedQuality, pinnedInstance);
            }
        });
    }

    /**
     * Finds the dropdown index of the stream instance currently serving this video,
     * falling back to the leading synthetic "Auto" entry. Heading rows are skipped.
     */
    private int resolvePinnedInstancePosition(List<Object> items) {
        String currentHost = videoStream != null ? videoStream.getHost() : null;
        int fallback = 0;
        for (int i = 0; i < items.size(); i++) {
            Object item = items.get(i);
            if (!(item instanceof Manager.InstanceInfo)) continue;
            Manager.InstanceInfo info = (Manager.InstanceInfo) item;
            if (info.instance == null) {
                fallback = i;
            } else if (currentHost != null && currentHost.equals(info.host)) {
                return i;
            }
        }
        return fallback;
    }

    private void setSpinnerSelection(Spinner spinner, String value) {
        for (int i = 0; i < spinner.getCount(); i++) {
            if (spinner.getItemAtPosition(i).toString().equals(value)) {
                spinner.setSelection(i);
                return;
            }
        }
    }

    private String pendingDownloadQuality;
    private VideoStream pendingDownloadInstance;
    private static final int REQ_WRITE_STORAGE = 2001;

    private void startVideoDownload(String quality, VideoStream pinnedInstance) {
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission("android.permission.POST_NOTIFICATIONS")
                != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            pendingDownloadQuality = quality;
            pendingDownloadInstance = pinnedInstance;
            requestPermissions(new String[] { "android.permission.POST_NOTIFICATIONS" }, REQ_POST_NOTIFICATIONS);
            return;
        }
        enqueueBackgroundDownload(quality, pinnedInstance);
    }

    private void enqueueBackgroundDownload(String quality, VideoStream pinnedInstance) {
        if (videoId == null || videoId.length() == 0) return;
        String safeQuality = (quality != null && quality.length() > 0) ? quality : "360";
        String title = (video != null && video.title != null) ? video.title : videoId;
        String thumb = (video != null && video.thumbnail != null) ? video.thumbnail : "";
        String duration = (video != null && video.duration != null) ? video.duration : "";
        String host = pinnedInstance != null
                ? pinnedInstance.getHost()
                : (videoStream != null ? videoStream.getHost() : "");
        String directUrl = (videoUrl != null && videoUrl.startsWith("http")
                && safeQuality.equals(resolvedQuality)) ? videoUrl : "";

        DownloadService.enqueue(
                getApplicationContext(),
                videoId,
                title,
                thumb,
                duration,
                safeQuality,
                directUrl,
                host);
        if (OrcaDatabaseManager.isInitialized()) {
            BehaviorAnalyzer analyzer = BehaviorAnalyzer.getDefault();
            if (analyzer != null) {
                analyzer.recordVideoInteractionAsync(
                        BehaviorAnalyzer.EVENT_VIDEO_SAVED,
                        videoId,
                        video != null ? video.channelId : "",
                        video != null ? video.channel : "",
                        title,
                        "",
                        "download");
            }
        }
        Toast.makeText(context, R.string.downloads_queued_toast, Toast.LENGTH_SHORT).show();
    }

    private void showPlaybackSettingsDialog() {
        final List<String> labels = new ArrayList<String>();
        final List<Runnable> actions = new ArrayList<Runnable>();

        labels.add(getString(R.string.video_quality));
        actions.add(new Runnable() { @Override public void run() { showQualityDialog(); } });

        labels.add(getString(R.string.player_speed) + " (" + PlaybackSpeed.formatLabel(playbackSpeed) + ")");
        actions.add(new Runnable() { @Override public void run() { showPlaybackSpeedDialog(); } });

        labels.add(getString(R.string.player_audio_tracks));
        actions.add(new Runnable() { @Override public void run() { showAudioTrackDialog(); } });

        labels.add(getString(R.string.player_subtitles));
        actions.add(new Runnable() { @Override public void run() { showSubtitleDialog(); } });

        labels.add(getString(R.string.player_resize_mode) + " (" + getString(resizeMode.labelResId) + ")");
        actions.add(new Runnable() { @Override public void run() { cycleResizeMode(); } });

        labels.add(getString(R.string.player_volume));
        actions.add(new Runnable() { @Override public void run() { showVolumeDialog(); } });

        if (videoUrl != null && videoUrl.length() > 0) {
            labels.add(getString(R.string.player_open_external));
            actions.add(new Runnable() {
                @Override
                public void run() {
                    launchExternalPlayer(Uri.parse(videoUrl));
                }
            });
        }

        new AlertDialog.Builder(context)
                .setTitle(R.string.player_settings)
                .setItems(labels.toArray(new CharSequence[0]), new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        if (which >= 0 && which < actions.size()) {
                            actions.get(which).run();
                        }
                    }
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void showAudioTrackDialog() {
        if (internalPlayer == null || !internalPlayer.isInitialized()) {
            Toast.makeText(context, R.string.wait_for_load, Toast.LENGTH_SHORT).show();
            return;
        }
        final List<TrackSelectionHelper.TrackOption> tracks = internalPlayer.getAudioTracks();
        if (tracks.size() <= 1) {
            Toast.makeText(context, R.string.player_audio_single, Toast.LENGTH_SHORT).show();
            return;
        }
        CharSequence[] items = new CharSequence[tracks.size()];
        int checked = 0;
        for (int i = 0; i < tracks.size(); i++) {
            items[i] = tracks.get(i).label;
            if (tracks.get(i).isSelected) checked = i;
        }
        new AlertDialog.Builder(context)
                .setTitle(R.string.player_audio_tracks)
                .setSingleChoiceItems(items, checked, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        dialog.dismiss();
                        internalPlayer.applyAudioTrack(tracks.get(which));
                    }
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void showSubtitleDialog() {
        if (internalPlayer == null || !internalPlayer.isInitialized()) {
            Toast.makeText(context, R.string.wait_for_load, Toast.LENGTH_SHORT).show();
            return;
        }
        final List<TrackSelectionHelper.TrackOption> tracks =
                internalPlayer.getSubtitleTracks(getString(R.string.player_subtitles_off));
        if (tracks.isEmpty()) {
            Toast.makeText(context, R.string.player_subtitles_none, Toast.LENGTH_SHORT).show();
            return;
        }
        CharSequence[] items = new CharSequence[tracks.size()];
        int checked = 0;
        for (int i = 0; i < tracks.size(); i++) {
            items[i] = tracks.get(i).label;
            if (tracks.get(i).isSelected) checked = i;
        }
        new AlertDialog.Builder(context)
                .setTitle(R.string.player_subtitles)
                .setSingleChoiceItems(items, checked, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        dialog.dismiss();
                        internalPlayer.applySubtitleTrack(tracks.get(which));
                    }
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void showVolumeDialog() {
        if (internalPlayer == null) return;
        int pad = (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 20f, getResources().getDisplayMetrics());
        LinearLayout box = new LinearLayout(context);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(pad, pad, pad, pad / 2);

        final android.widget.SeekBar slider = new android.widget.SeekBar(context);
        slider.setMax(100);
        slider.setProgress(Math.round(internalPlayer.getVolume() * 100f));
        slider.setOnSeekBarChangeListener(new android.widget.SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(android.widget.SeekBar seekBar, int progress, boolean fromUser) {
                if (fromUser && internalPlayer != null) {
                    internalPlayer.setVolume(progress / 100f);
                    updateTimeReadout(getActivePositionMs(), getActiveDurationMs());
                }
            }
            @Override public void onStartTrackingTouch(android.widget.SeekBar seekBar) {}
            @Override public void onStopTrackingTouch(android.widget.SeekBar seekBar) {}
        });
        box.addView(slider);

        new AlertDialog.Builder(context)
                .setTitle(R.string.player_volume)
                .setView(box)
                .setPositiveButton(android.R.string.ok, null)
                .show();
    }

    private void showPlaybackSpeedDialog() {
        final String[] labels = PlaybackSpeed.getDisplayLabels();
        int checked = PlaybackSpeed.closestPresetIndex(playbackSpeed);
        new AlertDialog.Builder(context)
                .setTitle(R.string.player_speed)
                .setSingleChoiceItems(labels, checked, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        dialog.dismiss();
                        playbackSpeed = PlaybackSpeed.SUPPORTED_SPEEDS[which];
                        if (speedButton != null) {
                            speedButton.setText(PlaybackSpeed.formatLabel(playbackSpeed));
                        }
                        if (overlaySpeedBtn != null) {
                            overlaySpeedBtn.setText(PlaybackSpeed.formatLabel(playbackSpeed));
                        }
                        if (internalPlayer != null) {
                            internalPlayer.setSpeed(playbackSpeed);
                        }
                        if (activeMediaPlayer != null && videoPrepared) {
                            boolean wasPlaying = false;
                            try { wasPlaying = videoView != null && videoView.isPlaying(); } catch (Exception ignored) {}
                            applyPlaybackSpeedInternal(activeMediaPlayer, playbackSpeed);
                            if (!wasPlaying && videoView != null) {
                                try { videoView.pause(); } catch (Exception ignored) {}
                            }
                        }
                    }
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void applyPlaybackSpeedInternal(MediaPlayer mp, float speed) {
        if (mp == null) return;
        try {
            PlaybackParams params = mp.getPlaybackParams();
            if (params == null) {
                params = new PlaybackParams();
            }
            params.setSpeed(PlaybackSpeed.clamp(speed));
            mp.setPlaybackParams(params);
        } catch (Exception ignored) {}
    }

    private void enterPipMode(boolean silent) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            if (!silent) {
                Toast.makeText(context, R.string.player_pip_unsupported, Toast.LENGTH_SHORT).show();
            }
            return;
        }
        try {
            PictureInPictureParams params = new PictureInPictureParams.Builder()
                    .setAspectRatio(new Rational(16, 9))
                    .build();
            enterPictureInPictureMode(params);
        } catch (Exception e) {
            if (!silent) {
                Toast.makeText(context, R.string.player_pip_unsupported, Toast.LENGTH_SHORT).show();
            }
        }
    }

    private void startBackgroundPlayback() {
        if (videoUrl == null || videoUrl.length() == 0) {
            Toast.makeText(context, R.string.wait_for_load, Toast.LENGTH_SHORT).show();
            return;
        }
        int pos = getActivePositionMs();
        videoPosition = pos;
        if (internalPlayer != null && internalPlayer.isPlaying()) {
            internalPlayer.pause();
        } else if (videoView != null && videoPrepared) {
            try {
                if (videoView.isPlaying()) {
                    videoView.pause();
                }
            } catch (Exception ignored) {}
        }
        String title = (video != null && video.title != null) ? video.title : getString(R.string.app_name);
        String channel = (video != null && video.channel != null) ? video.channel : "";
        handingOffToBackground = true;
        abandonPlayerAudioFocus();
        OrcaPlaybackService.startPlayback(this, videoId, title, channel, videoUrl, pos, playbackSpeed);
        Toast.makeText(context, R.string.player_background_started, Toast.LENGTH_SHORT).show();
        moveTaskToBack(true);
    }

    private boolean requestPlayerAudioFocus() {
        if (audioManager == null) return true;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            AudioAttributes attrs = new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
                    .build();
            audioFocusRequest = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                    .setAudioAttributes(attrs)
                    .setOnAudioFocusChangeListener(audioFocusListener)
                    .build();
            return audioManager.requestAudioFocus(audioFocusRequest) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
        } else {
            return audioManager.requestAudioFocus(
                    audioFocusListener, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN)
                    == AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
        }
    }

    private void abandonPlayerAudioFocus() {
        if (audioManager == null) return;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            if (audioFocusRequest != null) {
                audioManager.abandonAudioFocusRequest(audioFocusRequest);
            }
        } else {
            audioManager.abandonAudioFocus(audioFocusListener);
        }
    }

    private void registerNoisyReceiver() {
        if (noisyReceiverRegistered) return;
        try {
            IntentFilter filter = new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY);
            if (Build.VERSION.SDK_INT >= 33) {
                registerReceiver(becomingNoisyReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
            } else {
                registerReceiver(becomingNoisyReceiver, filter);
            }
            noisyReceiverRegistered = true;
        } catch (Exception ignored) {}
    }

    private void unregisterNoisyReceiver() {
        if (!noisyReceiverRegistered) return;
        try {
            unregisterReceiver(becomingNoisyReceiver);
        } catch (Exception ignored) {}
        noisyReceiverRegistered = false;
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_POST_NOTIFICATIONS) {
            String q = pendingDownloadQuality;
            VideoStream p = pendingDownloadInstance;
            pendingDownloadQuality = null;
            pendingDownloadInstance = null;
            if (grantResults.length == 0 || grantResults[0] != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                Toast.makeText(context, R.string.downloads_notification_permission_info, Toast.LENGTH_LONG).show();
            }
            if (q != null) {
                enqueueBackgroundDownload(q, p);
            }
        } else if (requestCode == REQ_WRITE_STORAGE) {
            String q = pendingDownloadQuality;
            VideoStream p = pendingDownloadInstance;
            pendingDownloadQuality = null;
            pendingDownloadInstance = null;
            if (grantResults.length > 0 && grantResults[0] == android.content.pm.PackageManager.PERMISSION_GRANTED && q != null) {
                enqueueBackgroundDownload(q, p);
            } else {
                Toast.makeText(context, R.string.sd_card, Toast.LENGTH_LONG).show();
            }
        }
    }

    private class UserDownloadTask extends LegacyTask<String, Integer, File> {
        private final String quality;
        private final VideoStream pinnedInstance;
        private android.app.ProgressDialog progressDialog;
        private String errorMessage = null;
        private boolean isNoSpaceError = false;

        public UserDownloadTask(String quality, VideoStream pinnedInstance) {
            this.quality = quality;
            this.pinnedInstance = pinnedInstance;
        }

        @Override
        protected void onPreExecute() {
            progressDialog = new android.app.ProgressDialog(context);
            progressDialog.setTitle(getString(R.string.download));
            progressDialog.setMessage(getString(R.string.resolving_stream));
            progressDialog.setProgressStyle(android.app.ProgressDialog.STYLE_HORIZONTAL);
            progressDialog.setMax(100);
            progressDialog.setIndeterminate(true);
            progressDialog.setCancelable(true);
            progressDialog.setButton(DialogInterface.BUTTON_NEGATIVE, context.getString(android.R.string.cancel), new DialogInterface.OnClickListener() {
                @Override
                public void onClick(DialogInterface dialog, int which) {
                    cancel(true);
                }
            });
            progressDialog.setOnCancelListener(new DialogInterface.OnCancelListener() {
                @Override
                public void onCancel(DialogInterface dialog) {
                    cancel(true);
                }
            });
            progressDialog.show();
        }

        @Override
        protected File doInBackground(String... params) {
            String targetVideoId = params[0];
            String streamUrl = null;
            int timeout = getTimeoutForQuality(quality);

            try {
                Utils.waitForConnection(context);

                // 1. Resolve the stream URL
                if (pinnedInstance != null) {
                    try {
                        streamUrl = pinnedInstance.getVideoUrl(targetVideoId, quality, timeout);
                    } catch (ContentUnavailableException e) {
                        e.printStackTrace();
                        errorMessage = e.getMessage();
                        return null;
                    } catch (Exception e) {
                        e.printStackTrace();
                        errorMessage = context.getString(R.string.download_instance_failed, pinnedInstance.getHost());
                        return null;
                    }
                } else if ("360".equals(quality)) {
                    if (video != null && video.videoUrl != null && video.videoUrl.length() > 0) {
                        streamUrl = video.videoUrl;
                    } else {
                        VideoStream stream = Manager.getInstance().resolveVideoStream(api);
                        if (stream != null) {
                            try {
                                streamUrl = stream.getVideoUrl(targetVideoId, "360", timeout);
                            } catch (Exception ignored) {}
                        }
                        if (streamUrl == null) {
                            streamUrl = Manager.getInstance().getVideoUrl(targetVideoId, "360", timeout, null);
                        }
                    }
                } else {
                    streamUrl = Manager.getInstance().getVideoUrl(targetVideoId, quality, timeout, null);
                }

                if (isCancelled() || streamUrl == null) return null;

                // 2. Prepare destination directory & filename (Scoped Storage compliant on Android 10+)
                String sanitizedTitle = (video != null && video.title != null)
                        ? video.title.replaceAll("[\\\\/:*?\"<>|]", "_").trim()
                        : targetVideoId;
                if (sanitizedTitle.length() == 0) sanitizedTitle = targetVideoId;
                String finalFileName = sanitizedTitle + "_" + quality + "p.mp4";

                boolean useMediaStore = android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q;
                File downloadDir;
                if (useMediaStore) {
                    downloadDir = VideoStorage.getAppDownloadsDir(context);
                } else {
                    String folderPath = config.getDownloadFolder();
                    if (folderPath == null || folderPath.trim().length() == 0 || !folderPath.startsWith("/")) {
                        folderPath = Config.DEFAULT_DOWNLOAD_FOLDER;
                    }
                    downloadDir = new File(folderPath.trim());
                    if (!downloadDir.exists()) downloadDir.mkdirs();
                    if (!downloadDir.canWrite()) {
                        downloadDir = VideoStorage.getAppDownloadsDir(context);
                    }
                }

                long availableSpace = VideoStorage.getAvailableBytes(downloadDir);
                if (availableSpace < VideoStorage.MIN_FREE_BYTES) {
                    isNoSpaceError = true;
                    return null;
                }

                File destinationFile = new File(downloadDir, finalFileName);

                // 3. Download using HttpClient with progress reporting
                HttpClient.downloadToFile(streamUrl, destinationFile.getAbsolutePath(), timeout, new HttpClient.DownloadProgressListener() {
                    private long lastUpdateTime = 0;
                    private long lastUpdateBytes = 0;

                    @Override
                    public boolean onProgress(long bytesDownloaded, long totalBytes) {
                        if (isCancelled()) return false;
                        long currentTime = System.currentTimeMillis();
                        if (lastUpdateTime == 0) {
                            lastUpdateTime = currentTime;
                            lastUpdateBytes = bytesDownloaded;
                            return true;
                        }

                        long timeElapsed = currentTime - lastUpdateTime;
                        if (timeElapsed >= 500) {
                            long bytesSentInInterval = bytesDownloaded - lastUpdateBytes;
                            int speedKB = 0;
                            if (timeElapsed > 0) {
                                speedKB = (int) ((bytesSentInInterval * 1000) / (timeElapsed * 1024));
                            }
                            int percent = -1;
                            if (totalBytes > 0) {
                                percent = (int) ((bytesDownloaded * 100) / totalBytes);
                            }
                            publishProgress(percent, speedKB, (int) (bytesDownloaded / 1024));
                            lastUpdateTime = currentTime;
                            lastUpdateBytes = bytesDownloaded;
                        }
                        return true;
                    }
                });

                if (isCancelled()) return null;
                if (useMediaStore) {
                    try {
                        VideoStorage.saveToMediaStoreDownloads(context, destinationFile, finalFileName);
                    } catch (Exception msEx) {
                        msEx.printStackTrace();
                    }
                }
                return destinationFile;

            } catch (Exception e) {
                e.printStackTrace();
                errorMessage = e.getMessage();
                if (e instanceof IOException && errorMessage != null &&
                        (errorMessage.toLowerCase().contains("no space left") || errorMessage.contains("ENOSPC"))) {
                    isNoSpaceError = true;
                }
                return null;
            }
        }

        @Override
        protected void onProgressUpdate(Integer... values) {
            if (isCancelled() || progressDialog == null || !progressDialog.isShowing()) return;

            if (progressDialog.isIndeterminate()) {
                progressDialog.setIndeterminate(false);
                progressDialog.setMessage(getString(R.string.downloading));
            }

            if (values.length >= 2) {
                int percent = values[0];
                int speedKB = values[1];
                if (percent >= 0) {
                    progressDialog.setProgress(percent);
                    progressDialog.setMessage(getString(R.string.download_speed_only, speedKB));
                } else if (values.length >= 3) {
                    double downloadedMB = values[2] / 1024.0;
                    progressDialog.setMessage(String.format(getString(R.string.download_progress_mb), downloadedMB, speedKB));
                }
            }
        }

        @Override
        protected void onPostExecute(File resultFile) {
            if (progressDialog != null && progressDialog.isShowing()) {
                progressDialog.dismiss();
            }

            if (isNoSpaceError) {
                Toast.makeText(context, R.string.sd_card_space, Toast.LENGTH_LONG).show();
                return;
            }

            if (resultFile != null && resultFile.exists()) {
                Toast.makeText(context, getString(R.string.download_complete, resultFile.getName()), Toast.LENGTH_LONG).show();
                if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.Q) {
                    try {
                        android.media.MediaScannerConnection.scanFile(
                                context, new String[] { resultFile.getAbsolutePath() }, new String[] { "video/mp4" }, null);
                    } catch (Exception ignored) {}
                }
            } else {
                if (errorMessage != null && errorMessage.length() > 0) {
                    Toast.makeText(context, errorMessage, Toast.LENGTH_SHORT).show();
                } else {
                    Toast.makeText(context, R.string.download_failed, Toast.LENGTH_SHORT).show();
                }
            }
        }

        @Override
        protected void onCancelled() {
            if (progressDialog != null && progressDialog.isShowing()) {
                progressDialog.dismiss();
            }
        }
    }

    /**
     * Renders quality options selection dialog. Includes warning prompts for high quality choices
     * and duration restriction validations based on standard player behavior.
     */
    private void showQualityDialog() {
        // First prefer real adaptive tracks exposed by Media3 (HLS/DASH) when available.
        if (internalPlayer != null && internalPlayer.isInitialized()) {
            final List<TrackSelectionHelper.QualityItem> media3Qualities =
                    internalPlayer.getVideoQualities(getString(R.string.player_quality_auto));
            if (media3Qualities.size() > 1) {
                CharSequence[] labels = new CharSequence[media3Qualities.size()];
                int checked = 0;
                for (int i = 0; i < media3Qualities.size(); i++) {
                    labels[i] = media3Qualities.get(i).label;
                    if (media3Qualities.get(i).isSelected) checked = i;
                }
                new AlertDialog.Builder(context)
                        .setTitle(R.string.select_quality)
                        .setSingleChoiceItems(labels, checked, new DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(DialogInterface dialog, int which) {
                                dialog.dismiss();
                                internalPlayer.applyVideoQuality(media3Qualities.get(which));
                            }
                        })
                        .setNegativeButton(android.R.string.cancel, null)
                        .show();
                return;
            }
        }

        // Next prefer real extracted stream qualities from Invidious/Piped (never invent fake qualities!).
        if (currentPlaybackSource != null && currentPlaybackSource.qualities.size() > 1) {
            final List<PlaybackSource.QualityOption> realOpts = currentPlaybackSource.qualities;
            CharSequence[] labels = new CharSequence[realOpts.size()];
            int checked = 0;
            for (int i = 0; i < realOpts.size(); i++) {
                PlaybackSource.QualityOption opt = realOpts.get(i);
                labels[i] = opt.label;
                if (opt.url.equals(currentPlaybackSource.url)) {
                    checked = i;
                }
            }
            new AlertDialog.Builder(context)
                    .setTitle(R.string.select_quality)
                    .setSingleChoiceItems(labels, checked, new DialogInterface.OnClickListener() {
                        @Override
                        public void onClick(DialogInterface dialog, int which) {
                            dialog.dismiss();
                            PlaybackSource.QualityOption chosen = realOpts.get(which);
                            if (chosen.url.equals(currentPlaybackSource.url)) return;
                            currentPlaybackSource = currentPlaybackSource.withSelectedQuality(chosen);
                            videoUrl = chosen.url;
                            if (internalPlayer != null) {
                                internalPlayer.switchSourceKeepingPosition(currentPlaybackSource);
                            }
                        }
                    })
                    .setNegativeButton(android.R.string.cancel, null)
                    .show();
            return;
        }

        if (video == null) {
            Toast.makeText(context, R.string.wait_for_load, Toast.LENGTH_SHORT).show();
            return;
        }

        if (video.length > 3600) {
            Toast.makeText(context, R.string.long_360, Toast.LENGTH_LONG).show();
            return;
        }

        String currentQuality = config.getPreferredQuality();
        if (currentQuality == null) {
            currentQuality = "360";
        }

        final String[] displayQualities = getResources().getStringArray(R.array.qualities);
        final String[] qualities = new String[displayQualities.length];
        for (int i = 0; i < displayQualities.length; i++) {
            qualities[i] = displayQualities[i].replace("p", "");
        }

        int checkedItem = 0;
        for (int i = 0; i < qualities.length; i++) {
            if (qualities[i].equals(currentQuality)) {
                checkedItem = i;
                break;
            }
        }

        new AlertDialog.Builder(context)
                .setTitle(R.string.select_quality)
                .setSingleChoiceItems(displayQualities, checkedItem, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        dialog.dismiss();
                        final String selectedQuality = qualities[which];
                        if (selectedQuality.equals(config.getPreferredQuality())) return; // Avoid unnecessary reloads if selecting the same quality

                        if ("1080".equals(selectedQuality)) {
                            new AlertDialog.Builder(context)
                                    .setTitle(android.R.string.dialog_alert_title)
                                    .setMessage(R.string.experimental_1080)
                                    .setPositiveButton(android.R.string.yes, new DialogInterface.OnClickListener() {
                                        @Override
                                        public void onClick(DialogInterface d, int w) {
                                            applyQuality(selectedQuality);
                                        }
                                    })
                                    .setNegativeButton(android.R.string.cancel, null)
                                    .show();
                        } else applyQuality(selectedQuality);
                    }
                }).setNegativeButton(android.R.string.cancel, null).show();
    }

    /**
     * Formally saves the preferred quality selection, stops existing play states,
     * and performs stream re-resolution.
     */
    private void applyQuality(String newQuality) {
        config.setPreferredQuality(newQuality);
        ConfigManager.getInstance().saveConfig(config);
        config = ConfigManager.getInstance().getConfig();

        resolvedQuality = newQuality;
        videoBufferTimeout = getTimeoutForQuality(newQuality);

        try {
            int pos = getActivePositionMs();
            if (pos > 0) {
                videoPosition = pos;
            }
        } catch (Exception ignored) {}

        resetVideo();
        restoreVideoUI();

        if (video != null) {
            showVideoLoadingUI();
            updateProgressMessage(newQuality);

            if (resolveStreamTask != null) {
                resolveStreamTask.cancel(true);
            }
            if (downloadVideoTask != null) {
                downloadVideoTask.cancel(true);
            }

            if (VideoCache.hasValidStream(videoId, newQuality)) {
                String cachedUrl = VideoCache.getStreamUrl();
                if (PlaybackSource.isValidPlayableUrl(cachedUrl)) {
                    videoUrl = cachedUrl;
                    videoStream = VideoCache.getVideoStreamInstance();
                    isUsingMetadataUrl = (videoStream == null);
                    currentPlaybackSource = null;
                    proceedPlay(videoUrl);
                    return;
                } else {
                    VideoCache.clearStream();
                }
            }

            boolean hasValidMetadataUrl = video.videoUrl != null && PlaybackSource.isValidPlayableUrl(video.videoUrl);
            if (config.isConvertVideos() || !"360".equals(newQuality) || !hasValidMetadataUrl) {
                isUsingMetadataUrl = false;
                currentPlaybackSource = null;

                if (videoStream == null) {
                    videoStream = selectVideoStream(newQuality);
                }

                resolveStreamTask = new ResolveStreamTask(videoStream, newQuality);
                resolveStreamTask.execute(videoId, newQuality);
            } else {
                isUsingMetadataUrl = true;
                currentPlaybackSource = null;
                videoUrl = video.videoUrl;
                VideoCache.putStream(videoId, videoUrl, "360", videoStream);
                proceedPlay(videoUrl);
            }
        }
    }

    private class LoadVideoTask extends LegacyTask<String, Void, Video> {
        private boolean contentUnavailable;
        private String unavailableReason;
        private Throwable lastError;

        @Override
        protected Video doInBackground(String... params) {
            try {
                if (isCancelled()) return null;
                return api.getVideo(params[0]);
            } catch (ContentUnavailableException e) {
                contentUnavailable = true;
                lastError = e;
                unavailableReason = e.getMessage() != null ? e.getMessage().toLowerCase() : "";
                Log.w("VideoActivity", "Playback error: stage=" + PlaybackErrorMapper.FailureStage.DETAILS_LOADING_FAILED
                        + " reason=content_unavailable host=" + (api != null ? api.getHost() : "unknown"));
                return null;
            } catch (Exception e) {
                lastError = e;
                PlaybackErrorMapper.FailureStage stage = PlaybackErrorMapper.isNetworkThrowable(e)
                        ? PlaybackErrorMapper.FailureStage.NETWORK_ERROR
                        : PlaybackErrorMapper.FailureStage.DETAILS_LOADING_FAILED;
                Log.w("VideoActivity", "Playback error: stage=" + stage
                        + " exception=" + e.getClass().getSimpleName()
                        + " host=" + (api != null ? api.getHost() : "unknown"));
                return null;
            }
        }

        @Override
        protected void onPostExecute(final Video fetchedVideo) {
            if (isCancelled()) return;
            if (fetchedVideo == null) {
                View loadingView = findViewById(R.id.loading);
                if (loadingView != null) loadingView.setVisibility(View.GONE);
                if (contentUnavailable) {
                    int msgRes = R.string.player_error_unavailable;
                    if (unavailableReason != null) {
                        if (unavailableReason.contains("age")) {
                            msgRes = R.string.player_error_age;
                        } else if (unavailableReason.contains("region") || unavailableReason.contains("country") || unavailableReason.contains("geo")) {
                            msgRes = R.string.player_error_region;
                        } else if (unavailableReason.contains("live")) {
                            msgRes = R.string.player_error_live;
                        }
                    }
                    Toast.makeText(context, msgRes, Toast.LENGTH_LONG).show();
                } else if (PlaybackErrorMapper.isNetworkThrowable(lastError)) {
                    Toast.makeText(context, R.string.player_err_network, Toast.LENGTH_SHORT).show();
                } else {
                    Toast.makeText(context, R.string.metadata_fail, Toast.LENGTH_SHORT).show();
                }
                return;
            }

            VideoCache.put(videoId, fetchedVideo, api);
            onVideoDataLoaded(fetchedVideo);
        }
    }

    private class ResolveStreamTask extends LegacyTask<String, String, String> {
        private VideoStream targetInstance;
        private VideoStream[] successInstance = new VideoStream[1];
        private PlaybackSource resolvedSource = null;
        private Throwable lastError;
        private String errorMessage;
        private boolean isFileNotFound;
        private boolean isInvalidUrl;
        private String requestedQuality;
        private String taskQuality;
        private final Manager.InstanceAttemptListener attemptListener = new Manager.InstanceAttemptListener() {
            @Override
            public void onInstanceAttempt(VideoStream instance) {
                publishProgress(instance.getHost());
            }
        };

        ResolveStreamTask(VideoStream targetInstance) {
            this.targetInstance = targetInstance;
        }

        ResolveStreamTask(VideoStream targetInstance, String quality) {
            this.targetInstance = targetInstance;
            this.taskQuality = quality;
        }

        @Override
        protected void onPreExecute() {
            if (targetInstance == null) {
                if (videoStream == null) {
                    String quality = taskQuality != null ? taskQuality : config.getPreferredQuality();
                    videoStream = selectVideoStream(quality);
                }
            } else {
                videoStream = targetInstance;
            }
            if (videoStream != null) {
                updatePlaybackViaText(videoStream.getHost());
            } else if (api != null) {
                updatePlaybackViaText(api.getHost());
            }
        }

        @Override
        protected String doInBackground(String... params) {
            try {
                Utils.waitForConnection(context);
            } catch (IOException e) {
                lastError = e;
                return null;
            }
            try {
                String id = params[0];
                if (isCancelled()) return null;
                File cachedVideo = getCachedVideoFile(id);
                if (cachedVideo.exists()) return cachedVideo.getAbsolutePath();
                String quality = params.length > 1 ? params[1] : (taskQuality != null ? taskQuality : (resolvedQuality != null ? resolvedQuality : config.getPreferredQuality()));
                if (quality == null) {
                    quality = "360";
                }
                requestedQuality = quality;
                int timeout = getTimeoutForQuality(quality);
                if (targetInstance != null) {
                    try {
                        if (config.isConvertVideos() && targetInstance instanceof Conversion) {
                            if (isCancelled()) return null;
                            String convUrl = ((Conversion) targetInstance).getConvUrl(id, Codec.fromIndex(config.getConvertCodec()));
                            if (!PlaybackSource.isValidPlayableUrl(convUrl)) {
                                isInvalidUrl = true;
                                throw new IOException("INVALID_STREAM_URL: Invalid conversion URL");
                            }
                            return convUrl;
                        }
                        if (isCancelled()) return null;
                        resolvedSource = StreamSourceResolver.resolveFromInstance(targetInstance, id, quality, timeout);
                        if (resolvedSource != null && PlaybackSource.isValidPlayableUrl(resolvedSource.url)) {
                            return resolvedSource.url;
                        }
                        isInvalidUrl = true;
                    } catch (Exception e) {
                        if (isCancelled()) return null;
                        lastError = e;
                        if (e.getMessage() != null && e.getMessage().startsWith("INVALID_STREAM_URL:")) {
                            isInvalidUrl = true;
                        }
                        if (e instanceof java.io.FileNotFoundException && !config.isConvertVideos()) {
                            throw e;
                        }
                        if (config.isConvertVideos() && targetInstance instanceof Conversion) {
                            Manager.getInstance().getConversion().remove((Conversion) targetInstance);
                        }
                        targetInstance = null;
                    }
                }
                if (isCancelled()) return null;
                if (config.isConvertVideos()) {
                    String convUrl = Manager.getInstance().getConvUrl(id, quality, Codec.fromIndex(config.getConvertCodec()), successInstance, attemptListener);
                    if (!PlaybackSource.isValidPlayableUrl(convUrl)) {
                        isInvalidUrl = true;
                        throw new IOException("INVALID_STREAM_URL: Invalid conversion URL");
                    }
                    return convUrl;
                }
                resolvedSource = StreamSourceResolver.resolveWithFallback(id, quality, timeout, successInstance, attemptListener);
                if (resolvedSource != null && PlaybackSource.isValidPlayableUrl(resolvedSource.url)) {
                    isInvalidUrl = false;
                    return resolvedSource.url;
                }
                isInvalidUrl = true;
                return null;
            } catch (java.io.FileNotFoundException e) {
                isFileNotFound = true;
                lastError = e;
                errorMessage = e.getMessage();
                return null;
            } catch (Exception e) {
                lastError = e;
                if (e.getMessage() != null && e.getMessage().startsWith("INVALID_STREAM_URL:")) {
                    isInvalidUrl = true;
                }
                errorMessage = e.getMessage();
                return null;
            }
        }

        @Override
        protected void onProgressUpdate(String... values) {
            if (isCancelled()) return;
            if (values != null && values.length > 0 && values[0] != null) {
                updatePlaybackViaText(values[0]);
            }
        }

        @Override
        protected void onPostExecute(String resultUrl) {
            if (isCancelled()) return;
            isUsingMetadataUrl = false;

            if (resultUrl != null && PlaybackSource.isValidPlayableUrl(resultUrl)) {
                if (successInstance[0] != null) {
                    videoStream = successInstance[0];
                }
                if (resolvedSource != null && resultUrl.equals(resolvedSource.url)) {
                    currentPlaybackSource = resolvedSource;
                } else {
                    boolean isLocal = VideoStorage.isCachedVideoPath(context, resultUrl);
                    currentPlaybackSource = PlaybackSource.fromSingleUrl(
                            resultUrl,
                            videoStream != null ? videoStream.getHost() : "",
                            isLocal);
                }
                VideoCache.putStream(videoId, resultUrl, requestedQuality, videoStream);
                if (VideoStorage.isCachedVideoPath(context, resultUrl)) {
                    updatePlaybackViaText(getString(R.string.cache));
                    proceedPlay(resultUrl);
                } else {
                    if (videoStream != null) updatePlaybackViaText(videoStream.getHost());
                    TextView progressView = (TextView) findViewById(R.id.video_progress);
                    if (config.isConvertVideos()) {
                        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                        if (progressView != null) {
                            progressView.setText(R.string.conv_long);
                            progressView.setVisibility(View.VISIBLE);
                        }
                        proceedPlay(resultUrl);
                    } else {
                        proceedPlay(resultUrl);
                    }
                }
            } else if (isFileNotFound) {
                if ("360".equals(requestedQuality)) {
                    resetVideo();
                    restoreVideoUI();
                    if (targetInstance != null) {
                        Manager.getInstance().removeDeadInstance(targetInstance);
                    }
                    Log.w("VideoActivity", "Playback error: stage=" + PlaybackErrorMapper.FailureStage.STREAM_EXTRACTION_FAILED
                            + " reason=file_not_found quality=360");
                    Toast.makeText(context, R.string.all_instances_failed, Toast.LENGTH_SHORT).show();
                } else {
                    Toast.makeText(context, R.string.no_quality, Toast.LENGTH_SHORT).show();
                    videoBufferTimeout = 60000;
                    if (video != null && video.videoUrl != null && PlaybackSource.isValidPlayableUrl(video.videoUrl)) {
                        isUsingMetadataUrl = true;
                        currentPlaybackSource = null;
                        if (api != null) updatePlaybackViaText(api.getHost());
                        proceedPlay(video.videoUrl);
                    } else {
                        isUsingMetadataUrl = false;
                        currentPlaybackSource = null;
                        resolveStreamTask = new ResolveStreamTask(null, "360");
                        resolveStreamTask.execute(videoId, "360");
                    }
                }
            } else {
                PlaybackErrorMapper.FailureStage stage = PlaybackErrorMapper.classifyExtractionFailure(lastError, isInvalidUrl);
                Log.w("VideoActivity", "Playback error: stage=" + stage
                        + " quality=" + requestedQuality
                        + " exception=" + (lastError != null ? lastError.getClass().getSimpleName() : "none")
                        + " host=" + (videoStream != null ? videoStream.getHost() : (api != null ? api.getHost() : "unknown")));
                resetVideo();
                restoreVideoUI();
                updatePlaybackViaText(videoStream != null ? videoStream.getHost() : (api != null ? api.getHost() : ""));

                int msgRes;
                if (stage == PlaybackErrorMapper.FailureStage.INVALID_STREAM_URL) {
                    msgRes = R.string.player_err_invalid_source;
                } else if (stage == PlaybackErrorMapper.FailureStage.NETWORK_ERROR) {
                    msgRes = R.string.player_err_network;
                } else if (targetInstance != null) {
                    Manager.getInstance().removeDeadInstance(targetInstance);
                    msgRes = R.string.instance_connect_failed;
                } else {
                    msgRes = R.string.player_err_stream_extraction;
                }
                Toast.makeText(context, msgRes, Toast.LENGTH_SHORT).show();
            }
        }
    }

    /**
     * Launches an external player for the given video URI.
     * The loading spinner stays visible briefly so the video box shows as loading
     * while the system "Open with" dialog is up; once the delay elapses the
     * thumbnail and play button are restored, so returning from the player
     * does not leave a blank box.
     *
     * @param data the video URI to open with an external application
     */
    private void launchExternalPlayer(Uri data) {
        Intent intent = new Intent(Intent.ACTION_VIEW);
        String mime = PlaybackSource.detectMimeType(data != null ? data.toString() : "", null);
        intent.setDataAndType(data, mime != null ? mime : "video/*");
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            startActivity(intent);
            addToHistory();
            externalPlayerHandler.removeCallbacks(externalPlayerRestoreRunnable);
            externalPlayerHandler.postDelayed(externalPlayerRestoreRunnable, EXTERNAL_PLAYER_RESTORE_DELAY);
        } catch (Exception e) {
            Toast.makeText(context, R.string.player_no_external_app, Toast.LENGTH_SHORT).show();
        }
    }

    private void proceedPlay(final String targetUrl) {
        String playableUrl = VideoStorage.toPlayableUri(context, targetUrl);
        if (!PlaybackSource.isValidPlayableUrl(playableUrl)) {
            Log.w("VideoActivity", "Playback error: stage=" + PlaybackErrorMapper.FailureStage.INVALID_STREAM_URL
                    + " reason=proceedPlay_invalid_url");
            View loading = findViewById(R.id.video_loading);
            if (loading != null) loading.setVisibility(View.GONE);
            showErrorPanel(R.string.player_err_invalid_source);
            return;
        }
        boolean isLocal = VideoStorage.isCachedVideoPath(context, targetUrl);
        boolean shouldStream = config.isStreamPlayback() || isLocal;

        if (isLocal)
            updatePlaybackViaText(getString(R.string.cache));
        else if (isUsingMetadataUrl && api != null)
            updatePlaybackViaText(api.getHost());
        else if (videoStream != null)
            updatePlaybackViaText(videoStream.getHost());

        // Internal Media3 player is ALWAYS the default for normal playback.
        // External player is strictly a manual user choice via the player menu.
        resetVideo();
        videoPlaying = true;

        if (isActivityStopped) {
            videoUrl = shouldStream ? playableUrl : null;
            if (!shouldStream) {
                downloadVideoTask = new DownloadVideoTask();
                downloadVideoTask.execute(targetUrl);
            }
            return;
        }

        attachVideoListeners();

        if (shouldStream) {
            videoUrl = playableUrl;
            if (isLocal) {
                currentPlaybackSource = PlaybackSource.fromSingleUrl(playableUrl, getString(R.string.cache), true);
            }
            if (orcaPlayerView != null) orcaPlayerView.setVisibility(View.VISIBLE);
            loadVideoUri(playableUrl);
        } else {
            videoUrl = null;
            downloadVideoTask = new DownloadVideoTask();
            downloadVideoTask.execute(targetUrl);
        }
    }

    private class DownloadVideoTask extends LegacyTask<String, Integer, File> {
        private TextView progressView;
        private boolean storageUnavailable = false;
        private boolean noSpaceError = false;

        @Override
        protected void onPreExecute() {
            progressView = (TextView) findViewById(R.id.video_progress);
            progressView.setVisibility(View.VISIBLE);
            // Prevent the screen from going to sleep while downloading
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        }

        @Override
        protected File doInBackground(String... params) {
            try {
                String downloadUrl = params[0];
                File videoFile = VideoStorage.getDownloadFile(context, videoId);
                if (videoFile == null) {
                    storageUnavailable = !VideoStorage.hasWritableStorage(context);
                    noSpaceError = !storageUnavailable;
                    return null;
                }
                if (!videoFile.exists()) {
                    int timeout = config.isConvertVideos() ? HttpClient.CONVERSION_TIMEOUT : videoBufferTimeout;
                    HttpClient.downloadToFile(downloadUrl, videoFile.getAbsolutePath(), timeout, new HttpClient.DownloadProgressListener() {
                        private long lastUpdateTime = 0;
                        private long lastUpdateBytes = 0;

                        @Override
                        public boolean onProgress(final long bytesDownloaded, final long totalBytes) {
                            if (isCancelled()) return false;

                            // Don't overwrite the "Converting..." label until the server starts sending data
                            if (bytesDownloaded == 0) return true;

                            long currentTime = System.currentTimeMillis();
                            if (lastUpdateTime == 0) {
                                lastUpdateTime = currentTime;
                                lastUpdateBytes = bytesDownloaded;
                                return true;
                            }

                            long timeElapsed = currentTime - lastUpdateTime;
                            if (timeElapsed >= 500) {
                                long bytesSentInInterval = bytesDownloaded - lastUpdateBytes;
                                int speedKB = 0;
                                if (timeElapsed > 0) {
                                    speedKB = (int) ((bytesSentInInterval * 1000) / (timeElapsed * 1024));
                                }
                                int percent = -1;
                                if (totalBytes > 0) {
                                    percent = (int) ((bytesDownloaded * 100) / totalBytes);
                                }

                                // Pass current progress, instantaneous speed, and total KB downloaded
                                publishProgress(percent, speedKB, (int) (bytesDownloaded / 1024));

                                lastUpdateTime = currentTime;
                                lastUpdateBytes = bytesDownloaded;
                            }
                            return true;
                        }
                    });
                }
                if (isCancelled()) return null;
                return videoFile;
            } catch (Exception e) {
                e.printStackTrace();
                String msg = e.getMessage();
                if (e instanceof IOException && msg != null &&
                        (msg.toLowerCase().contains("no space left") || msg.contains("ENOSPC"))) {
                    noSpaceError = true;
                }
                return null;
            }
        }

        @Override
        protected void onProgressUpdate(Integer... values) {
            if (values.length >= 2) {
                int percent = values[0];
                int speedKB = values[1];
                if (percent >= 0) {
                    progressView.setText(getString(R.string.download_progress_percent, percent, speedKB));
                } else {
                    if (values.length >= 3) {
                        double downloadedMB = values[2] / 1024.0;
                        progressView.setText(String.format(getString(R.string.download_progress_mb), downloadedMB, speedKB));
                    } else {
                        progressView.setText(getString(R.string.download_speed, speedKB));
                    }
                }
            } else if (values.length == 1) {
                progressView.setText(getString(R.string.percent, values[0]));
            }
        }

        @Override
        protected void onCancelled() {
            // Restore screen sleep behavior if download was aborted
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            if (progressView != null) {
                progressView.setVisibility(View.GONE);
            }
        }

        @Override
        protected void onPostExecute(File videoFile) {
            if (isCancelled()) return;
            if (progressView != null) progressView.setVisibility(View.GONE);

            if (storageUnavailable) {
                resetVideo(); restoreVideoUI();
                Toast.makeText(context, R.string.storage_unavailable, Toast.LENGTH_LONG).show();
                return;
            } else if (noSpaceError) {
                resetVideo(); restoreVideoUI();
                Toast.makeText(context, R.string.storage_space, Toast.LENGTH_LONG).show();
                return;
            }

            if (videoFile != null) {
                String playableUrl = VideoStorage.toPlayableUri(context, videoFile.getAbsolutePath());
                resetVideo();
                videoUrl = playableUrl;
                currentPlaybackSource = PlaybackSource.fromSingleUrl(playableUrl, getString(R.string.cache), true);
                videoPlaying = true;
                if (isActivityStopped) return;
                attachVideoListeners();

                if (orcaPlayerView != null) orcaPlayerView.setVisibility(View.VISIBLE);
                loadVideoUri(videoUrl);
            } else {
                boolean isOffline = !Utils.hasConnection(context);
                Object instanceToRemove = isUsingMetadataUrl ? api : videoStream;
                if (instanceToRemove != null && !isOffline) {
                    Manager.getInstance().removeDeadInstance(instanceToRemove);
                }
                isUsingMetadataUrl = false;
                resetVideo();

                if (isOffline || streamRetryCount < MAX_STREAM_RETRIES) {
                    if (!isOffline) streamRetryCount++;
                    showVideoLoadingUI();
                    resolveStreamTask = new ResolveStreamTask(null);
                    resolveStreamTask.execute(videoId);
                } else {
                    restoreVideoUI();
                    Toast.makeText(context, R.string.download_failed_retries, Toast.LENGTH_SHORT).show();
                }
            }
        }
    }

    private class LoadCommentsTask extends LegacyTask<String, Void, List<Comment>> {
        @Override
        protected List<Comment> doInBackground(String... params) {
            try {
                if (isCancelled()) return null;
                return api.getComments(params[0]);
            } catch (Exception e) {
                return null;
            }
        }

        @Override
        protected void onPostExecute(List<Comment> result) {
            if (isCancelled()) return;
            TextView noCommentsView = (TextView) findViewById(R.id.no_comments);

            if (result != null) {
                comments.clear();
                comments.addAll(result);
                commentsAdapter.notifyDataSetChanged();
                commentsLoaded = true;

                if (noCommentsView != null) {
                    if (comments.isEmpty()) {
                        noCommentsView.setVisibility(View.VISIBLE);
                    } else {
                        noCommentsView.setVisibility(View.GONE);
                    }
                }
            } else {
                if (noCommentsView != null) noCommentsView.setVisibility(View.GONE);
            }
            commentsLoading.setVisibility(View.GONE);

            triggerLayoutFix(commentsList);
        }
    }

    private class LoadPersonalizedRelatedTask extends LegacyTask<String, Void, List<VideoInfo>> {
        @Override
        protected List<VideoInfo> doInBackground(String... params) {
            try {
                if (isCancelled()) return null;
                Account account = AuthManager.getInstance().getAccount();
                Auth auth = AuthManager.getInstance().getAuth();
                if (account == null || auth == null) return null;
                return auth.getPersonalizedRelated(account, params[0]);
            } catch (Exception e) {
                e.printStackTrace();
                return null;
            }
        }

        @Override
        protected void onPostExecute(List<VideoInfo> result) {
            if (isCancelled()) return;
            if (result != null && !result.isEmpty()) {
                TextView noRelatedView = (TextView) findViewById(R.id.no_related);
                relatedVideos.clear();
                relatedVideos.addAll(result);
                relatedAdapter.notifyDataSetChanged();
                relatedLoaded = true;
                if (noRelatedView != null) noRelatedView.setVisibility(View.GONE);
                relatedLoading.setVisibility(View.GONE);
                triggerLayoutFix(relatedList);
                return;
            }
            TextView noRelatedView = (TextView) findViewById(R.id.no_related);
            if (video != null && video.related != null && !video.related.isEmpty()) {
                relatedVideos.clear();
                relatedVideos.addAll(video.related);
                relatedAdapter.notifyDataSetChanged();
                relatedLoading.setVisibility(View.GONE);
                relatedLoaded = true;
                if (noRelatedView != null) noRelatedView.setVisibility(View.GONE);
                triggerLayoutFix(relatedList);
            } else {
                if (loadRelatedTask != null && loadRelatedTask.getStatus() != LegacyTask.Status.FINISHED) return;
                loadRelatedTask = new LoadRelatedTask();
                loadRelatedTask.execute(videoId);
            }
        }
    }

    private class LoadRelatedTask extends LegacyTask<String, Void, List<VideoInfo>> {
        @Override
        protected List<VideoInfo> doInBackground(String... params) {
            try {
                if (isCancelled()) return null;
                return api.getRelated(params[0]);
            } catch (Exception e) {
                return null;
            }
        }

        @Override
        protected void onPostExecute(List<VideoInfo> result) {
            if (isCancelled()) return;
            TextView noRelatedView = (TextView) findViewById(R.id.no_related);
            if (result != null) {
                relatedVideos.clear();
                relatedVideos.addAll(result);
                relatedAdapter.notifyDataSetChanged();
                relatedLoaded = true;
                if (noRelatedView != null) {
                    if (relatedVideos.isEmpty()) {
                        noRelatedView.setVisibility(View.VISIBLE);
                    } else {
                        noRelatedView.setVisibility(View.GONE);
                    }
                }
            } else {
                if (noRelatedView != null) noRelatedView.setVisibility(View.GONE);
            }
            relatedLoading.setVisibility(View.GONE);
            triggerLayoutFix(relatedList);
        }
    }

    private class LoadRatingTask extends LegacyTask<String, Void, Integer> {
        @Override
        protected Integer doInBackground(String... params) {
            try {
                if (isCancelled()) return null;
                Account account = AuthManager.getInstance().getAccount();
                Auth auth = AuthManager.getInstance().getAuth();
                if (account == null || auth == null) return null;
                return auth.getRating(account, params[0]);
            } catch (Exception e) {
                e.printStackTrace();
                return null;
            }
        }

        @Override
        protected void onPostExecute(Integer result) {
            if (isCancelled()) return;
            if (result != null) {
                int rating = result;
                if (rating != 1 && rating != -1) rating = 0;
                currentRating = rating;
                updateLikeDislikeUI();
            }
        }
    }

    private class RateVideoTask extends LegacyTask<String, Void, Boolean> {
        private final int targetRating;

        RateVideoTask(int targetRating) {
            this.targetRating = targetRating;
        }

        @Override
        protected void onPreExecute() {
            ratingTaskRunning = true;
            setRatingButtonsEnabled(false);
        }

        @Override
        protected Boolean doInBackground(String... params) {
            try {
                if (isCancelled()) return null;
                Account account = AuthManager.getInstance().getAccount();
                Auth auth = AuthManager.getInstance().getAuth();
                if (account == null || auth == null) return null;
                auth.rateVideo(account, params[0], targetRating);
                return Boolean.TRUE;
            } catch (Exception e) {
                e.printStackTrace();
                return Boolean.FALSE;
            }
        }

        @Override
        protected void onPostExecute(Boolean success) {
            if (isCancelled()) return;
            ratingTaskRunning = false;
            if (success != null && success) {
                boolean wasLiked = currentRating == 1;
                currentRating = targetRating;
                if (displayedLikes > 0 && wasLiked != (targetRating == 1)) {
                    displayedLikes += targetRating == 1 ? 1 : -1;
                }
                updateLikeDislikeUI();
                updateLikeCountUI();
                if (OrcaDatabaseManager.isInitialized() && videoId != null && videoId.length() > 0) {
                    String ch = video != null && video.channel != null ? video.channel : "";
                    String chId = video != null && video.channelId != null ? video.channelId : "";
                    String title = video != null && video.title != null ? video.title : "";
                    BehaviorAnalyzer analyzer = BehaviorAnalyzer.getDefault();
                    if (targetRating == 1) {
                        OrcaDatabaseManager.getInstance().recordInteractionAsync(
                                videoId, OrcaDatabaseManager.INTERACTION_LIKE, ch, "");
                        OrcaDatabaseManager.getInstance().removeInteractionAsync(
                                videoId, OrcaDatabaseManager.INTERACTION_DISLIKE);
                        if (analyzer != null) {
                            analyzer.recordVideoInteractionAsync(
                                    BehaviorAnalyzer.EVENT_VIDEO_LIKED, videoId, chId, ch, title, "", "player");
                        }
                    } else if (targetRating == -1) {
                        OrcaDatabaseManager.getInstance().recordInteractionAsync(
                                videoId, OrcaDatabaseManager.INTERACTION_DISLIKE, ch, "");
                        OrcaDatabaseManager.getInstance().removeInteractionAsync(
                                videoId, OrcaDatabaseManager.INTERACTION_LIKE);
                        if (analyzer != null) {
                            analyzer.recordVideoInteractionAsync(
                                    BehaviorAnalyzer.EVENT_VIDEO_DISLIKED, videoId, chId, ch, title, "", "player");
                        }
                    } else {
                        OrcaDatabaseManager.getInstance().removeInteractionAsync(
                                videoId, OrcaDatabaseManager.INTERACTION_LIKE);
                        OrcaDatabaseManager.getInstance().removeInteractionAsync(
                                videoId, OrcaDatabaseManager.INTERACTION_DISLIKE);
                    }
                }
            } else if (success != null) {
                Toast.makeText(context, R.string.rating_failed, Toast.LENGTH_SHORT).show();
            }
            setRatingButtonsEnabled(true);
        }

        @Override
        protected void onCancelled() {
            ratingTaskRunning = false;
            setRatingButtonsEnabled(true);
        }
    }

    private class LoadSubscriptionTask extends LegacyTask<String, Void, Boolean> {
        @Override
        protected void onPreExecute() {
            if (subscribeButton != null) subscribeButton.setEnabled(false);
        }

        @Override
        protected Boolean doInBackground(String... params) {
            try {
                if (isCancelled()) return null;
                Account account = AuthManager.getInstance().getAccount();
                Auth auth = AuthManager.getInstance().getAuth();
                if (account == null || auth == null) return null;
                return auth.isSubscribed(account, params[0]) ? Boolean.TRUE : Boolean.FALSE;
            } catch (Exception e) {
                e.printStackTrace();
                return null;
            }
        }

        @Override
        protected void onPostExecute(Boolean result) {
            if (isCancelled()) return;
            if (result != null) {
                isSubscribedState = result;
                updateSubscribeUI();
            }
            if (subscribeButton != null && !subscriptionTaskRunning) subscribeButton.setEnabled(true);
        }

        @Override
        protected void onCancelled() {
            if (subscribeButton != null && !subscriptionTaskRunning) subscribeButton.setEnabled(true);
        }
    }

    private class SubscribeTask extends LegacyTask<String, Void, Boolean> {
        private final boolean targetSubscribe;

        SubscribeTask(boolean targetSubscribe) {
            this.targetSubscribe = targetSubscribe;
        }

        @Override
        protected void onPreExecute() {
            subscriptionTaskRunning = true;
            if (subscribeButton != null) subscribeButton.setEnabled(false);
        }

        @Override
        protected Boolean doInBackground(String... params) {
            try {
                if (isCancelled()) return null;
                Account account = AuthManager.getInstance().getAccount();
                Auth auth = AuthManager.getInstance().getAuth();
                if (account == null || auth == null) return null;
                auth.manageSubscription(account, params[0], targetSubscribe);
                return Boolean.TRUE;
            } catch (Exception e) {
                e.printStackTrace();
                return Boolean.FALSE;
            }
        }

        @Override
        protected void onPostExecute(Boolean success) {
            if (isCancelled()) return;
            subscriptionTaskRunning = false;
            if (success != null && success) {
                isSubscribedState = targetSubscribe;
                updateSubscribeUI();
                if (OrcaDatabaseManager.isInitialized() && videoId != null && videoId.length() > 0) {
                    String ch = video != null && video.channel != null ? video.channel : "";
                    String chId = video != null && video.channelId != null ? video.channelId : "";
                    BehaviorAnalyzer analyzer = BehaviorAnalyzer.getDefault();
                    if (targetSubscribe) {
                        OrcaDatabaseManager.getInstance().recordInteractionAsync(
                                videoId, OrcaDatabaseManager.INTERACTION_SUBSCRIBE, ch, "");
                    } else {
                        OrcaDatabaseManager.getInstance().removeInteractionAsync(
                                videoId, OrcaDatabaseManager.INTERACTION_SUBSCRIBE);
                    }
                    if (analyzer != null && chId.length() > 0) {
                        analyzer.recordChannelSubscriptionChangeAsync(targetSubscribe, chId, ch, "player");
                    }
                }
            } else if (success != null) {
                Toast.makeText(context, R.string.subscription_failed, Toast.LENGTH_SHORT).show();
            }
            if (subscribeButton != null) subscribeButton.setEnabled(true);
        }

        @Override
        protected void onCancelled() {
            subscriptionTaskRunning = false;
            if (subscribeButton != null) subscribeButton.setEnabled(true);
        }
    }
}
