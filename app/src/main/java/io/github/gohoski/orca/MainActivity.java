package io.github.gohoski.orca;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AbsListView;
import android.widget.AdapterView;
import android.widget.AutoCompleteTextView;
import android.widget.GridView;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TabHost;
import android.widget.TabWidget;
import android.widget.TextView;
import android.widget.Toast;
import android.widget.PopupMenu;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;

import io.github.gohoski.orca.api.Auth;
import io.github.gohoski.orca.api.ChannelApi;
import io.github.gohoski.orca.api.Manager;
import io.github.gohoski.orca.api.Metadata;
import io.github.gohoski.orca.auth.AuthManager;
import io.github.gohoski.orca.config.Config;
import io.github.gohoski.orca.config.ConfigManager;
import io.github.gohoski.orca.data.Account;
import io.github.gohoski.orca.data.ChannelInfo;
import io.github.gohoski.orca.data.LocalSubscription;
import io.github.gohoski.orca.data.RegionalPreferences;
import io.github.gohoski.orca.data.VideoInfo;
import io.github.gohoski.orca.db.OrcaDatabaseManager;
import io.github.gohoski.orca.discovery.DiscoveryRepository;
import io.github.gohoski.orca.discovery.FeedPaginator;
import io.github.gohoski.orca.intelligence.ContentSyncManager;
import io.github.gohoski.orca.intelligence.FeedComposer;
import io.github.gohoski.orca.intelligence.IntelligenceEngine;
import io.github.gohoski.orca.region.RegionDetector;
import io.github.gohoski.orca.ui.AutoCompleteAdapter;
import io.github.gohoski.orca.ui.VideoAdapter;
import io.github.gohoski.orca.util.ChannelIconResolver;
import io.github.gohoski.orca.util.CountryUtils;
import io.github.gohoski.orca.util.ImageLoader;
import io.github.gohoski.orca.util.InstancesUpdater;
import io.github.gohoski.orca.util.LegacyTask;
import io.github.gohoski.orca.util.LocaleHelper;
import io.github.gohoski.orca.util.SearchKeyboard;

public class MainActivity extends Activity implements InstancesUpdater.OnInstancesUpdatedListener {
    private static final String STATE_SEARCH_QUERY = "search_query";
    private static final String STATE_IS_SEARCH_MODE = "is_search_mode";
    private static final String STATE_IS_RECOMMENDATIONS = "is_recommendations";
    private static final int REQUEST_LOGIN = 1001;
    private static final long CACHE_CLEAR_INTERVAL = 24L * 60L * 60L * 1000L;
    private static final long CACHE_MAX_AGE = 24L * 60L * 60L * 1000L;
    private static final int MAX_HISTORY_STRIP_ITEMS = 25;

    private VideoAdapter adapter;
    private List<VideoInfo> videos;
    private AutoCompleteTextView searchQuery;
    private AbsListView listView;
    private Context context;
    private PopupMenu tvMenu;
    private Metadata metadata;
    private AutoCompleteAdapter autoCompleteAdapter;
    private Config config = ConfigManager.getInstance().getConfig();
    private boolean isSearchMode = false;
    private boolean isRecommendations = false;
    private boolean isDestroyedFlag = false;
    private String appliedLanguage;

    private TextView meStatus;
    private View meChannelRow;
    private ImageView meChannelIcon;
    private TextView meChannelTitle;
    private View meChannelLoading;
    private View meLoginBtn;
    private View meLogoutBtn;
    private TextView meHistoryTitle;
    private View meHistoryLoading;
    private TextView meHistoryEmpty;
    private View meHistoryScroll;
    private LinearLayout meHistoryStrip;

    // ORCA dark luxury UI views
    private View heroCard;
    private ImageView heroThumbnail;
    private TextView heroTitle;
    private TextView heroMeta;
    private View heroPlayBtn;
    private View heroInfoBtn;
    private TextView homeSectionTitle;
    private View homeRegionChip;
    private TextView homeRegionText;
    private LinearLayout categoryChipsContainer;
    private int selectedCategoryIndex = 0;
    private int activeNavViewId = R.id.nav_home;
    private boolean homeUsedRegional = false;
    private String homeCountryCode;
    private String homeCountryName;
    private String lastLoadedCountryCode;
    private boolean popularTaskRunning = false;
    private final FeedPaginator homePaginator = new FeedPaginator();
    private TextView homeFooterView;
    private List<LocalSubscription> localSubscriptions = new ArrayList<LocalSubscription>();
    private List<VideoInfo> localSubFeedVideos = new ArrayList<VideoInfo>();
    private boolean localSubFeedLoaded = false;
    private boolean localSubFeedLoading = false;

    private ChannelInfo authChannel;
    private boolean authChannelLoaded = false;
    private boolean authChannelLoading = false;
    private List<VideoInfo> historyVideos;
    private boolean historyLoaded = false;
    private boolean historyLoading = false;

    private VideoAdapter subscriptionsAdapter;
    private List<VideoInfo> subscriptionVideos;
    private ListView subscriptionsListView;
    private boolean subscriptionsLoaded = false;
    private boolean subscriptionsLoading = false;

    private View channelsHeader;
    private LinearLayout channelsStrip;
    private List<ChannelInfo> subscribedChannels;
    private boolean channelsLoaded = false;
    private String viewingChannelId = null;
    private List<VideoInfo> channelFeedVideos;
    private boolean channelVideosLoading = false;

    private List<ChannelTile> channelTiles = new ArrayList<ChannelTile>();
    private List<HistoryTile> historyTiles = new ArrayList<HistoryTile>();
    private static final int STRIP_CHECK_INTERVAL = 100;
    private Handler channelsStripHandler = new Handler();
    private Runnable channelsStripCheckRunnable = new Runnable() {
        @Override
        public void run() {
            if (isDestroyedFlag) return;
            checkVisibleStripChannels();
            checkVisibleHistoryItems();
            channelsStripHandler.postDelayed(this, STRIP_CHECK_INTERVAL);
        }
    };

    private static class RetainedState {
        List<VideoInfo> videos;
        boolean isSearchMode;
        boolean homeFeedIsRecommendations;
        String query;
        List<VideoInfo> subscriptionVideos;
        boolean subscriptionsLoaded;
        List<ChannelInfo> subscribedChannels;
        boolean channelsLoaded;
        String viewingChannelId;
        List<VideoInfo> channelFeedVideos;
        ChannelInfo authChannel;
        boolean authChannelLoaded;
        List<VideoInfo> historyVideos;
        boolean historyLoaded;
    }

    @Override
    public Object onRetainNonConfigurationInstance() {
        RetainedState state = new RetainedState();
        state.videos = this.videos;
        state.isSearchMode = this.isSearchMode;
        state.homeFeedIsRecommendations = this.isRecommendations;
        if (searchQuery != null) {
            state.query = searchQuery.getText().toString();
        }
        state.subscriptionVideos = this.subscriptionVideos;
        state.subscriptionsLoaded = this.subscriptionsLoaded;
        state.subscribedChannels = this.subscribedChannels;
        state.channelsLoaded = this.channelsLoaded;
        state.viewingChannelId = this.viewingChannelId;
        state.channelFeedVideos = this.channelFeedVideos;
        state.authChannel = this.authChannel;
        state.authChannelLoaded = this.authChannelLoaded;
        state.historyVideos = this.historyVideos;
        state.historyLoaded = this.historyLoaded;
        return state;
    }

    private void setAdapterForView(AbsListView view, VideoAdapter adapter) {
        if (view instanceof ListView) {
            ((ListView) view).setAdapter(adapter);
        } else if (view instanceof GridView) {
            ((GridView) view).setAdapter(adapter);
        }
    }

    private void ensureHomeAdapter() {
        if (adapter == null && listView != null) {
            int layout;
            if (isSearchMode || isRecommendations) {
                layout = R.layout.item_video;
            } else {
                layout = R.layout.item_video_noicon;
            }
            adapter = new VideoAdapter(this, layout, new ArrayList<VideoInfo>());
            setAdapterForView(listView, adapter);
        }
    }

    @Override
    protected void attachBaseContext(Context newBase) {
        super.attachBaseContext(LocaleHelper.wrapContext(newBase));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        appliedLanguage = LocaleHelper.getSelectedLanguage(this);
        LocaleHelper.applyWindowLayoutDirection(this);
        setContentView(R.layout.activity_main);

        listView = (AbsListView) findViewById(R.id.videos);
        final ProgressBar loading = (ProgressBar) findViewById(R.id.loading);
        final LinearLayout noPopular = (LinearLayout) findViewById(R.id.no_popular);
        context = this;

        final ImageButton searchBtn;

        searchQuery = (AutoCompleteTextView) findViewById(R.id.search_query);
        searchBtn = (ImageButton) findViewById(R.id.search_btn);

        // ListView = phones, GridView = tablet
        if (listView instanceof ListView) {
            ListView lv = (ListView) listView;
            View headerView = getLayoutInflater().inflate(R.layout.header_search, lv, false);
            lv.addHeaderView(headerView, null, false);
            homeFooterView = new TextView(this);
            int pad = (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 14f, getResources().getDisplayMetrics());
            homeFooterView.setPadding(pad, pad, pad, pad * 6);
            homeFooterView.setGravity(Gravity.CENTER);
            homeFooterView.setTextColor(getResources().getColor(R.color.orca_text_muted));
            homeFooterView.setTextSize(12);
            homeFooterView.setVisibility(View.GONE);
            lv.addFooterView(homeFooterView, null, false);
            lv.setItemsCanFocus(true);
            bindHomeHeaderViews(headerView);
        } else {
            bindHomeHeaderViews(findViewById(R.id.home));
        }
        if (listView != null) {
            listView.setOnScrollListener(new AbsListView.OnScrollListener() {
                @Override
                public void onScrollStateChanged(AbsListView view, int scrollState) {}

                @Override
                public void onScroll(AbsListView view, int firstVisibleItem, int visibleItemCount, int totalItemCount) {
                    if (!isSearchMode && !isRecommendations
                            && homePaginator.shouldLoadMore(firstVisibleItem, visibleItemCount, totalItemCount, 4)) {
                        homePaginator.setLoading(true);
                        updateHomeFooter(R.string.feed_loading_more, true);
                        new LoadMoreHomeTask(homePaginator.getCurrentPage() + 1).execute();
                    }
                }
            });
        }
        View homeRetryBtn = findViewById(R.id.btn_home_retry);
        if (homeRetryBtn != null) {
            homeRetryBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    View noPopularView = findViewById(R.id.no_popular);
                    if (noPopularView != null) noPopularView.setVisibility(View.GONE);
                    View loadingView = findViewById(R.id.loading);
                    if (loadingView != null) loadingView.setVisibility(View.VISIBLE);
                    homePaginator.reset();
                    new PopularTask().execute();
                }
            });
        }
        View localSubsRefresh = findViewById(R.id.btn_local_subs_refresh);
        if (localSubsRefresh != null) {
            localSubsRefresh.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    localSubFeedLoaded = false;
                    loadLocalSubscriptionsFeed(true);
                }
            });
        }
        ensureHomeAdapter();
        updateHomeRegionBadge(RegionDetector.getActivePreferences());
        RegionDetector.detectOnStartupIfNeeded(this, new RegionDetector.DetectionCallback() {
            @Override
            public void onResult(final RegionalPreferences preferences, final boolean detectedFromNetwork) {
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (isDestroyedFlag || preferences == null) return;
                        updateHomeRegionBadge(preferences);
                        if (detectedFromNetwork
                                && !isSearchMode
                                && !isRecommendations
                                && !popularTaskRunning
                                && preferences.regionalEnabled
                                && lastLoadedCountryCode != null
                                && !lastLoadedCountryCode.equalsIgnoreCase(preferences.userCountry)) {
                            new PopularTask().execute();
                        }
                    }
                });
            }
        });

        try {
            metadata = Manager.getInstance().getMetadata();
        } catch(IllegalStateException ignored) {}

        RetainedState retained = (RetainedState) getLastNonConfigurationInstance();
        if (retained != null) {
            videos = retained.videos;
            isSearchMode = retained.isSearchMode;
            isRecommendations = retained.homeFeedIsRecommendations;
            subscriptionVideos = retained.subscriptionVideos;
            subscriptionsLoaded = retained.subscriptionsLoaded;
            subscribedChannels = retained.subscribedChannels;
            channelsLoaded = retained.channelsLoaded;
            viewingChannelId = retained.viewingChannelId;
            channelFeedVideos = retained.channelFeedVideos;
            authChannel = retained.authChannel;
            authChannelLoaded = retained.authChannelLoaded;
            historyVideos = retained.historyVideos;
            historyLoaded = retained.historyLoaded;
        } else if (savedInstanceState != null) {
            isSearchMode = savedInstanceState.getBoolean(STATE_IS_SEARCH_MODE, false);
            isRecommendations = savedInstanceState.getBoolean(STATE_IS_RECOMMENDATIONS, false);
        }

        listView.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                Object item = parent.getItemAtPosition(position);
                if (item instanceof VideoInfo) {
                    Intent intent = new Intent(MainActivity.this, VideoActivity.class);
                    intent.putExtra("ID", ((VideoInfo) item).id);
                    startActivity(intent);
                }
            }
        });

        autoCompleteAdapter = new AutoCompleteAdapter(this);
        autoCompleteAdapter.setOnSuggestionsLoadedListener(new AutoCompleteAdapter.OnSuggestionsLoadedListener() {
            @Override
            public void onSuggestionsLoaded() {
                if (!isDestroyedFlag && searchQuery != null && searchQuery.hasFocus()) {
                    try {
                        searchQuery.showDropDown();
                    } catch (Exception ignored) {}
                }
            }
        });
        searchQuery.setAdapter(autoCompleteAdapter);
        searchQuery.setThreshold(2);

        if (retained != null && retained.query != null) {
            searchQuery.setText(retained.query);
        } else if (savedInstanceState != null) {
            String query = savedInstanceState.getString(STATE_SEARCH_QUERY);
            if (query != null) searchQuery.setText(query);
        }
        searchQuery.dismissDropDown();

        searchQuery.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void afterTextChanged(Editable s) {}
            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                if (searchQuery.hasFocus()) {
                    autoCompleteAdapter.setSearchActive(false);
                    autoCompleteAdapter.requestSuggestions(s.toString());
                }
            }
        });
        searchQuery.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                String suggestion = (String) parent.getItemAtPosition(position);
                autoCompleteAdapter.setSearchActive(true);
                searchQuery.setText(suggestion);
                searchQuery.setSelection(suggestion != null ? suggestion.length() : 0);
                hideKeyboard();
                searchBtn.performClick();
            }
        });
        SearchKeyboard.bindSearchAction(searchQuery, searchBtn);

        searchBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                final String query = searchQuery.getText().toString().trim();
                if (query.length() == 0) {
                    searchQuery.requestFocus();
                    android.view.inputmethod.InputMethodManager imm =
                            (android.view.inputmethod.InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
                    if (imm != null) {
                        imm.showSoftInput(searchQuery, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT);
                    }
                    return;
                }
                String videoId = extractYouTubeId(query);
                if (videoId != null) {
                    hideKeyboard();
                    Intent intent = new Intent(MainActivity.this, VideoActivity.class);
                    intent.putExtra("ID", videoId);
                    startActivity(intent);
                    return;
                }
                TabHost th = (TabHost) findViewById(R.id.tabHost);
                if (th != null) th.setCurrentTab(0);
                selectedCategoryIndex = 0;
                updateCategoryChipStyles();
                updateBottomNavHighlight(R.id.nav_home);
                searchQuery.dismissDropDown();
                searchQuery.clearFocus();
                autoCompleteAdapter.setSearchActive(true);
                isSearchMode = true;
                noPopular.setVisibility(View.GONE);
                loading.setVisibility(View.VISIBLE);
                View emptyView = findViewById(R.id.empty_videos);
                if (emptyView != null) emptyView.setVisibility(View.GONE);
                if (listView != null) listView.setSelection(0);
                hideKeyboard();
                if (OrcaDatabaseManager.isInitialized()) {
                    OrcaDatabaseManager.getInstance().recordSearchQueryAsync(query);
                }
                new SearchTask().execute(query);
            }
        });

        if (videos == null) {
            boolean isUpdatingInstances = false;
            if (config.isUpdateInstancesFromUrl()) {
                Calendar now = Calendar.getInstance();
                Calendar lastUpdate = Calendar.getInstance();
                now.setTimeInMillis(System.currentTimeMillis());
                lastUpdate.setTimeInMillis(config.getLastUpdate());
                now.set(Calendar.HOUR_OF_DAY, 0);
                now.set(Calendar.MINUTE, 0);
                now.set(Calendar.SECOND, 0);
                now.set(Calendar.MILLISECOND, 0);
                lastUpdate.set(Calendar.HOUR_OF_DAY, 0);
                lastUpdate.set(Calendar.MINUTE, 0);
                lastUpdate.set(Calendar.SECOND, 0);
                lastUpdate.set(Calendar.MILLISECOND, 0);
                if (Math.round((double) ((now.getTimeInMillis() - lastUpdate.getTimeInMillis()) / (24L * 60 * 60 * 1000))) >= config.getUpdateFrequency()) {
                    isUpdatingInstances = true;
                    new InstancesUpdater(this, this).updateInstances();
                }
            }

            if (!isUpdatingInstances) {
                if (isSearchMode && searchQuery.getText().toString().trim().length() > 0) {
                    loading.setVisibility(View.VISIBLE);
                    new SearchTask().execute(searchQuery.getText().toString().trim());
                } else {
                    isSearchMode = false;
                    new PopularTask().execute();
                }
            }
        } else {
            loading.setVisibility(View.GONE);
            noPopular.setVisibility(View.GONE);

            int layout;
            if (isSearchMode || isRecommendations) {
                layout = R.layout.item_video;
            } else {
                layout = R.layout.item_video_noicon;
            }

            adapter = new VideoAdapter(this, layout, videos);
            setAdapterForView(listView, adapter);
        }

        TabHost tabHost = findViewById(R.id.tabHost);
        if (tabHost != null) {
            tabHost.setup();

            TabHost.TabSpec tabSpec = tabHost.newTabSpec("home");
            tabSpec.setContent(R.id.home);
            safeSetIndicator(tabSpec, getString(R.string.tab_home), R.drawable.ic_home);
            tabHost.addTab(tabSpec);

            tabSpec = tabHost.newTabSpec("subscriptions");
            tabSpec.setContent(R.id.subscriptions);
            safeSetIndicator(tabSpec, getString(R.string.tab_subscriptions), R.drawable.ic_subscriptions);
            tabHost.addTab(tabSpec);

            tabSpec = tabHost.newTabSpec("you");
            tabSpec.setContent(R.id.me);
            safeSetIndicator(tabSpec, getString(R.string.tab_you), R.drawable.ic_user);
            tabHost.addTab(tabSpec);

            tabHost.setCurrentTab(0);

            TabWidget tabWidget = tabHost.getTabWidget();
            removeTabStrip(tabWidget);
            int compactHeight = (int) TypedValue.applyDimension(
                    TypedValue.COMPLEX_UNIT_DIP, 42f, getResources().getDisplayMetrics());
            String[] titles = new String[] {
                    getString(R.string.tab_home),
                    getString(R.string.tab_subscriptions),
                    getString(R.string.tab_you)
            };
            int[] iconResIds = new int[] { R.drawable.ic_home, R.drawable.ic_subscriptions, R.drawable.ic_user };
            for (int i = 0; i < tabWidget.getChildCount(); i++) {
                View tabView = tabWidget.getChildAt(i);
                tabView.setBackgroundResource(R.drawable.tab_selector);
                tabView.setPadding(0, 0, 0, 0);
                if (tabView.getLayoutParams() != null) {
                    tabView.getLayoutParams().height = compactHeight;
                }
                if (tabView instanceof ViewGroup && tabView.findViewById(R.id.tab_icon) == null) {
                    ViewGroup vg = (ViewGroup) tabView;
                    vg.removeAllViews();
                    View customIndicator = createTabIndicator(titles[i], iconResIds[i]);
                    vg.addView(customIndicator, new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.FILL_PARENT,
                            ViewGroup.LayoutParams.FILL_PARENT));
                }
            }
            tabHost.setOnTabChangedListener(new TabHost.OnTabChangeListener() {
                @Override
                public void onTabChanged(String tabId) {
                    if ("subscriptions".equals(tabId)) {
                        loadSubscriptions();
                    } else if ("you".equals(tabId)) {
                        loadYouTabData();
                    }
                }
            });
        }

        setupSubscriptionsList();

        meStatus = findViewById(R.id.me_status);
        meChannelRow = findViewById(R.id.me_channel_row);
        meChannelIcon = findViewById(R.id.me_channel_icon);
        meChannelTitle = findViewById(R.id.me_channel_title);
        meChannelLoading = findViewById(R.id.me_channel_loading);
        meLoginBtn = findViewById(R.id.btn_me_login);
        meLogoutBtn = findViewById(R.id.btn_me_logout);
        meHistoryTitle = findViewById(R.id.me_history_title);
        meHistoryLoading = findViewById(R.id.me_history_loading);
        meHistoryEmpty = findViewById(R.id.me_history_empty);
        meHistoryScroll = findViewById(R.id.me_history_scroll);
        meHistoryStrip = findViewById(R.id.me_history_strip);

        if (meLoginBtn != null) {
            meLoginBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    startActivityForResult(new Intent(MainActivity.this, LoginActivity.class), REQUEST_LOGIN);
                }
            });
        }
        if (meLogoutBtn != null) {
            meLogoutBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    try {
                        AuthManager.getInstance().clearAccount();
                        Toast.makeText(MainActivity.this, R.string.logged_out, Toast.LENGTH_SHORT).show();
                        authChannel = null;
                        authChannelLoaded = false;
                        authChannelLoading = false;
                        historyVideos = null;
                        historyLoaded = false;
                        historyLoading = false;
                        updateYouTab();
                        subscriptionVideos = null;
                        subscriptionsLoaded = false;
                        updateSubscriptionsUI();
                        videos = null;
                        isSearchMode = false;
                        View loadingView = findViewById(R.id.loading);
                        if (loadingView != null) loadingView.setVisibility(View.VISIBLE);
                        new PopularTask().execute();
                    } catch (IllegalStateException e) {
                        Toast.makeText(MainActivity.this, R.string.logout_failed, Toast.LENGTH_SHORT).show();
                    }
                }
            });
        }
        updateYouTab();
        if (historyLoaded && historyVideos != null) {
            populateHistoryStrip();
        }
        setupOrcaChrome(tabHost);
        setupCategoryChips();
        updateFeaturedHero();
    }

    @Override
    protected void onStop() {
        super.onStop();
        channelsStripHandler.removeCallbacks(channelsStripCheckRunnable);
        // detach bitmaps while MainActivity is in the background
        if (listView != null && adapter != null) {
            for (int i = 0; i < listView.getChildCount(); i++) {
                adapter.resetImageView(listView.getChildAt(i));
            }
        }
        if (subscriptionsListView != null && subscriptionsAdapter != null) {
            for (int i = 0; i < subscriptionsListView.getChildCount(); i++) {
                subscriptionsAdapter.resetImageView(subscriptionsListView.getChildAt(i));
            }
        }
        for (int i = 0; i < channelTiles.size(); i++) {
            ChannelTile tile = channelTiles.get(i);
            if (tile != null) {
                tile.iconRequested = false;
                ImageLoader.releaseView(tile.thumb);
            }
        }
        for (int i = 0; i < historyTiles.size(); i++) {
            HistoryTile tile = historyTiles.get(i);
            if (tile != null) {
                tile.thumbRequested = false;
                ImageLoader.releaseView(tile.thumb);
            }
        }
        ImageLoader.releaseView(meChannelIcon);
        if (ImageLoader.isLowRam()) {
            ImageLoader.clearCache();
        }
    }

    private View createTabIndicator(String title, int iconResId) {
        View view = LayoutInflater.from(this).inflate(R.layout.tab_indicator, null);
        ImageView icon = view.findViewById(R.id.tab_icon);
        TextView text = view.findViewById(R.id.tab_title);

        if (iconResId != 0) {
            icon.setImageResource(iconResId);
            icon.setVisibility(View.VISIBLE);
        } else {
            icon.setVisibility(View.GONE);
        }

        text.setText(title);
        return view;
    }

    private void safeSetIndicator(TabHost.TabSpec tabSpec, String title, int iconResId) {
        try {
            // Reflection for Android 1.6+ (API 4+) custom view indicator
            View indicatorView = createTabIndicator(title, iconResId);
            java.lang.reflect.Method setIndicatorMethod = TabHost.TabSpec.class.getMethod("setIndicator", View.class);
            setIndicatorMethod.invoke(tabSpec, indicatorView);
        } catch (Exception e) {
            // Fallback for Android 1.5 (API 3)
            try {
                if (iconResId != 0) {
                    android.graphics.drawable.Drawable icon = getResources().getDrawable(iconResId);
                    tabSpec.setIndicator(title, icon);
                } else {
                    tabSpec.setIndicator(title);
                }
            } catch (Exception ex) {
                tabSpec.setIndicator(title);
            }
        }
    }

    private String extractYouTubeId(String query) {
        String url = query.trim();
        int startIndex;
        if (url.startsWith("http://") || url.startsWith("https://")) {
            startIndex = url.indexOf("://") + 3;
        } else {
            startIndex = 0;
            url = "http://" + url;
        }
        String host = url.substring(startIndex);
        int slashIndex = host.indexOf("/");
        String domain = slashIndex >= 0 ? host.substring(0, slashIndex) : host;
        String path = slashIndex >= 0 ? host.substring(slashIndex) : "";
        if (domain.endsWith("youtube.com") && path.startsWith("/watch")) {
            int vIndex = path.indexOf("v=");
            if (vIndex >= 0) {
                int ampIndex = path.indexOf("&", vIndex);
                return ampIndex >= 0 ? path.substring(vIndex + 2, ampIndex) : path.substring(vIndex + 2);
            }
        }
        if (domain.endsWith("youtu.be") && path.length() > 1) {
            int slash = path.indexOf("/", 1);
            return slash >= 0 ? path.substring(1, slash) : path.substring(1);
        }
        return null;
    }

    @Override
    public void onInstancesUpdated() {
        if (isDestroyedFlag) return;
        try {
            metadata = Manager.getInstance().getMetadata();
        } catch (IllegalStateException ignored) {}
        if (autoCompleteAdapter != null) {
            autoCompleteAdapter.refreshInstances();
        }
        if (videos == null) {
            if (isSearchMode && searchQuery.getText().toString().trim().length() > 0) {
                findViewById(R.id.no_popular).setVisibility(View.GONE);
                findViewById(R.id.loading).setVisibility(View.VISIBLE);
                new SearchTask().execute(searchQuery.getText().toString().trim());
            } else {
                isSearchMode = false;
                new PopularTask().execute();
            }
        }
    }

    @Override
    public void onInstancesUpdateFailed(Exception error) {
        onInstancesUpdated();
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_BACK && event.getRepeatCount() == 0) {
            if (isSearchMode) {
                isSearchMode = false;
                searchQuery.setText("");
                findViewById(R.id.no_popular).setVisibility(View.GONE);
                findViewById(R.id.loading).setVisibility(View.VISIBLE);
                View emptyView = findViewById(R.id.empty_videos);
                if (emptyView != null) emptyView.setVisibility(View.GONE);
                Toast.makeText(this, R.string.confirm_exit, Toast.LENGTH_SHORT).show();
                new PopularTask().execute();
                return true;
            } else if (viewingChannelId != null) {
                // If viewing a single channel, Back brings you back to the full subscriptions feed
                showFullSubscriptionsFeed();
                return true;
            } else {
                finish();
                return true;
            }
        }
        return super.onKeyDown(keyCode, event);
    }

    private void hideKeyboard() {
        SearchKeyboard.hideSoftInput(searchQuery);
    }

    @Override
    protected void onResume() {
        super.onResume();
        String currentLang = LocaleHelper.getSelectedLanguage(this);
        if (appliedLanguage != null && !appliedLanguage.equals(currentLang)) {
            recreate();
            return;
        }
        if (adapter != null) {
            adapter.notifyDataSetChanged();
        }
        if (subscriptionsAdapter != null) {
            subscriptionsAdapter.notifyDataSetChanged();
        }
        updateYouTab();
        if (historyLoaded && historyVideos != null) {
            if (meHistoryStrip != null && meHistoryStrip.getChildCount() == 0) {
                populateHistoryStrip();
            } else {
                updateHistoryUI();
                checkVisibleHistoryItems();
            }
        }
        updateSubscriptionsUI();
        RegionalPreferences currentPrefs = RegionDetector.getActivePreferences();
        updateHomeRegionBadge(currentPrefs);
        if (!isSearchMode && !isRecommendations && !popularTaskRunning
                && lastLoadedCountryCode != null
                && !lastLoadedCountryCode.equalsIgnoreCase(currentPrefs.userCountry)) {
            View loadingView = findViewById(R.id.loading);
            if (loadingView != null && (videos == null || videos.isEmpty())) {
                loadingView.setVisibility(View.VISIBLE);
            }
            new PopularTask().execute();
        }
        TabHost th = (TabHost) findViewById(R.id.tabHost);
        if (th != null) {
            int currentTab = th.getCurrentTab();
            if (currentTab == 1) updateBottomNavHighlight(R.id.nav_subscriptions);
            else if (currentTab == 2) updateBottomNavHighlight(R.id.nav_library);
            else updateBottomNavHighlight(R.id.nav_home);
        }
        channelsStripHandler.removeCallbacks(channelsStripCheckRunnable);
        channelsStripHandler.post(channelsStripCheckRunnable);
        autoClearVideoCacheIfDue();
    }

    /**
     * Removes cached videos older than a day at most once per day.
     * Runs only from the main screen, so an active VideoActivity is never affected.
     */
    private void autoClearVideoCacheIfDue() {
        config = ConfigManager.getInstance().getConfig();
        if (!config.isAutoClearCache()) return;

        long now = System.currentTimeMillis();
        long last = config.getLastCacheClear();
        if (last > 0 && last <= now && now - last < CACHE_CLEAR_INTERVAL) return;

        config.setLastCacheClear(now);
        ConfigManager.getInstance().saveConfig(config);

        final Context appContext = getApplicationContext();
        new LegacyTask<Void, Void, Void>() {
            @Override
            protected Void doInBackground(Void... params) {
                VideoStorage.clearOlderThan(appContext, CACHE_MAX_AGE);
                return null;
            }
        }.execute();
    }

    /**
     * Returns true if a user is currently authorized via AuthManager.
     */
    private boolean isLoggedIn() {
        try {
            return AuthManager.getInstance().isLoggedIn();
        } catch (IllegalStateException e) {
            return false;
        }
    }

    private void setupSubscriptionsList() {
        channelsHeader = findViewById(R.id.channels_header);
        channelsStrip =  findViewById(R.id.channels_strip);

        try {
            subscriptionsListView = findViewById(R.id.subscriptions_list);
        } catch (ClassCastException e) {
            subscriptionsListView = null;
        }

        if (subscriptionsListView != null) {
            if (subscribedChannels != null && channelsLoaded) {
                populateChannelStrip();
            }
            if (subscriptionVideos != null && subscriptionsLoaded) {
                bindFeedAdapter();
            }
            subscriptionsListView.setOnItemClickListener(new AdapterView.OnItemClickListener() {
                @Override
                public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                    Object item = parent.getItemAtPosition(position);
                    if (item instanceof VideoInfo) {
                        Intent intent = new Intent(MainActivity.this, VideoActivity.class);
                        intent.putExtra("ID", ((VideoInfo) item).id);
                        startActivity(intent);
                    }
                }
            });
        }
        updateSubscriptionsUI();
    }

    /**
     * Returns the list of videos currently displayed in the subscriptions feed:
     * either the latest videos of a selected channel or the full subscriptions feed.
     */
    private List<VideoInfo> getDisplayedFeedVideos() {
        if (viewingChannelId != null) {
            return channelFeedVideos;
        }
        return subscriptionVideos;
    }

    /**
     * Rebuilds the subscriptions feed adapter from the currently displayed video list.
     */
    private void bindFeedAdapter() {
        List<VideoInfo> displayed = getDisplayedFeedVideos();
        if (displayed == null) return;        subscriptionsAdapter = new VideoAdapter(this, R.layout.item_video, displayed);
        if (subscriptionsListView != null) {
            subscriptionsListView.setAdapter(subscriptionsAdapter);
        }
    }

    /**
     * Removes Shorts (videos shorter than the configured threshold) from a feed.
     * Function is made mostly for yt2009 recommendations/subscriptions, which typically do not filter out shorts content.
     * Only applies when enabled; videos whose length is unknown are never removed
     * so real content is not accidentally hidden.
     */
    private List<VideoInfo> filterShorts(List<VideoInfo> feed, boolean enabled) {
        if (!enabled || feed == null) return feed;
        int threshold = config.getShortLengthSeconds();
        if (threshold <= 0) return feed;
        List<VideoInfo> filtered = new ArrayList<VideoInfo>();
        for (int i = 0; i < feed.size(); i++) {
            VideoInfo video = feed.get(i);
            int lengthSeconds = parseDurationSeconds(video.duration);
            if (lengthSeconds >= 0 && lengthSeconds < threshold) continue;
            filtered.add(video);
        }
        return filtered;
    }

    /**
     * Parses a duration string into a total number of seconds.
     * Accepts the formats produced by {@link io.github.gohoski.orca.Utils#formatDuration(int)}
     * ("M:SS" or "H:MM:SS"), as well as plain integer seconds.
     *
     * @param duration The duration string from a VideoInfo. May be null or empty
     *                 when the API did not provide a length.
     * @return The duration in seconds, or -1 if it could not be parsed.
     */
    private static int parseDurationSeconds(String duration) {
        if (duration == null) return -1;
        duration = duration.trim();
        if (duration.length() == 0) return -1;
        // convert 0:00 type string to int seconds
        // length int value to VideoInfo class is not added because not all APIs return
        // length int value; additionally we need seconds as a number only for this use-case
        String[] parts = duration.split(":");
        if (parts.length == 0) return -1;
        int total = 0;
        try {
            for (int i = 0; i < parts.length; i++) {
                String part = parts[i].trim();
                if (part.length() == 0) return -1;
                int value = Integer.parseInt(part);
                int factor = 1;
                for (int j = i + 1; j < parts.length; j++) {
                    factor *= 60;
                }
                total += value * factor;
            }
            return total;
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private void populateChannelStrip() {
        if (channelsStrip == null || isDestroyedFlag) return;
        channelsStrip.removeAllViews();
        channelTiles.clear();
        if (subscribedChannels == null || subscribedChannels.isEmpty()) {
            channelsHeader.setVisibility(View.GONE);
            return;
        }
        channelsHeader.setVisibility(View.VISIBLE);
        LayoutInflater inflater = getLayoutInflater();
        for (int i = 0; i < subscribedChannels.size(); i++) {
            final ChannelInfo channel = subscribedChannels.get(i);
            View row = inflater.inflate(R.layout.item_channel_strip, channelsStrip, false);
            TextView title = (TextView) row.findViewById(R.id.channel_title);
            ImageView thumb = (ImageView) row.findViewById(R.id.channel_thumb);
            title.setText(channel.title);

            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    onChannelTileClicked(channel.id);
                }
            });
            channelsStrip.addView(row);
            channelTiles.add(new ChannelTile(channel, thumb, row));
        }
        updateChannelStripSelection();
        checkVisibleStripChannels();
    }

    private void onChannelTileClicked(String channelId) {
        if (channelVideosLoading) return;
        if (channelId.equals(viewingChannelId)) {
            // tapping again deselects and returns to full subscriptions feed
            showFullSubscriptionsFeed();
        } else {
            // Select channel
            openSubscribedChannel(channelId);
        }
    }

    private void updateChannelStripSelection() {
        for (int i = 0; i < channelTiles.size(); i++) {
            ChannelTile tile = channelTiles.get(i);
            boolean isSelected = viewingChannelId != null && viewingChannelId.equals(tile.channel.id);
            if (tile.thumb != null) {
                tile.thumb.setSelected(isSelected);
            }
            if (tile.rootView != null) {
                tile.rootView.setSelected(isSelected);
            }
        }
    }

    private void checkVisibleStripChannels() {
        if (channelsStrip == null || channelsStrip.getChildCount() == 0) return;
        if (channelsHeader == null || channelsHeader.getVisibility() != View.VISIBLE) return;
        if (subscriptionsListView != null && subscriptionsListView.getVisibility() != View.VISIBLE) return;
        if (!channelsStrip.isShown()) return;

        Rect visibleBounds = new Rect();
        boolean stripVisible = channelsStrip.getLocalVisibleRect(visibleBounds);

        for (int i = 0; i < channelsStrip.getChildCount(); i++) {
            View child = channelsStrip.getChildAt(i);
            if (child == null || child.getWidth() == 0 || child.getHeight() == 0) continue;

            if (channelTiles.size() > i) {
                ChannelTile tile = channelTiles.get(i);
                if (tile == null) continue;

                boolean isVisible = stripVisible && visibleBounds.intersects(
                        child.getLeft(), child.getTop(), child.getRight(), child.getBottom());

                if (isVisible) {
                    if (!tile.iconRequested) {
                        tile.iconRequested = true;
                        ImageLoader.loadImage(tile.channel.thumbnail, tile.thumb);
                    }
                } else {
                    if (tile.iconRequested) {
                        tile.iconRequested = false;
                        if (tile.thumb != null) {
                            tile.thumb.setImageDrawable(null);
                        }
                    }
                }
            }
        }
    }

    private static class ChannelTile {
        ChannelInfo channel;
        ImageView thumb;
        View rootView;
        boolean iconRequested = false;

        ChannelTile(ChannelInfo channel, ImageView thumb, View rootView) {
            this.channel = channel;
            this.thumb = thumb;
            this.rootView = rootView;
        }
    }

    private void openSubscribedChannel(String channelId) {
        if (channelId == null || channelId.length() == 0 || channelVideosLoading) return;
        viewingChannelId = channelId;
        channelFeedVideos = null;
        channelVideosLoading = true;
        updateChannelStripSelection();
        View subLoading = findViewById(R.id.subscriptions_loading);
        if (subLoading != null) subLoading.setVisibility(View.VISIBLE);
        View subEmpty = findViewById(R.id.subscriptions_empty);
        if (subEmpty != null) subEmpty.setVisibility(View.GONE);
        updateSubscriptionsUI();
        ChannelInfo info = findSubscribedChannel(channelId);
        if (info != null && info.thumbnail != null && info.thumbnail.length() > 0) {
            ChannelIconResolver.setResolved(channelId, info.thumbnail);
        }
        new ChannelVideosTask().execute(channelId, info);
    }

    /**
     * Finds a subscribed channel's cached info by its ID, or null if not found.
     */
    private ChannelInfo findSubscribedChannel(String channelId) {
        if (subscribedChannels == null) return null;
        for (int i = 0; i < subscribedChannels.size(); i++) {
            ChannelInfo channel = subscribedChannels.get(i);
            if (channel != null && channel.id != null && channel.id.equals(channelId)) {
                return channel;
            }
        }
        return null;
    }

    /**
     * Returns from a channel video list back to the full subscriptions feed.
     */
    private void showFullSubscriptionsFeed() {
        viewingChannelId = null;
        channelFeedVideos = null;
        updateChannelStripSelection();
        bindFeedAdapter();
        updateSubscriptionsUI();
    }

    /**
     * Refreshes subscriptions tab visibility from login state and cached data.
     */
    private void updateSubscriptionsUI() {
        boolean loggedIn = isLoggedIn();
        refreshLocalSubscriptionsStrip();
        boolean hasLocalSubs = localSubscriptions != null && !localSubscriptions.isEmpty();

        View subHint = findViewById(R.id.subscriptions_hint);
        View subLoading = findViewById(R.id.subscriptions_loading);
        View subEmpty = findViewById(R.id.subscriptions_empty);
        View localEmpty = findViewById(R.id.local_subs_empty);
        if (localEmpty != null) {
            localEmpty.setVisibility(hasLocalSubs ? View.GONE : View.VISIBLE);
        }

        if (!loggedIn) {
            if (channelsHeader != null) channelsHeader.setVisibility(View.GONE);
            if (subHint != null) subHint.setVisibility(View.GONE);
            if (subLoading != null) subLoading.setVisibility(localSubFeedLoading ? View.VISIBLE : View.GONE);
            boolean hasLocalVideos = localSubFeedVideos != null && !localSubFeedVideos.isEmpty();
            if (subscriptionsListView != null) {
                subscriptionsListView.setVisibility(hasLocalVideos && !localSubFeedLoading ? View.VISIBLE : View.GONE);
                if (hasLocalVideos) {
                    subscriptionsAdapter = new VideoAdapter(MainActivity.this, R.layout.item_video, localSubFeedVideos);
                    subscriptionsListView.setAdapter(subscriptionsAdapter);
                    subscriptionsListView.setOnItemClickListener(new AdapterView.OnItemClickListener() {
                        @Override
                        public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                            if (position >= 0 && position < localSubFeedVideos.size()) {
                                Intent intent = new Intent(MainActivity.this, VideoActivity.class);
                                intent.putExtra("ID", localSubFeedVideos.get(position).id);
                                startActivity(intent);
                            }
                        }
                    });
                }
            }
            if (subEmpty != null) {
                if (subEmpty instanceof TextView) {
                    ((TextView) subEmpty).setText(R.string.subs_feed_empty);
                }
                subEmpty.setVisibility(hasLocalSubs && !localSubFeedLoading && !hasLocalVideos ? View.VISIBLE : View.GONE);
            }
            return;
        }
        if (subHint != null) subHint.setVisibility(View.GONE);
        if (subEmpty instanceof TextView) {
            ((TextView) subEmpty).setText(R.string.subscriptions_empty);
        }
        boolean hasChannels = channelsLoaded && subscribedChannels != null && !subscribedChannels.isEmpty();
        if (channelsHeader != null)
            channelsHeader.setVisibility(hasChannels ? View.VISIBLE : View.GONE);
        boolean isLoading = subscriptionsLoading || channelVideosLoading;
        if (subLoading != null)
            subLoading.setVisibility(isLoading ? View.VISIBLE : View.GONE);
        List<VideoInfo> displayed = getDisplayedFeedVideos();
        boolean hasVideos = displayed != null && !displayed.isEmpty();
        if (subscriptionsListView != null)
            subscriptionsListView.setVisibility(hasVideos && !channelVideosLoading ? View.VISIBLE : View.GONE);
        boolean showEmpty = subscriptionsLoaded && !isLoading && !hasVideos && viewingChannelId == null;
        if (subEmpty != null)
            subEmpty.setVisibility(showEmpty ? View.VISIBLE : View.GONE);
    }

    private void refreshLocalSubscriptionsStrip() {
        if (!OrcaDatabaseManager.isInitialized()) return;
        localSubscriptions = OrcaDatabaseManager.getInstance().getLocalSubscriptions();
        LinearLayout strip = (LinearLayout) findViewById(R.id.local_subs_strip);
        if (strip == null) return;
        strip.removeAllViews();
        int pad = (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 8f, getResources().getDisplayMetrics());
        int avatarSize = (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 48f, getResources().getDisplayMetrics());
        for (int i = 0; i < localSubscriptions.size(); i++) {
            final LocalSubscription sub = localSubscriptions.get(i);
            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setGravity(Gravity.CENTER_HORIZONTAL);
            card.setPadding(pad, pad / 2, pad, pad / 2);
            card.setMinimumWidth(avatarSize + pad * 2);
            card.setClickable(true);
            card.setBackgroundResource(android.R.color.transparent);

            ImageView avatar = new ImageView(this);
            LinearLayout.LayoutParams imgLp = new LinearLayout.LayoutParams(avatarSize, avatarSize);
            avatar.setLayoutParams(imgLp);
            avatar.setScaleType(ImageView.ScaleType.CENTER_CROP);
            avatar.setBackgroundResource(R.drawable.bg_orca_card);
            avatar.setContentDescription(sub.channelName);
            if (sub.avatarUrl != null && sub.avatarUrl.length() > 0) {
                ImageLoader.loadImage(sub.avatarUrl, avatar, false);
            } else {
                avatar.setImageResource(R.drawable.ic_orca_library);
            }
            card.addView(avatar);

            TextView label = new TextView(this);
            label.setText(sub.channelName);
            label.setTextColor(getResources().getColor(R.color.orca_text_secondary));
            label.setTextSize(11);
            label.setMaxWidth(avatarSize + pad * 2);
            label.setSingleLine(true);
            label.setEllipsize(android.text.TextUtils.TruncateAt.END);
            label.setGravity(Gravity.CENTER);
            card.addView(label);

            card.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    Intent intent = new Intent(MainActivity.this, ChannelActivity.class);
                    intent.putExtra("ID", sub.channelId);
                    startActivity(intent);
                }
            });
            strip.addView(card);
        }
    }

    private void loadLocalSubscriptionsFeed(final boolean force) {
        if (!OrcaDatabaseManager.isInitialized()) return;
        final OrcaDatabaseManager db = OrcaDatabaseManager.getInstance();
        localSubscriptions = db.getLocalSubscriptions();
        if (localSubscriptions.isEmpty()) {
            localSubFeedVideos.clear();
            localSubFeedLoaded = true;
            updateSubscriptionsUI();
            return;
        }
        if (localSubFeedLoading || (localSubFeedLoaded && !force)) {
            updateSubscriptionsUI();
            return;
        }
        if (subscriptionsListView == null) {
            try {
                subscriptionsListView = (ListView) findViewById(R.id.subscriptions_list);
            } catch (Exception ignored) {}
        }

        // Show cached subscription feed immediately so offline / cold opens feel instant
        final ContentSyncManager syncManager = new ContentSyncManager(db);
        List<VideoInfo> cached = syncManager.getCachedFeed(ContentSyncManager.DEFAULT_FEED_LIMIT);
        if (!cached.isEmpty()) {
            localSubFeedVideos = cached;
            localSubFeedLoaded = true;
            updateSubscriptionsUI();
        }

        localSubFeedLoading = true;
        updateSubscriptionsUI();
        new LegacyTask<Void, Void, ContentSyncManager.SyncResult>() {
            @Override
            protected ContentSyncManager.SyncResult doInBackground(Void... params) {
                return syncManager.syncActiveSubscriptions(force, null);
            }

            @Override
            protected void onPostExecute(ContentSyncManager.SyncResult result) {
                localSubFeedLoading = false;
                localSubFeedLoaded = true;
                if (isDestroyedFlag) return;
                if (result != null) {
                    if (!result.videos.isEmpty() || result.status != ContentSyncManager.SyncStatus.OFFLINE) {
                        localSubFeedVideos = result.videos;
                    }
                    if (result.status == ContentSyncManager.SyncStatus.PARTIAL && force) {
                        Toast.makeText(context, R.string.intel_sync_partial, Toast.LENGTH_SHORT).show();
                    } else if (result.status == ContentSyncManager.SyncStatus.OFFLINE && localSubFeedVideos.isEmpty()) {
                        Toast.makeText(context, R.string.intel_sync_offline, Toast.LENGTH_SHORT).show();
                    }
                }
                updateSubscriptionsUI();
            }
        }.execute();
    }

    /**
     * Loads the subscriptions feed on demand, i.e. only when the user opens
     * the Subscriptions tab. Shows cached data when already loaded and ignores
     * calls while a load is in progress, so startup never triggers a request.
     */
    private void loadSubscriptions() {
        if (!isLoggedIn()) {
            loadLocalSubscriptionsFeed(false);
            return;
        }
        if (subscriptionsLoaded && subscriptionVideos != null) {
            updateSubscriptionsUI();
            return;
        }
        if (subscriptionsLoading) {
            return;
        }
        if (subscriptionsListView == null) {
            try {
                subscriptionsListView = (ListView) findViewById(R.id.subscriptions_list);
            } catch (ClassCastException e) {
                subscriptionsListView = null;
            }
            if (subscriptionsListView == null) return;
        }
        subscriptionsLoading = true;
        View subLoading = findViewById(R.id.subscriptions_loading);
        if (subLoading != null) subLoading.setVisibility(View.VISIBLE);
        View subEmpty = findViewById(R.id.subscriptions_empty);
        if (subEmpty != null) subEmpty.setVisibility(View.GONE);
        new SubscriptionsTask().execute();
    }

    private void updateYouTab() {
        boolean loggedIn = isLoggedIn();
        if (meStatus != null) {
            meStatus.setText(loggedIn ? R.string.logged_in : R.string.not_logged_in);
            meStatus.setVisibility(loggedIn ? View.GONE : View.VISIBLE);
        }
        if (meLoginBtn != null) meLoginBtn.setVisibility(loggedIn ? View.GONE : View.VISIBLE);
        if (meChannelRow != null) meChannelRow.setVisibility(loggedIn ? View.VISIBLE : View.GONE);
        if (loggedIn) {
            // While the account is loading show a ProgressBar instead of plain
            // "Loading" text, keeping the row (and the Logout button on the
            // right) visible so the user can log out even if it never loads.
            // Once loaded, the ProgressBar below takes over for history videos.
            boolean channelLoading = authChannelLoading;
            if (meChannelLoading != null) {
                meChannelLoading.setVisibility(channelLoading ? View.VISIBLE : View.GONE);
            }
            if (meChannelTitle != null) {
                meChannelTitle.setVisibility(channelLoading ? View.GONE : View.VISIBLE);
                if (!channelLoading) {
                    if (authChannel != null && authChannel.title != null && authChannel.title.length() > 0) {
                        meChannelTitle.setText(authChannel.title);
                    } else {
                        meChannelTitle.setText("");
                    }
                }
            }
            if (meChannelIcon != null) {
                if (channelLoading) {
                    meChannelIcon.setVisibility(View.GONE);
                    meChannelIcon.setImageDrawable(null);
                } else if (authChannel != null && authChannel.thumbnail != null && authChannel.thumbnail.length() > 0) {
                    meChannelIcon.setVisibility(View.VISIBLE);
                    ImageLoader.loadImage(authChannel.thumbnail, meChannelIcon);
                } else {
                    meChannelIcon.setVisibility(View.GONE);
                    meChannelIcon.setImageDrawable(null);
                }
            }
        } else {
            if (meChannelIcon != null) meChannelIcon.setImageDrawable(null);
            if (meChannelTitle != null) meChannelTitle.setText("");
            if (meChannelLoading != null) meChannelLoading.setVisibility(View.GONE);
            if (meHistoryTitle != null) meHistoryTitle.setVisibility(View.GONE);
            if (meHistoryLoading != null) meHistoryLoading.setVisibility(View.GONE);
            if (meHistoryEmpty != null) meHistoryEmpty.setVisibility(View.GONE);
            if (meHistoryScroll != null) meHistoryScroll.setVisibility(View.GONE);
        }
        updateHistoryUI();

        updateSubscriptionsUI();
        if (!loggedIn) {
            authChannel = null;
            authChannelLoaded = false;
            authChannelLoading = false;
            historyVideos = null;
            historyLoaded = false;
            historyLoading = false;
            historyTiles.clear();
            if (meHistoryStrip != null) meHistoryStrip.removeAllViews();
            subscriptionVideos = null;
            subscriptionsLoaded = false;
            subscriptionsLoading = false;
            subscribedChannels = null;
            channelsLoaded = false;
            viewingChannelId = null;
            channelFeedVideos = null;
            channelVideosLoading = false;
            updateHistoryUI();
            updateSubscriptionsUI();
        }
    }

    /**
     * Loads the auth channel and watch history on demand, i.e. only when logged in.
     * Cached data is shown immediately, concurrent loads are ignored.
     * Channel loads first; history starts only after the channel has loaded
     * so just one spinner shows at a time (channel row, then history).
     */
    private void loadYouTabData() {
        if (!isLoggedIn()) {
            updateYouTab();
            return;
        }
        updateYouTab();
        boolean needChannel = !authChannelLoaded && !authChannelLoading;
        boolean needHistory = !historyLoaded && !historyLoading;
        if (!needChannel && !needHistory) {
            updateHistoryUI();
            return;
        }
        Account account;
        Auth auth;
        try {
            account = AuthManager.getInstance().getAccount();
            auth = AuthManager.getInstance().getAuth();
        } catch (IllegalStateException e) {
            return;
        }
        if (account == null || auth == null) return;
        if (needChannel) {
            authChannelLoading = true;
            updateYouTab();
            updateHistoryUI();
            new AuthChannelTask().execute();
            // History is chained from AuthChannelTask.onPostExecute.
        } else if (needHistory) {
            startHistoryLoad();
        }
    }

    /**
     * Starts the history load. Called either directly when the channel is
     * already cached, or chained after the channel finishes loading.
     */
    private void startHistoryLoad() {
        if (historyLoaded || historyLoading) return;
        if (!isLoggedIn()) return;
        try {
            if (AuthManager.getInstance().getAccount() == null
                    || AuthManager.getInstance().getAuth() == null) {
                return;
            }
        } catch (IllegalStateException e) {
            return;
        }
        historyLoading = true;
        updateHistoryUI();
        new HistoryTask().execute();
    }

    /**
     * Refreshes history section visibility from login state and cached data.
     * Hidden entirely while the account itself is still loading so only the
     * channel-row spinner shows first; the history spinner follows afterwards.
     */
    private void updateHistoryUI() {
        if (meHistoryTitle == null) return;
        if (!isLoggedIn()) return;
        if (authChannelLoading && !authChannelLoaded) {
            if (meHistoryLoading != null) meHistoryLoading.setVisibility(View.GONE);
            meHistoryTitle.setVisibility(View.GONE);
            if (meHistoryEmpty != null) meHistoryEmpty.setVisibility(View.GONE);
            if (meHistoryScroll != null) meHistoryScroll.setVisibility(View.GONE);
            return;
        }
        boolean loading = historyLoading && (historyVideos == null || historyVideos.isEmpty());
        if (meHistoryLoading != null) meHistoryLoading.setVisibility(loading ? View.VISIBLE : View.GONE);
        if (!historyLoaded && !historyLoading) {
            meHistoryTitle.setVisibility(View.GONE);
            if (meHistoryEmpty != null) meHistoryEmpty.setVisibility(View.GONE);
            if (meHistoryScroll != null) meHistoryScroll.setVisibility(View.GONE);
            return;
        }
        boolean hasVideos = historyVideos != null && !historyVideos.isEmpty();
        meHistoryTitle.setVisibility(View.VISIBLE);
        if (meHistoryScroll != null) meHistoryScroll.setVisibility(hasVideos ? View.VISIBLE : View.GONE);
        if (meHistoryEmpty != null) meHistoryEmpty.setVisibility(!loading && !hasVideos ? View.VISIBLE : View.GONE);
    }

    /**
     * Rebuilds the history strip from cached history videos.
     * Uses the dedicated small item_history layout (160dip fixed width,
     * thumbnail is 16:9 so ~90dip tall). Thumbnails are NOT loaded here;
     * checkVisibleHistoryItems() loads only the on-screen ones, same as
     * the channel strip.
     */
    private void populateHistoryStrip() {
        if (meHistoryStrip == null || isDestroyedFlag) return;
        meHistoryStrip.removeAllViews();
        historyTiles.clear();
        if (historyVideos == null || historyVideos.isEmpty()) {
            updateHistoryUI();
            return;
        }
        LayoutInflater inflater = getLayoutInflater();
        int limit = Math.min(historyVideos.size(), MAX_HISTORY_STRIP_ITEMS);
        for (int i = 0; i < limit; i++) {
            final VideoInfo video = historyVideos.get(i);
            if (video == null) continue;
            View row = inflater.inflate(R.layout.item_history, meHistoryStrip, false);
            TextView title = (TextView) row.findViewById(R.id.video_title);
            TextView channel = (TextView) row.findViewById(R.id.channel_title);
            ImageView thumb = (ImageView) row.findViewById(R.id.video_thumbnail);
            TextView duration = (TextView) row.findViewById(R.id.duration);
            if (title != null) title.setText(video.title);
            if (channel != null) {
                String views = video.views > 0 ? getString(R.string.views, Utils.formatNumber(MainActivity.this, video.views)) : null;
                if (video.channel != null && video.channel.length() > 0) {
                    if (views != null) {
                        channel.setText(video.channel + " · " + views);
                    } else {
                        channel.setText(video.channel);
                    }
                    channel.setVisibility(View.VISIBLE);
                } else if (views != null) {
                    channel.setText(views);
                    channel.setVisibility(View.VISIBLE);
                } else {
                    channel.setVisibility(View.GONE);
                }
            }
            if (duration != null) {
                if (video.duration != null && video.duration.length() > 0) {
                    duration.setText(video.duration);
                    duration.setVisibility(View.VISIBLE);
                } else {
                    duration.setVisibility(View.GONE);
                }
            }
            if (thumb != null) {
                thumb.setImageDrawable(null);
            }
            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    Intent intent = new Intent(MainActivity.this, VideoActivity.class);
                    intent.putExtra("ID", video.id);
                    startActivity(intent);
                }
            });
            meHistoryStrip.addView(row);
            historyTiles.add(new HistoryTile(video, thumb));
        }
        updateHistoryUI();
        checkVisibleHistoryItems();
    }

    private static class HistoryTile {
        VideoInfo video;
        ImageView thumb;
        boolean thumbRequested = false;

        HistoryTile(VideoInfo video, ImageView thumb) {
            this.video = video;
            this.thumb = thumb;
        }
    }

    /**
     * Loads thumbnails only for history cards currently visible on screen,
     * unloading off-screen ones to free RAM. Mirrors checkVisibleStripChannels().
     * Polled every STRIP_CHECK_INTERVAL from channelsStripCheckRunnable.
     */
    private void checkVisibleHistoryItems() {
        if (meHistoryStrip == null || meHistoryStrip.getChildCount() == 0) return;
        if (meHistoryScroll == null || meHistoryScroll.getVisibility() != View.VISIBLE) return;
        if (!meHistoryStrip.isShown()) return;

        Rect visibleBounds = new Rect();
        boolean stripVisible = meHistoryStrip.getLocalVisibleRect(visibleBounds);

        for (int i = 0; i < meHistoryStrip.getChildCount(); i++) {
            View child = meHistoryStrip.getChildAt(i);
            if (child == null || child.getWidth() == 0 || child.getHeight() == 0) continue;

            if (historyTiles.size() > i) {
                HistoryTile tile = historyTiles.get(i);
                if (tile == null) continue;

                boolean isVisible = stripVisible && visibleBounds.intersects(
                        child.getLeft(), child.getTop(), child.getRight(), child.getBottom());

                if (isVisible) {
                    if (!tile.thumbRequested) {
                        tile.thumbRequested = true;
                        ImageLoader.loadImage(tile.video.thumbnail, tile.thumb);
                    }
                } else {
                    if (tile.thumbRequested) {
                        tile.thumbRequested = false;
                        if (tile.thumb != null) {
                            tile.thumb.setImageDrawable(null);
                        }
                    }
                }
            }
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        if (searchQuery != null) {
            outState.putString(STATE_SEARCH_QUERY, searchQuery.getText().toString());
        }
        outState.putBoolean(STATE_IS_SEARCH_MODE, isSearchMode);
        outState.putBoolean(STATE_IS_RECOMMENDATIONS, isRecommendations);
    }

    @Override
    protected void onRestoreInstanceState(Bundle savedInstanceState) {
        if (adapter != null) {
            try {
                super.onRestoreInstanceState(savedInstanceState);
            } catch (Exception ignored) {}
        }
    }

    @Override
    public void onLowMemory() {
        super.onLowMemory();
        ImageLoader.clearCache();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        isDestroyedFlag = true;
        channelsStripHandler.removeCallbacks(channelsStripCheckRunnable);
        if (isFinishing()) {
            ImageLoader.clearCache();
        }
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        getMenuInflater().inflate(R.menu.menu_main, menu);
        return true;
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQUEST_LOGIN && resultCode == RESULT_OK) {
            authChannel = null;
            authChannelLoaded = false;
            authChannelLoading = false;
            historyVideos = null;
            historyLoaded = false;
            historyLoading = false;
            historyTiles.clear();
            if (meHistoryStrip != null) meHistoryStrip.removeAllViews();
            updateYouTab();
            // Refresh feed to show recommendations after successful login
            videos = null;
            isSearchMode = false;
            subscriptionVideos = null;
            subscriptionsLoaded = false;
            subscriptionsLoading = false;
            updateSubscriptionsUI();
            View loadingView = findViewById(R.id.loading);
            if (loadingView != null) loadingView.setVisibility(View.VISIBLE);
            View noPopularView = findViewById(R.id.no_popular);
            if (noPopularView != null) noPopularView.setVisibility(View.GONE);
            // Switch to Home tab to show new feed
            try {
                TabHost tabHost = (TabHost) findViewById(R.id.tabHost);
                if (tabHost != null) tabHost.setCurrentTab(0);
            } catch (Exception ignored) {}
            new PopularTask().execute();
        }
    }

    /**
     * Removes the bottom strip lines underneath TabWidget across all Android versions.
     */
    private void removeTabStrip(TabWidget tabWidget) {
        if (tabWidget == null) return;

        // Android 1.6+ (API Level 4+)
        try {
            java.lang.reflect.Method setStripEnabled = tabWidget.getClass().getMethod("setStripEnabled", boolean.class);
            setStripEnabled.invoke(tabWidget, false);
        } catch (Exception ignored) {}

        // Android 1.5 (API Level 3) fallback: disable internal drawing flag
        try {
            java.lang.reflect.Field drawStripsField = tabWidget.getClass().getDeclaredField("mDrawBottomStrips");
            drawStripsField.setAccessible(true);
            drawStripsField.setBoolean(tabWidget, false);
        } catch (Exception ignored) {}

        // Replace strip drawables with a transparent ColorDrawable
        String[] stripFields = new String[] { "mBottomLeftStrip", "mBottomRightStrip", "mLeftStrip", "mRightStrip" };
        for (int i = 0; i < stripFields.length; i++) {
            try {
                java.lang.reflect.Field field = tabWidget.getClass().getDeclaredField(stripFields[i]);
                field.setAccessible(true);
                field.set(tabWidget, new android.graphics.drawable.ColorDrawable(0));
            } catch (Exception ignored) {}
        }
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == R.id.menu_settings) {
            startActivity(new Intent(this, SettingsActivity.class));
            finish();
            return true;
        } else if (item.getItemId() == R.id.menu_about) {
            showAboutDialog();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    private void bindHomeHeaderViews(View root) {
        if (root == null) return;
        heroCard = root.findViewById(R.id.orca_hero_card);
        heroThumbnail = (ImageView) root.findViewById(R.id.hero_thumbnail);
        heroTitle = (TextView) root.findViewById(R.id.hero_title);
        heroMeta = (TextView) root.findViewById(R.id.hero_meta);
        heroPlayBtn = root.findViewById(R.id.hero_play_btn);
        heroInfoBtn = root.findViewById(R.id.hero_info_btn);
        homeSectionTitle = (TextView) root.findViewById(R.id.home_section_title);
        homeRegionChip = root.findViewById(R.id.home_region_chip);
        homeRegionText = (TextView) root.findViewById(R.id.home_region_text);
        if (homeRegionChip != null) {
            homeRegionChip.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    startActivity(new Intent(MainActivity.this, ExploreActivity.class));
                }
            });
        }
        categoryChipsContainer = (LinearLayout) root.findViewById(R.id.category_chips_container);
    }

    private void updateHomeRegionBadge(RegionalPreferences prefs) {
        if (prefs == null) return;
        homeCountryCode = prefs.userCountry;
        homeCountryName = CountryUtils.getLocalizedCountryName(prefs.userCountry);
        if (homeRegionText != null) {
            homeRegionText.setText(getString(R.string.region_badge_format, homeCountryName, homeCountryCode));
        }
    }

    private void setupOrcaChrome(final TabHost tabHost) {
        View topSearch = findViewById(R.id.btn_top_search);
        if (topSearch != null) {
            topSearch.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (tabHost != null) tabHost.setCurrentTab(0);
                    updateBottomNavHighlight(R.id.nav_home);
                    if (searchQuery != null) {
                        searchQuery.post(new Runnable() {
                            @Override
                            public void run() {
                                if (isDestroyedFlag || searchQuery == null) return;
                                searchQuery.requestFocus();
                                android.view.inputmethod.InputMethodManager imm =
                                        (android.view.inputmethod.InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
                                if (imm != null) {
                                    imm.showSoftInput(searchQuery, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT);
                                }
                            }
                        });
                    }
                }
            });
        }
        View topSettings = findViewById(R.id.btn_top_settings);
        if (topSettings != null) {
            topSettings.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    startActivity(new Intent(MainActivity.this, SettingsActivity.class));
                    finish();
                }
            });
        }
        View topAbout = findViewById(R.id.btn_top_about);
        if (topAbout != null) {
            topAbout.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    showAboutDialog();
                }
            });
        }

        // Floating pill bottom navigation bar
        View navHome = findViewById(R.id.nav_home);
        View navShorts = findViewById(R.id.nav_shorts);
        View navExplore = findViewById(R.id.nav_explore);
        View navSubs = findViewById(R.id.nav_subscriptions);
        View navLibrary = findViewById(R.id.nav_library);

        if (navHome != null) {
            navHome.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (tabHost != null) tabHost.setCurrentTab(0);
                    updateBottomNavHighlight(R.id.nav_home);
                    if (isSearchMode) {
                        isSearchMode = false;
                        selectedCategoryIndex = 0;
                        updateCategoryChipStyles();
                        if (searchQuery != null) searchQuery.setText("");
                        View loadingView = findViewById(R.id.loading);
                        if (loadingView != null) loadingView.setVisibility(View.VISIBLE);
                        new PopularTask().execute();
                    } else if (listView != null) {
                        listView.setSelection(0);
                    }
                }
            });
        }
        if (navShorts != null) {
            navShorts.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    startActivity(new Intent(MainActivity.this, ShortsActivity.class));
                }
            });
        }
        if (navExplore != null) {
            navExplore.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    startActivity(new Intent(MainActivity.this, ExploreActivity.class));
                }
            });
        }
        if (navSubs != null) {
            navSubs.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (tabHost != null) tabHost.setCurrentTab(1);
                    updateBottomNavHighlight(R.id.nav_subscriptions);
                }
            });
        }
        if (navLibrary != null) {
            navLibrary.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (tabHost != null) tabHost.setCurrentTab(2);
                    updateBottomNavHighlight(R.id.nav_library);
                }
            });
        }

        // Library "My Collections" rows
        View rowDownloads = findViewById(R.id.row_collection_downloads);
        if (rowDownloads != null) {
            rowDownloads.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    startActivity(new Intent(MainActivity.this, DownloadsActivity.class));
                }
            });
        }
        View rowSettings = findViewById(R.id.row_collection_settings);
        if (rowSettings != null) {
            rowSettings.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    startActivity(new Intent(MainActivity.this, SettingsActivity.class));
                    finish();
                }
            });
        }
        View rowAbout = findViewById(R.id.row_collection_about);
        if (rowAbout != null) {
            rowAbout.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    showAboutDialog();
                }
            });
        }

        updateBottomNavHighlight(activeNavViewId);
    }

    private void updateBottomNavHighlight(int navViewId) {
        activeNavViewId = navViewId;
        int activeColor = getResources().getColor(R.color.orca_text_primary);
        int mutedColor = getResources().getColor(R.color.orca_text_muted);

        int[] navIds = new int[] {
                R.id.nav_home, R.id.nav_shorts, R.id.nav_explore,
                R.id.nav_subscriptions, R.id.nav_library
        };
        int[] iconIds = new int[] {
                R.id.nav_home_icon, R.id.nav_shorts_icon, R.id.nav_explore_icon,
                R.id.nav_subscriptions_icon, R.id.nav_library_icon
        };
        int[] labelIds = new int[] {
                R.id.nav_home_label, R.id.nav_shorts_label, R.id.nav_explore_label,
                R.id.nav_subscriptions_label, R.id.nav_library_label
        };

        for (int i = 0; i < navIds.length; i++) {
            boolean active = (navIds[i] == navViewId);
            ImageView iv = (ImageView) findViewById(iconIds[i]);
            if (iv != null) {
                iv.setColorFilter(active ? activeColor : mutedColor);
            }
            TextView tv = (TextView) findViewById(labelIds[i]);
            if (tv != null) {
                tv.setTextColor(active ? activeColor : mutedColor);
                tv.setTypeface(null, active ? Typeface.BOLD : Typeface.NORMAL);
            }
        }
    }

    private void setupCategoryChips() {
        if (categoryChipsContainer == null) return;
        categoryChipsContainer.removeAllViews();

        final int[] labelRes = new int[] {
                R.string.cat_all, R.string.cat_cinema, R.string.cat_nature,
                R.string.cat_scifi, R.string.cat_documentary, R.string.cat_music,
                R.string.cat_gaming, R.string.cat_tech
        };
        final String[] queries = new String[] {
                "", "cinematic 4k film", "nature documentary 4k",
                "sci-fi short film", "documentary", "music live session",
                "gaming", "technology review"
        };

        int padH = (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 16f, getResources().getDisplayMetrics());
        int padV = (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 8f, getResources().getDisplayMetrics());
        int marginEnd = (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 8f, getResources().getDisplayMetrics());

        for (int i = 0; i < labelRes.length; i++) {
            final int idx = i;
            TextView chip = new TextView(this);
            chip.setText(labelRes[i]);
            chip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
            chip.setPadding(padH, padV, padH, padV);
            chip.setClickable(true);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.setMarginEnd(marginEnd);
            chip.setLayoutParams(lp);
            chip.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    selectedCategoryIndex = idx;
                    updateCategoryChipStyles();
                    View loadingView = findViewById(R.id.loading);
                    View noPopularView = findViewById(R.id.no_popular);
                    if (noPopularView != null) noPopularView.setVisibility(View.GONE);
                    if (loadingView != null) loadingView.setVisibility(View.VISIBLE);
                    if (idx == 0) {
                        isSearchMode = false;
                        if (searchQuery != null) searchQuery.setText("");
                        updateBottomNavHighlight(R.id.nav_home);
                        new PopularTask().execute();
                    } else {
                        isSearchMode = true;
                        updateBottomNavHighlight(R.id.nav_home);
                        new SearchTask().execute(queries[idx]);
                    }
                }
            });
            categoryChipsContainer.addView(chip);
        }
        updateCategoryChipStyles();
    }

    private void updateCategoryChipStyles() {
        if (categoryChipsContainer == null) return;
        int darkText = getResources().getColor(R.color.orca_on_accent);
        int secondaryText = getResources().getColor(R.color.orca_text_secondary);
        for (int i = 0; i < categoryChipsContainer.getChildCount(); i++) {
            View child = categoryChipsContainer.getChildAt(i);
            if (child instanceof TextView) {
                TextView chip = (TextView) child;
                boolean selected = (i == selectedCategoryIndex);
                chip.setBackgroundResource(selected ? R.drawable.bg_chip_selected : R.drawable.bg_chip_unselected);
                chip.setTextColor(selected ? darkText : secondaryText);
                chip.setTypeface(null, selected ? Typeface.BOLD : Typeface.NORMAL);
            }
        }
    }

    private void updateFeaturedHero() {
        if (homeSectionTitle != null) {
            if (isSearchMode) {
                homeSectionTitle.setText(R.string.search_results);
            } else if (homeUsedRegional && homeCountryName != null && homeCountryName.length() > 0) {
                homeSectionTitle.setText(getString(R.string.trending_in_country, homeCountryName));
            } else if (!isRecommendations) {
                homeSectionTitle.setText(R.string.global_trending);
            } else {
                homeSectionTitle.setText(R.string.trending_now);
            }
        }
        if (heroCard == null) return;
        if (isSearchMode || videos == null || videos.isEmpty()) {
            heroCard.setVisibility(View.GONE);
            return;
        }
        final VideoInfo featured = videos.get(0);
        if (featured == null) {
            heroCard.setVisibility(View.GONE);
            return;
        }
        heroCard.setVisibility(View.VISIBLE);
        if (heroTitle != null) {
            heroTitle.setText(featured.title != null ? featured.title : "");
        }
        if (heroMeta != null) {
            StringBuilder meta = new StringBuilder();
            if (featured.channel != null && featured.channel.length() > 0) {
                meta.append(featured.channel);
            }
            if (featured.views > 0) {
                if (meta.length() > 0) meta.append(" · ");
                meta.append(getString(R.string.views, Utils.formatNumber(this, featured.views)));
            }
            heroMeta.setText(meta.toString());
        }
        if (heroThumbnail != null && featured.thumbnail != null && featured.thumbnail.length() > 0) {
            ImageLoader.loadImage(featured.thumbnail, heroThumbnail);
        }
        View.OnClickListener openVideo = new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Intent intent = new Intent(MainActivity.this, VideoActivity.class);
                intent.putExtra("ID", featured.id);
                startActivity(intent);
            }
        };
        heroCard.setOnClickListener(openVideo);
        if (heroPlayBtn != null) heroPlayBtn.setOnClickListener(openVideo);
        if (heroInfoBtn != null) {
            heroInfoBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    StringBuilder info = new StringBuilder();
                    if (featured.channel != null && featured.channel.length() > 0) {
                        info.append(featured.channel).append("\n");
                    }
                    if (featured.duration != null && featured.duration.length() > 0) {
                        info.append(featured.duration);
                    }
                    if (featured.views > 0) {
                        if (info.length() > 0) info.append(" · ");
                        info.append(getString(R.string.views, Utils.formatNumber(MainActivity.this, featured.views)));
                    }
                    new android.app.AlertDialog.Builder(MainActivity.this)
                            .setTitle(featured.title != null ? featured.title : getString(R.string.app_name))
                            .setMessage(info.toString())
                            .setPositiveButton(R.string.play_action, new android.content.DialogInterface.OnClickListener() {
                                @Override
                                public void onClick(android.content.DialogInterface dialog, int which) {
                                    Intent intent = new Intent(MainActivity.this, VideoActivity.class);
                                    intent.putExtra("ID", featured.id);
                                    startActivity(intent);
                                }
                            })
                            .setNegativeButton(android.R.string.cancel, null)
                            .show();
                }
            });
        }
    }

    private void showDownloadsCollectionDialog() {
        final List<java.io.File> downloadedFiles = new ArrayList<java.io.File>();
        java.io.File[] dirs = new java.io.File[] {
                VideoStorage.getAppDownloadsDir(this),
                VideoStorage.getVideosDir(this)
        };
        for (int d = 0; d < dirs.length; d++) {
            java.io.File dir = dirs[d];
            if (dir != null && dir.exists() && dir.isDirectory()) {
                java.io.File[] files = dir.listFiles();
                if (files != null) {
                    for (int f = 0; f < files.length; f++) {
                        java.io.File file = files[f];
                        if (file != null && file.isFile() && file.length() > 0) {
                            String name = file.getName().toLowerCase();
                            if (name.endsWith(".mp4") || name.endsWith(".3gp") || name.endsWith(".webm")) {
                                downloadedFiles.add(file);
                            }
                        }
                    }
                }
            }
        }
        if (downloadedFiles.isEmpty()) {
            new android.app.AlertDialog.Builder(this)
                    .setTitle(R.string.downloads_title)
                    .setMessage(R.string.no_downloads)
                    .setPositiveButton(android.R.string.ok, null)
                    .show();
            return;
        }
        CharSequence[] items = new CharSequence[downloadedFiles.size()];
        for (int i = 0; i < downloadedFiles.size(); i++) {
            java.io.File file = downloadedFiles.get(i);
            items[i] = file.getName() + " (" + VideoStorage.formatSize(file.length()) + ")";
        }
        new android.app.AlertDialog.Builder(this)
                .setTitle(R.string.downloads_title)
                .setItems(items, new android.content.DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface dialog, int which) {
                        java.io.File selected = downloadedFiles.get(which);
                        try {
                            android.net.Uri contentUri = VideoStorage.getVideoUri(MainActivity.this, selected);
                            Intent playIntent = new Intent(MainActivity.this, VideoActivity.class);
                            playIntent.putExtra(VideoActivity.EXTRA_LOCAL_URI, contentUri.toString());
                            playIntent.putExtra(VideoActivity.EXTRA_LOCAL_TITLE, selected.getName());
                            playIntent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                            startActivity(playIntent);
                        } catch (Exception e) {
                            Toast.makeText(MainActivity.this, R.string.unsupported_format, Toast.LENGTH_SHORT).show();
                        }
                    }
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void showAboutDialog() {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 20f, getResources().getDisplayMetrics());
        layout.setPadding(pad, pad, pad, pad);

        final ImageView imageView = new ImageView(this);
        int iconSize = (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 72f, getResources().getDisplayMetrics());
        LinearLayout.LayoutParams iconLp = new LinearLayout.LayoutParams(iconSize, iconSize);
        iconLp.gravity = Gravity.CENTER_HORIZONTAL;
        iconLp.bottomMargin = pad / 2;
        imageView.setLayoutParams(iconLp);
        imageView.setImageResource(R.drawable.ic_launcher_orca);
        layout.addView(imageView);

        final TextView app = new TextView(this);
        app.setText(getString(R.string.app_name) + " v" + BuildConfig.VERSION_NAME);
        app.setTypeface(null, Typeface.BOLD);
        app.setTextSize(20);
        app.setTextColor(getResources().getColor(R.color.orca_text_primary));
        app.setGravity(Gravity.CENTER_HORIZONTAL);
        layout.addView(app);

        final TextView text = new TextView(this);
        text.setPadding(0, pad / 2, 0, 0);
        text.setTextColor(getResources().getColor(R.color.orca_text_secondary));
        text.setTextSize(13);
        text.setText(getString(R.string.about_) + "\n\nMIT License\n" +
                "\n" +
                "Copyright (c) 2021-2025 Arman Jussupgaliyev\n" +
                "\n" +
                "Permission is hereby granted, free of charge, to any person obtaining a copy\n" +
                "of this software and associated documentation files (the \"Software\"), to deal\n" +
                "in the Software without restriction, including without limitation the rights\n" +
                "to use, copy, modify, merge, publish, distribute, sublicense, and/or sell\n" +
                "copies of the Software, and to permit persons to whom the Software is\n" +
                "furnished to do so, subject to the following conditions:\n" +
                "\n" +
                "The above copyright notice and this permission notice shall be included in all\n" +
                "copies or substantial portions of the Software.\n" +
                "\n" +
                "THE SOFTWARE IS PROVIDED \"AS IS\", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR\n" +
                "IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,\n" +
                "FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE\n" +
                "AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER\n" +
                "LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,\n" +
                "OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE\n" +
                "SOFTWARE.");
        layout.addView(text);

        ScrollView scrollView = new ScrollView(this);
        scrollView.addView(layout);

        new android.app.AlertDialog.Builder(this)
                .setTitle(R.string.about_orca)
                .setView(scrollView)
                .setNeutralButton(android.R.string.ok, null).show();
    }

    private class SearchTask extends LegacyTask<String, Void, SearchResult> {
        @Override
        protected SearchResult doInBackground(String... params) {
            SearchResult result = new SearchResult();
            try {
                if (metadata == null) {
                    try {
                        metadata = Manager.getInstance().getMetadata();
                    } catch (IllegalStateException ignored) {}
                }
                if (metadata != null) {
                    result.videos = metadata.search(params[0]);
                } else {
                    result.error = new Exception("Metadata client not initialized.");
                }
            } catch (Exception e) {
                result.error = e;
            }
            return result;
        }

        @Override
        protected void onPostExecute(SearchResult result) {
            if (isDestroyedFlag || !isSearchMode) return;
            ImageLoader.cancelAllLoads();
            View loadingView = findViewById(R.id.loading);
            if (loadingView != null) loadingView.setVisibility(View.GONE);
            TextView emptyView = (TextView) findViewById(R.id.empty_videos);
            if (result.error != null) {
                Toast.makeText(MainActivity.this, getString(R.string.search_failed, result.error.getMessage()), Toast.LENGTH_LONG).show();
                if (emptyView != null) emptyView.setVisibility(View.GONE);
            } else if (result.videos != null) {
                videos = result.videos;
                adapter = new VideoAdapter(MainActivity.this, R.layout.item_video, videos);
                if (listView != null) {
                    setAdapterForView(listView, adapter);
                    listView.setSelection(0);
                }
                if (emptyView != null) {
                    if (videos == null || videos.isEmpty()) {
                        emptyView.setVisibility(View.VISIBLE);
                    } else {
                        emptyView.setVisibility(View.GONE);
                    }
                }
                updateFeaturedHero();
            }
        }
    }

    private class SearchResult {
        List<VideoInfo> videos;
        Exception error;
    }

    private class PopularTask extends LegacyTask<Void, Void, PopularResult> {
        @Override
        protected void onPreExecute() {
            popularTaskRunning = true;
        }

        @Override
        protected PopularResult doInBackground(Void... params) {
            PopularResult result = new PopularResult();
            try {
                try {
                    if (AuthManager.getInstance().isLoggedIn()) {
                        Account account = AuthManager.getInstance().getAccount();
                        Auth auth = AuthManager.getInstance().getAuth();
                        if (account != null && auth != null) {
                            try {
                                List<VideoInfo> rec = auth.getRecommendations(account);
                                if (rec != null && !rec.isEmpty()) {
                                    result.videos = DiscoveryRepository.applyLocalRanking(rec, "trending");
                                    result.isRecommendations = true;
                                    return result;
                                }
                            } catch (Exception e) {
                                e.printStackTrace();
                            }
                        }
                    }
                } catch (IllegalStateException ignored) {}

                try {
                    DiscoveryRepository.DiscoveryFeedResult discovery = DiscoveryRepository.loadHomeDiscovery(metadata);
                    List<VideoInfo> homeVideos = discovery.videos;
                    try {
                        if (OrcaDatabaseManager.isInitialized()
                                && ConfigManager.getInstance().getConfig().isIntelligencePersonalizedEnabled()
                                && homeVideos != null && !homeVideos.isEmpty()) {
                            OrcaDatabaseManager db = OrcaDatabaseManager.getInstance();
                            List<VideoInfo> subCached = db.getSubscriptionFeedVideos(24);
                            FeedComposer composer = new FeedComposer(db);
                            List<FeedComposer.FeedSection> sections = composer.compose(homeVideos, subCached);
                            List<VideoInfo> composed = FeedComposer.flattenUnique(sections);
                            if (!composed.isEmpty()) {
                                homeVideos = composed;
                            } else {
                                homeVideos = new IntelligenceEngine(db).rank(homeVideos);
                            }
                        }
                    } catch (Exception ignored) {}
                    result.videos = homeVideos;
                    result.usedRegional = discovery.usedRegionalFeed;
                    if (discovery.preferences != null) {
                        result.countryCode = discovery.preferences.userCountry;
                        result.countryName = CountryUtils.getLocalizedCountryName(discovery.preferences.userCountry);
                    }
                    return result;
                } catch (Exception e) {
                    e.printStackTrace();
                }

                if (metadata != null) {
                    result.videos = metadata.getPopularVideos();
                } else {
                    result.error = new Exception("Popular unavailable");
                }
            } catch (Exception e) {
                e.printStackTrace();
                result.error = e;
            }
            return result;
        }

        @Override
        protected void onPostExecute(PopularResult result) {
            popularTaskRunning = false;
            if (isDestroyedFlag || isSearchMode) return;
            View loadingView = findViewById(R.id.loading);
            if (loadingView != null) loadingView.setVisibility(View.GONE);
            View noPopularView = findViewById(R.id.no_popular);
            TextView emptyView = (TextView) findViewById(R.id.empty_videos);
            if (emptyView != null) emptyView.setVisibility(View.GONE);
            if (result.error != null) {
                if (noPopularView != null) noPopularView.setVisibility(View.VISIBLE);
                result.error.printStackTrace();
            } else {
                result.videos = filterShorts(result.videos, config.isHideShortsRecommendations());
                if (result.videos == null || result.videos.size() == 0) {
                    if (noPopularView != null) noPopularView.setVisibility(View.VISIBLE);
                } else {
                    if (noPopularView != null) noPopularView.setVisibility(View.GONE);
                    homePaginator.reset();
                    homePaginator.appendPage(result.videos, 1, "", !result.isRecommendations);
                    videos = new ArrayList<VideoInfo>(homePaginator.getItems());
                    isRecommendations = result.isRecommendations;
                    homeUsedRegional = result.usedRegional;
                    if (result.countryCode != null) {
                        homeCountryCode = result.countryCode;
                        homeCountryName = result.countryName;
                        lastLoadedCountryCode = result.countryCode;
                    }
                    int layout = result.isRecommendations ? R.layout.item_video : R.layout.item_video_noicon;
                    adapter = new VideoAdapter(context, layout, videos);
                    if (listView != null) {
                        setAdapterForView(listView, adapter);
                    }
                    updateFeaturedHero();
                    updateHomeFooter(0, false);
                    if (homeRegionText != null && homeCountryCode != null && homeCountryName != null) {
                        homeRegionText.setText(getString(R.string.region_badge_format, homeCountryName, homeCountryCode));
                    }
                }
            }
        }
    }

    private void updateHomeFooter(int textRes, boolean visible) {
        if (homeFooterView == null) return;
        if (visible && textRes != 0) {
            homeFooterView.setText(textRes);
            homeFooterView.setVisibility(View.VISIBLE);
        } else {
            homeFooterView.setVisibility(View.GONE);
        }
    }

    private class LoadMoreHomeTask extends LegacyTask<Void, Void, List<VideoInfo>> {
        private final int targetPage;

        LoadMoreHomeTask(int targetPage) {
            this.targetPage = targetPage;
        }

        @Override
        protected List<VideoInfo> doInBackground(Void... params) {
            try {
                return DiscoveryRepository.loadHomeDiscoveryPage(targetPage);
            } catch (Exception e) {
                return new ArrayList<VideoInfo>();
            }
        }

        @Override
        protected void onPostExecute(List<VideoInfo> batch) {
            if (isDestroyedFlag || isSearchMode) {
                homePaginator.setLoading(false);
                return;
            }
            List<VideoInfo> filtered = filterShorts(batch, config.isHideShortsRecommendations());
            int added = homePaginator.appendPage(filtered, targetPage, "", filtered != null && !filtered.isEmpty());
            if (added > 0 && videos != null) {
                videos.clear();
                videos.addAll(homePaginator.getItems());
                if (adapter != null) {
                    adapter.notifyDataSetChanged();
                }
            }
            if (!homePaginator.hasMore()) {
                updateHomeFooter(R.string.feed_end_reached, true);
            } else {
                updateHomeFooter(0, false);
            }
        }
    }

    private class PopularResult {
        List<VideoInfo> videos;
        boolean isRecommendations;
        boolean usedRegional;
        String countryCode;
        String countryName;
        Exception error;
    }

    private class SubscriptionsTask extends LegacyTask<Void, Void, SubscriptionsResult> {
        @Override
        protected SubscriptionsResult doInBackground(Void... params) {
            SubscriptionsResult result = new SubscriptionsResult();
            try {
                Account account = AuthManager.getInstance().getAccount();
                Auth auth = AuthManager.getInstance().getAuth();
                if (account == null || auth == null) {
                    result.error = new Exception("Not logged in");
                } else {
                    try {
                        result.channels = auth.getSubscribedChannels(account);
                    } catch (Exception e) {
                        e.printStackTrace();
                    }
                    // Show the channel list immediately while the video feed
                    // is still loading for gradual loading without sudden hides.
                    if (result.channels != null) {
                        final List<ChannelInfo> earlyChannels = result.channels;
                        MainActivity.this.runOnUiThread(new Runnable() {
                            @Override
                            public void run() {
                                if (isDestroyedFlag || !isLoggedIn()) return;
                                subscribedChannels = earlyChannels;
                                channelsLoaded = true;
                                populateChannelStrip();
                                updateSubscriptionsUI();
                            }
                        });
                    }
                    result.videos = auth.getSubscriptionsFeed(account);
                }
            } catch (Exception e) {
                e.printStackTrace();
                result.error = e;
            }
            return result;
        }

        @Override
        protected void onPostExecute(SubscriptionsResult result) {
            subscriptionsLoading = false;
            if (isDestroyedFlag) return;
            View loadingView = findViewById(R.id.subscriptions_loading);
            if (loadingView != null) loadingView.setVisibility(View.GONE);
            if (result.channels != null) {
                subscribedChannels = result.channels;
                channelsLoaded = true;
                populateChannelStrip();
            }
            if (!isLoggedIn()) {
                updateSubscriptionsUI();
                return;
            }
            if (result.error != null) {
                Toast.makeText(MainActivity.this, getString(R.string.subscriptions_failed, result.error.getMessage()), Toast.LENGTH_LONG).show();
                updateSubscriptionsUI();
            } else if (result.videos != null) {
                subscriptionVideos = filterShorts(result.videos, config.isHideShortsSubscriptions());
                subscriptionsLoaded = true;
                bindFeedAdapter();
                updateSubscriptionsUI();
            } else {
                updateSubscriptionsUI();
            }
        }
    }

    private class SubscriptionsResult {
        List<VideoInfo> videos;
        List<ChannelInfo> channels;
        Exception error;
    }

    private class ChannelVideosTask extends LegacyTask<Object, Void, ChannelVideosResult> {
        @Override
        protected ChannelVideosResult doInBackground(Object... params) {
            ChannelVideosResult result = new ChannelVideosResult();
            result.channelId = (String) params[0];
            // Channel video endpoints don't return channel metadata, so reuse
            // the info (name and icon) already loaded for the strip tile.
            ChannelInfo info = params.length > 1 ? (ChannelInfo) params[1] : null;
            try {
                ChannelApi channelApi = Manager.getInstance().getChannelApi();
                result.videos = channelApi.getChannelVideos(result.channelId, 0);
            } catch (Exception e) {
                e.printStackTrace();
                result.error = e;
            }
            if (result.videos != null && info != null) {
                applyChannelMetadata(result.videos, info);
            }
            return result;
        }

        @Override
        protected void onPostExecute(ChannelVideosResult result) {
            channelVideosLoading = false;
            if (isDestroyedFlag) return;
            if (result.channelId == null || !result.channelId.equals(viewingChannelId)) return;
            View subLoading = findViewById(R.id.subscriptions_loading);
            if (subLoading != null) subLoading.setVisibility(View.GONE);
            if (result.error != null) {
                Toast.makeText(MainActivity.this, getString(R.string.channel_videos_failed, result.error.getMessage()), Toast.LENGTH_LONG).show();
                viewingChannelId = null;
                channelFeedVideos = null;
                updateChannelStripSelection();
                updateSubscriptionsUI();
                return;
            }
            channelFeedVideos = result.videos != null ? result.videos : new ArrayList<VideoInfo>();
            bindFeedAdapter();
            updateSubscriptionsUI();
        }
    }

    /**
     * Fills in channel name, icon URL and channel ID on videos returned by
     * channel endpoints (which don't include this metadata), reusing the info
     * already fetched with the subscribed channels list. The icon URL matches
     * the strip tile's, so ImageLoader serves it straight from the memory cache
     * instead of downloading it again for every video row.
     */
    private static void applyChannelMetadata(List<VideoInfo> videos, ChannelInfo info) {
        boolean hasTitle = info.title != null && info.title.length() > 0;
        boolean hasIcon = info.thumbnail != null && info.thumbnail.length() > 0;
        if (!hasTitle && !hasIcon) return;
        for (int i = 0; i < videos.size(); i++) {
            VideoInfo video = videos.get(i);
            boolean needsTitle = hasTitle && (video.channel == null || video.channel.length() == 0);
            boolean needsIcon = hasIcon && (video.channelThumbnail == null || video.channelThumbnail.length() == 0);
            if (!needsTitle && !needsIcon && video.channelId != null) continue;
            videos.set(i, new VideoInfo(
                    video.id, video.title, video.thumbnail,
                    needsTitle ? info.title : video.channel,
                    needsIcon ? info.thumbnail : video.channelThumbnail,
                    video.channelId != null ? video.channelId : info.id,
                    video.duration, video.views, video.publishedAt));
        }
    }

    private class ChannelVideosResult {
        String channelId;
        List<VideoInfo> videos;
        Exception error;
    }

    private class AuthChannelTask extends LegacyTask<Void, Void, AuthChannelResult> {
        @Override
        protected AuthChannelResult doInBackground(Void... params) {
            AuthChannelResult result = new AuthChannelResult();
            try {
                Account account = AuthManager.getInstance().getAccount();
                Auth auth = AuthManager.getInstance().getAuth();
                if (account == null || auth == null) {
                    result.error = new Exception("Not logged in");
                } else {
                    result.channel = auth.getAuthChannel(account);
                }
            } catch (Exception e) {
                e.printStackTrace();
                result.error = e;
            }
            return result;
        }

        @Override
        protected void onPostExecute(AuthChannelResult result) {
            authChannelLoading = false;
            if (isDestroyedFlag) return;
            if (!isLoggedIn()) return;
            if (result.error != null) {
                authChannelLoaded = true;
                updateYouTab();
            } else {
                authChannel = result.channel;
                authChannelLoaded = true;
                updateYouTab();
            }
            // Chain history after the channel so spinners appear sequentially.
            startHistoryLoad();
        }
    }

    private class AuthChannelResult {
        ChannelInfo channel;
        Exception error;
    }

    private class HistoryTask extends LegacyTask<Void, Void, HistoryResult> {
        @Override
        protected HistoryResult doInBackground(Void... params) {
            HistoryResult result = new HistoryResult();
            try {
                Account account = AuthManager.getInstance().getAccount();
                Auth auth = AuthManager.getInstance().getAuth();
                if (account == null || auth == null) {
                    result.error = new Exception("Not logged in");
                } else {
                    result.videos = auth.getHistory(account);
                }
            } catch (Exception e) {
                e.printStackTrace();
                result.error = e;
            }
            return result;
        }

        @Override
        protected void onPostExecute(HistoryResult result) {
            historyLoading = false;
            if (isDestroyedFlag) return;
            if (!isLoggedIn()) return;
            if (result.error != null) {
                historyLoaded = true;
                historyVideos = new ArrayList<VideoInfo>();
                updateHistoryUI();
            } else {
                historyVideos = result.videos != null ? result.videos : new ArrayList<VideoInfo>();
                historyLoaded = true;
                populateHistoryStrip();
            }
        }
    }

    private class HistoryResult {
        List<VideoInfo> videos;
        Exception error;
    }
}
