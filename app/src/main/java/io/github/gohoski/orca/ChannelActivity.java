package io.github.gohoski.orca;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.KeyEvent;
import android.widget.AbsListView;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TabHost;
import android.widget.TabWidget;
import android.widget.TextView;
import android.widget.Toast;

import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.List;

import io.github.gohoski.orca.api.ChannelApi;
import io.github.gohoski.orca.api.Manager;
import io.github.gohoski.orca.api.Metadata;
import io.github.gohoski.orca.api.ContentUnavailableException;
import android.widget.Button;
import io.github.gohoski.orca.data.Channel;
import io.github.gohoski.orca.data.LocalSubscription;
import io.github.gohoski.orca.data.PagedResult;
import io.github.gohoski.orca.data.VideoInfo;
import io.github.gohoski.orca.db.OrcaDatabaseManager;
import io.github.gohoski.orca.intelligence.BehaviorAnalyzer;
import io.github.gohoski.orca.intelligence.SubscriptionManager;
import io.github.gohoski.orca.discovery.FeedPaginator;
import io.github.gohoski.orca.ui.VideoAdapter;
import io.github.gohoski.orca.util.ImageLoader;
import io.github.gohoski.orca.util.LegacyTask;
import io.github.gohoski.orca.util.LocaleHelper;

/**
 * Created by Gleb on 12.03.2026.
 */

public class ChannelActivity extends Activity {
    Metadata api;
    ChannelApi channelApi;
    String channelId;
    Channel channel;
    LinearLayout channelLayout;
    Context context;
    ImageView banner;
    boolean isDestroyedFlag = false;

    TabHost tabHost;
    AbsListView forYouList;
    AbsListView videosList;
    VideoAdapter forYouAdapter;
    VideoAdapter videosAdapter;

    Spinner sortingSpinner;
    int currentSort = 0; // 0 = Latest, 1 = Popular
    boolean metadataGetVideosFailed = false;

    List<VideoInfo> forYouVideos = null;
    List<VideoInfo> latestVideos = null;
    List<VideoInfo> popularVideos = null;

    private Button subscribeBtn;
    private TextView videosFooter;
    private View errorLayout;
    private TextView errorText;
    private boolean locallySubscribed = false;
    private final FeedPaginator latestPaginator = new FeedPaginator();
    private final FeedPaginator popularPaginator = new FeedPaginator();

    private void setAdapterForView(AbsListView view, VideoAdapter adapter) {
        if (view instanceof ListView) {
            ((ListView) view).setAdapter(adapter);
        } else if (view instanceof GridView) {
            ((GridView) view).setAdapter(adapter);
        }
    }

    @Override
    protected void attachBaseContext(Context newBase) {
        super.attachBaseContext(LocaleHelper.wrapContext(newBase));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        LocaleHelper.applyWindowLayoutDirection(this);
        setContentView(R.layout.activity_channel);

        channelId = getIntent().getStringExtra("ID");
        channelLayout = (LinearLayout) findViewById(R.id.channel);
        banner = (ImageView) findViewById(R.id.banner);
        context = this;

        View channelBack = findViewById(R.id.btn_channel_back);
        if (channelBack != null) {
            channelBack.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    finish();
                }
            });
        }
        View channelSettings = findViewById(R.id.btn_channel_settings);
        if (channelSettings != null) {
            channelSettings.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    startActivity(new Intent(ChannelActivity.this, SettingsActivity.class));
                }
            });
        }

        channelLayout.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                if (channel == null) return;

                TextView text = new TextView(context);
                text.setText(getString(R.string.subscribers, NumberFormat.getNumberInstance().format(channel.subscriberCount))
                        + "\n\n" + channel.description);
                text.setPadding(15,15,15,15);

                ScrollView scroll = new ScrollView(context);
                scroll.addView(text);

                new AlertDialog.Builder(context).setTitle(channel.title).setView(scroll).show();
            }
        });

        subscribeBtn = (Button) findViewById(R.id.btn_channel_subscribe);
        videosFooter = (TextView) findViewById(R.id.channel_videos_footer);
        errorLayout = findViewById(R.id.channel_error_layout);
        errorText = (TextView) findViewById(R.id.tv_channel_error);

        View retryBtn = findViewById(R.id.btn_channel_retry);
        if (retryBtn != null) {
            retryBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (errorLayout != null) errorLayout.setVisibility(View.GONE);
                    findViewById(R.id.loading).setVisibility(View.VISIBLE);
                    new LoadChannelTask().execute(channelId);
                }
            });
        }

        if (subscribeBtn != null) {
            subscribeBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    toggleLocalSubscription();
                }
            });
        }

        refreshSubscribeButtonState();
        new LoadChannelTask().execute(channelId);
    }

    private FeedPaginator activePaginator() {
        return currentSort == 1 ? popularPaginator : latestPaginator;
    }

    private void refreshSubscribeButtonState() {
        if (subscribeBtn == null) return;
        if (channelId != null && channelId.length() > 0 && OrcaDatabaseManager.isInitialized()) {
            locallySubscribed = OrcaDatabaseManager.getInstance().isLocallySubscribed(channelId);
        } else {
            locallySubscribed = false;
        }
        subscribeBtn.setText(locallySubscribed ? R.string.subscribed : R.string.subscribe);
        subscribeBtn.setBackgroundResource(locallySubscribed ? R.drawable.bg_pill_outlined : R.drawable.bg_pill_white);
        subscribeBtn.setTextColor(getResources().getColor(
                locallySubscribed ? R.color.orca_text_primary : R.color.orca_on_accent));
    }

    private void toggleLocalSubscription() {
        if (channel == null || channelId == null || channelId.length() == 0 || !OrcaDatabaseManager.isInitialized()) {
            return;
        }
        SubscriptionManager subManager = SubscriptionManager.getDefault();
        BehaviorAnalyzer analyzer = BehaviorAnalyzer.getDefault();
        if (locallySubscribed) {
            if (subManager != null) subManager.unsubscribe(channelId);
            if (analyzer != null) {
                analyzer.recordChannelSubscriptionChangeAsync(false, channelId, channel.title, "channel");
            }
            locallySubscribed = false;
            Toast.makeText(context, getString(R.string.subs_channel_removed, channel.title), Toast.LENGTH_SHORT).show();
        } else {
            if (subManager != null) {
                subManager.subscribe(channelId, channel.title, channel.thumbnail, channel.subscriberCount);
            }
            if (analyzer != null) {
                analyzer.recordChannelSubscriptionChangeAsync(true, channelId, channel.title, "channel");
            }
            locallySubscribed = true;
            Toast.makeText(context, getString(R.string.subs_channel_added, channel.title), Toast.LENGTH_SHORT).show();
        }
        refreshSubscribeButtonState();
    }

    private void setupTabs(final boolean hasForYou, final boolean hasLatestFallback) {
        tabHost = (TabHost) findViewById(android.R.id.tabhost);
        tabHost.setup();

        if (hasForYou) {
            tabHost.addTab(tabHost.newTabSpec("for_you").setIndicator(getString(R.string.for_you)).setContent(R.id.for_you));

            forYouList = (AbsListView) findViewById(R.id.for_you_list);
            findViewById(R.id.for_you_loading).setVisibility(View.GONE);
            forYouList.setVisibility(View.VISIBLE);

            int forYouLayout = forYouList instanceof GridView
                    ? R.layout.item_video_noicon
                    : R.layout.item_video_compact;
            forYouAdapter = new VideoAdapter(context, forYouLayout, forYouVideos, true);
            setAdapterForView(forYouList, forYouAdapter);

            forYouList.setOnItemClickListener(new AdapterView.OnItemClickListener() {
                @Override
                public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                    Intent intent = new Intent(ChannelActivity.this, VideoActivity.class);
                    intent.putExtra("ID", forYouVideos.get(position).id);
                    startActivity(intent);
                }
            });
        }

        tabHost.addTab(tabHost.newTabSpec("videos").setIndicator(getString(R.string.videos)).setContent(R.id.videos));

        sortingSpinner = (Spinner) findViewById(R.id.sorting_spinner);
        if (OrcaApp.SDK < 11 && sortingSpinner != null) {
            sortingSpinner.setVisibility(View.GONE);
        } else {
            ArrayAdapter<String> spinnerAdapter = new ArrayAdapter<String>(context,
                    android.R.layout.simple_spinner_item,
                    new String[] {
                            context.getString(R.string.latest),
                            context.getString(R.string.popular)
                    });
            spinnerAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
            sortingSpinner.setAdapter(spinnerAdapter);
            sortingSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
                @Override
                public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                    if (currentSort != position) {
                        currentSort = position;
                        new LoadVideosTask().execute(channelId);
                    }
                }

                @Override
                public void onNothingSelected(AdapterView<?> parent) {}
            });
        }

        tabHost.setOnTabChangedListener(new TabHost.OnTabChangeListener() {
            @Override
            public void onTabChanged(String tabId) {
                if ("videos".equals(tabId)) {
                    if (currentSort == 0 && hasLatestFallback && latestVideos != null) {
                        displayVideos(latestVideos);
                    } else {
                        if (currentSort == 0 && latestVideos != null) {
                            displayVideos(latestVideos);
                        } else if (currentSort == 1 && popularVideos != null) {
                            displayVideos(popularVideos);
                        } else {
                            new LoadVideosTask().execute(channelId);
                        }
                    }
                }
            }
        });

        if (!hasForYou) {
            tabHost.setCurrentTabByTag("videos");
            if (hasLatestFallback && latestVideos != null && currentSort == 0) {
                displayVideos(latestVideos);
            } else {
                new LoadVideosTask().execute(channelId);
            }
        }

        if (OrcaApp.SDK < 11) {
            int height = (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 33f, getResources().getDisplayMetrics());
            TabWidget widget = tabHost.getTabWidget();
            for (int i = 0; i < widget.getChildCount(); i++) {
                View child = widget.getChildAt(i);
                if (child != null && child.getLayoutParams() != null) {
                    child.getLayoutParams().height = height;
                }
            }
        }
    }

    private void displayVideos(final List<VideoInfo> fetchedVideos) {
        findViewById(R.id.videos_loading).setVisibility(View.GONE);
        TextView noVideosView = (TextView) findViewById(R.id.no_videos);
        videosList = (AbsListView) findViewById(R.id.videos_list);
        videosList.setVisibility(View.VISIBLE);
        if (noVideosView != null) {
            if (fetchedVideos == null || fetchedVideos.isEmpty()) {
                noVideosView.setVisibility(View.VISIBLE);
            } else {
                noVideosView.setVisibility(View.GONE);
            }
        }
        if (fetchedVideos != null) {
            int layout = videosList instanceof GridView
                    ? R.layout.item_video_noicon
                    : R.layout.item_video_compact;
            videosAdapter = new VideoAdapter(context, layout, fetchedVideos, true);
            setAdapterForView(videosList, videosAdapter);
            videosList.setOnItemClickListener(new AdapterView.OnItemClickListener() {
                @Override
                public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                    if (position >= 0 && position < fetchedVideos.size()) {
                        Intent intent = new Intent(ChannelActivity.this, VideoActivity.class);
                        intent.putExtra("ID", fetchedVideos.get(position).id);
                        startActivity(intent);
                    }
                }
            });
            videosList.setOnScrollListener(new AbsListView.OnScrollListener() {
                @Override
                public void onScrollStateChanged(AbsListView view, int scrollState) {}

                @Override
                public void onScroll(AbsListView view, int firstVisibleItem, int visibleItemCount, int totalItemCount) {
                    FeedPaginator paginator = activePaginator();
                    if (paginator.shouldLoadMore(firstVisibleItem, visibleItemCount, totalItemCount, 3)) {
                        paginator.setLoading(true);
                        updateVideosFooter(R.string.channel_loading_more, true);
                        new LoadMoreChannelVideosTask(currentSort, paginator.getNextPageToken()).execute(channelId);
                    }
                }
            });
        }
        FeedPaginator paginator = activePaginator();
        if (!paginator.hasMore() && fetchedVideos != null && !fetchedVideos.isEmpty()) {
            updateVideosFooter(R.string.channel_end_of_videos, true);
        } else {
            updateVideosFooter(0, false);
        }
    }

    private void updateVideosFooter(int textRes, boolean visible) {
        if (videosFooter == null) return;
        if (visible && textRes != 0) {
            videosFooter.setText(textRes);
            videosFooter.setVisibility(View.VISIBLE);
        } else {
            videosFooter.setVisibility(View.GONE);
        }
    }

    @Override
    protected void onStop() {
        super.onStop();
        if (forYouList != null && forYouAdapter != null) {
            for (int i = 0; i < forYouList.getChildCount(); i++) {
                forYouAdapter.resetImageView(forYouList.getChildAt(i));
            }
        }
        if (videosList != null && videosAdapter != null) {
            for (int i = 0; i < videosList.getChildCount(); i++) {
                videosAdapter.resetImageView(videosList.getChildAt(i));
            }
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (forYouAdapter != null) {
            forYouAdapter.notifyDataSetChanged();
        }
        if (videosAdapter != null) {
            videosAdapter.notifyDataSetChanged();
        }
        if (channel != null && banner != null) {
            ImageLoader.loadImage(channel.banner, banner, true);
        }
    }

    @Override
    public void onLowMemory() {
        super.onLowMemory();
        ImageLoader.clearCache();
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        if (OrcaApp.SDK < 11) {
            getMenuInflater().inflate(R.menu.menu_channel, menu);
            return true;
        }
        return false;
    }

    @Override
    public boolean onPrepareOptionsMenu(Menu menu) {
        if (OrcaApp.SDK < 11) {
            MenuItem latestItem = menu.findItem(R.id.action_sort_latest);
            MenuItem popularItem = menu.findItem(R.id.action_sort_popular);
            if (latestItem != null) {
                latestItem.setVisible(currentSort != 0);
            }
            if (popularItem != null) {
                popularItem.setVisible(currentSort != 1);
            }
        }
        return super.onPrepareOptionsMenu(menu);
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (OrcaApp.SDK < 11) {
            if (item.getItemId() == R.id.action_sort_latest) {
                if (currentSort != 0) {
                    currentSort = 0;
                    new LoadVideosTask().execute(channelId);
                }
                return true;
            } else if (item.getItemId() == R.id.action_sort_popular) {
                if (currentSort != 1) {
                    currentSort = 1;
                    new LoadVideosTask().execute(channelId);
                }
                return true;
            }
        }
        return super.onOptionsItemSelected(item);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        isDestroyedFlag = true;
        if (isFinishing()) {
            ImageLoader.clearCache();
        }
        if (banner != null) {
            banner.setImageDrawable(null);
        }
    }

    private class LoadChannelTask extends LegacyTask<String, Void, Channel> {
        private boolean contentUnavailable;

        @Override
        protected Channel doInBackground(String... strings) {
            try {
                if (isCancelled()) return null;
                api = Manager.getInstance().getMetadata();
                channelApi = Manager.getInstance().getChannelApi();
                return api.getChannel(strings[0]);
            } catch (ContentUnavailableException e) {
                e.printStackTrace();
                contentUnavailable = true;
                return null;
            } catch (Exception e) {
                e.printStackTrace();
                return null;
            }
        }

        @Override
        protected void onPostExecute(final Channel fetched) {
            if (isCancelled() || isDestroyedFlag) return;
            if (fetched == null) {
                findViewById(R.id.loading).setVisibility(View.GONE);
                if (errorLayout != null) {
                    errorLayout.setVisibility(View.VISIBLE);
                }
                if (errorText != null) {
                    errorText.setText(contentUnavailable ? R.string.content_unavailable : R.string.channel_load_error);
                }
                return;
            }
            if (errorLayout != null) errorLayout.setVisibility(View.GONE);
            channel = fetched;
            channelId = channel.id;
            refreshSubscribeButtonState();

            ((TextView) findViewById(R.id.title)).setText(channel.title);
            TextView subscribersView = (TextView) findViewById(R.id.subscribers);
            if (channel.subscriberCount < 1) {
                subscribersView.setVisibility(View.GONE);
            } else {
                subscribersView.setVisibility(View.VISIBLE);
                subscribersView.setText(getString(R.string.subscribers, Utils.formatNumber(context, channel.subscriberCount)));
            }
            ((TextView) findViewById(R.id.description)).setText(channel.description);
            ImageLoader.loadImage(channel.thumbnail, ((ImageView) findViewById(R.id.thumbnail)), false);
            ImageLoader.loadImage(channel.banner, banner, false);

            // Immediately make the channel metadata and banner visible as requested
            channelLayout.setVisibility(View.VISIBLE);
            if (banner != null) {
                banner.setVisibility(View.VISIBLE);
            }

            if (channel.videos != null && !channel.videos.isEmpty()) {
                forYouVideos = channel.videos;
                findViewById(R.id.loading).setVisibility(View.GONE);
                setupTabs(true, false);
                if (tabHost != null) {
                    tabHost.setVisibility(View.VISIBLE);
                }
            } else {
                new LoadChannelVideosFallbackTask().execute(channelId, channel.title);
            }
        }
    }

    private class LoadChannelVideosFallbackTask extends LegacyTask<String, Void, Integer> {
        @Override
        protected void onPreExecute() {
            findViewById(R.id.loading).setVisibility(View.VISIBLE);
            // Kept visible so metadata and banner do not disappear when fetching videos
            channelLayout.setVisibility(View.VISIBLE);
            if (banner != null) {
                banner.setVisibility(View.VISIBLE);
            }
            if (tabHost != null) {
                tabHost.setVisibility(View.GONE);
            }
        }

        @Override
        protected Integer doInBackground(String... strings) {
            String id = strings[0];
            String title = strings[1];

            List<VideoInfo> videos = null;
            try {
                videos = api.getChannelVideos(id, 0);
            } catch (Exception e) {
                metadataGetVideosFailed = true;
            }

            if (videos != null && !videos.isEmpty()) {
                latestVideos = videos;
                metadataGetVideosFailed = false;
                return 0;
            }

            metadataGetVideosFailed = true;
            try {
                List<VideoInfo> searchResults = api.search(title);
                List<VideoInfo> filtered = new ArrayList<VideoInfo>();
                for (int i = 0; i < searchResults.size(); i++) {
                    VideoInfo video = searchResults.get(i);
                    if (id.equals(video.channelId)) {
                        filtered.add(video);
                    }
                }
                if (!filtered.isEmpty()) {
                    forYouVideos = filtered;
                    return 1;
                }
            } catch (Exception e) {
                e.printStackTrace();
            }

            return 2;
        }

        @Override
        protected void onPostExecute(Integer result) {
            if (isCancelled() || isDestroyedFlag) return;
            findViewById(R.id.loading).setVisibility(View.GONE);
            channelLayout.setVisibility(View.VISIBLE);

            if (result == 0) {
                setupTabs(false, true);
            } else if (result == 1) {
                setupTabs(true, false);
            } else {
                setupTabs(false, false);
            }

            if (tabHost != null) {
                tabHost.setVisibility(View.VISIBLE);
            }
        }
    }

    private class LoadVideosTask extends LegacyTask<String, Void, PagedResult<VideoInfo>> {
        @Override
        protected void onPreExecute() {
            findViewById(R.id.videos_loading).setVisibility(View.VISIBLE);
            AbsListView vList = (AbsListView) findViewById(R.id.videos_list);
            if (vList != null) {
                vList.setVisibility(View.GONE);
            }
            View noVideosView = findViewById(R.id.no_videos);
            if (noVideosView != null) {
                noVideosView.setVisibility(View.GONE);
            }
            updateVideosFooter(0, false);
        }

        @Override
        protected PagedResult<VideoInfo> doInBackground(String... strings) {
            String id = strings[0];
            PagedResult<VideoInfo> result = null;

            if (!metadataGetVideosFailed) {
                try {
                    result = api.getChannelVideosPage(id, currentSort, "");
                } catch (Exception e) {
                    metadataGetVideosFailed = true;
                }
                if (result == null || result.items.isEmpty()) {
                    metadataGetVideosFailed = true;
                }
            }

            if (metadataGetVideosFailed) {
                try {
                    result = channelApi.getChannelVideosPage(id, currentSort, "");
                } catch (Exception e) {
                    e.printStackTrace();
                }
            }

            return result != null ? result : PagedResult.<VideoInfo>empty();
        }

        @Override
        protected void onPostExecute(final PagedResult<VideoInfo> page) {
            if (isCancelled() || isDestroyedFlag) return;
            FeedPaginator paginator = activePaginator();
            paginator.reset();
            paginator.appendPage(page.items, 1, page.nextPageToken, page.hasMore);
            List<VideoInfo> list = new ArrayList<VideoInfo>(paginator.getItems());

            if (currentSort == 0) {
                latestVideos = list;
            } else {
                popularVideos = list;
            }

            displayVideos(list);
        }
    }

    private class LoadMoreChannelVideosTask extends LegacyTask<String, Void, PagedResult<VideoInfo>> {
        private final int sortMode;
        private final String pageToken;

        LoadMoreChannelVideosTask(int sortMode, String pageToken) {
            this.sortMode = sortMode;
            this.pageToken = pageToken;
        }

        @Override
        protected PagedResult<VideoInfo> doInBackground(String... strings) {
            String id = strings[0];
            try {
                if (!metadataGetVideosFailed && api != null) {
                    return api.getChannelVideosPage(id, sortMode, pageToken);
                }
                if (channelApi != null) {
                    return channelApi.getChannelVideosPage(id, sortMode, pageToken);
                }
            } catch (Exception e) {
                e.printStackTrace();
            }
            return PagedResult.empty();
        }

        @Override
        protected void onPostExecute(PagedResult<VideoInfo> page) {
            if (isCancelled() || isDestroyedFlag) return;
            FeedPaginator paginator = sortMode == 1 ? popularPaginator : latestPaginator;
            int added = paginator.appendPage(page.items, paginator.getCurrentPage() + 1, page.nextPageToken, page.hasMore);
            if (sortMode == currentSort) {
                List<VideoInfo> target = sortMode == 1 ? popularVideos : latestVideos;
                if (target != null && added > 0) {
                    target.clear();
                    target.addAll(paginator.getItems());
                    if (videosAdapter != null) {
                        videosAdapter.notifyDataSetChanged();
                    }
                }
                if (!paginator.hasMore()) {
                    updateVideosFooter(R.string.channel_end_of_videos, true);
                } else {
                    updateVideosFooter(0, false);
                }
            }
        }
    }
}
