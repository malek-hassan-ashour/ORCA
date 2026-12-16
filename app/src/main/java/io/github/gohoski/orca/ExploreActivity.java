/*
 * ORCA — Android Video Client (based on notPipe)
 * Copyright © 2026 Malek Hassan Ashour. Licensed under GPL-3.0-only.
 * SPDX-License-Identifier: GPL-3.0-only
 */
package io.github.gohoski.orca;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Typeface;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.Button;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import io.github.gohoski.orca.api.Manager;
import io.github.gohoski.orca.api.Metadata;
import io.github.gohoski.orca.api.RegionalMetadata;
import io.github.gohoski.orca.data.RegionalPreferences;
import io.github.gohoski.orca.data.VideoInfo;
import io.github.gohoski.orca.discovery.DiscoveryRepository;
import io.github.gohoski.orca.region.RegionDetector;
import io.github.gohoski.orca.ui.CountryPickerDialog;
import io.github.gohoski.orca.ui.VideoAdapter;
import io.github.gohoski.orca.util.CountryUtils;
import io.github.gohoski.orca.util.ImageLoader;
import io.github.gohoski.orca.util.LocaleHelper;

/**
 * Dedicated Regional & Category Discovery screen for ORCA.
 */
public class ExploreActivity extends Activity {
    private static final String STATE_COUNTRY = "explore_country";
    private static final String STATE_CATEGORY = "explore_category";
    private static final String STATE_SORT = "explore_sort";

    private static final String[] CATEGORY_KEYS = new String[] {
            "local_trending",
            "global_trending",
            RegionalMetadata.CATEGORY_MUSIC,
            RegionalMetadata.CATEGORY_GAMING,
            RegionalMetadata.CATEGORY_MOVIES,
            "tech"
    };

    private static final int[] CATEGORY_LABELS = new int[] {
            R.string.cat_trending_local,
            R.string.cat_trending_global,
            R.string.cat_music,
            R.string.cat_gaming,
            R.string.cat_movies,
            R.string.cat_tech
    };

    private static final String[] SORT_KEYS = new String[] {
            RegionalMetadata.SORT_TRENDING,
            RegionalMetadata.SORT_NEWEST,
            RegionalMetadata.SORT_MOST_VIEWED
    };

    private static final int[] SORT_LABELS = new int[] {
            R.string.sort_trending,
            R.string.sort_newest,
            R.string.sort_most_viewed
    };

    private TextView regionText;
    private TextView sourceLabel;
    private LinearLayout categoryChipsContainer;
    private LinearLayout sortChipsContainer;
    private HorizontalScrollView sortScroll;
    private ListView listView;
    private ProgressBar loadingView;
    private View errorPanel;
    private TextView emptyView;

    private VideoAdapter adapter;
    private final List<VideoInfo> videos = new ArrayList<VideoInfo>();
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private volatile boolean isDestroyedFlag = false;
    private int loadRequestToken = 0;

    private String activeCountryCode;
    private String activeCategory = CATEGORY_KEYS[0];
    private String activeSort = SORT_KEYS[0];
    private String appliedLanguage;

    @Override
    protected void attachBaseContext(Context newBase) {
        super.attachBaseContext(LocaleHelper.wrapContext(newBase));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        appliedLanguage = LocaleHelper.getSelectedLanguage(this);
        LocaleHelper.applyWindowLayoutDirection(this);
        setContentView(R.layout.activity_explore);

        RegionalPreferences prefs = RegionDetector.getActivePreferences();
        activeCountryCode = prefs.userCountry;
        if (savedInstanceState != null) {
            activeCountryCode = savedInstanceState.getString(STATE_COUNTRY, activeCountryCode);
            activeCategory = savedInstanceState.getString(STATE_CATEGORY, CATEGORY_KEYS[0]);
            activeSort = savedInstanceState.getString(STATE_SORT, SORT_KEYS[0]);
        }

        bindViews();
        buildCategoryChips();
        buildSortChips();
        updateRegionPill();
        updateSortVisibility();
        loadExploreFeed(false);
    }

    @Override
    protected void onResume() {
        super.onResume();
        String currentLang = LocaleHelper.getSelectedLanguage(this);
        if (appliedLanguage != null && !appliedLanguage.equals(currentLang)) {
            recreate();
            return;
        }
        RegionalPreferences prefs = RegionDetector.getActivePreferences();
        if (prefs.userCountry != null && !prefs.userCountry.equalsIgnoreCase(activeCountryCode)) {
            activeCountryCode = prefs.userCountry;
            updateRegionPill();
            loadExploreFeed(false);
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putString(STATE_COUNTRY, activeCountryCode);
        outState.putString(STATE_CATEGORY, activeCategory);
        outState.putString(STATE_SORT, activeSort);
    }

    @Override
    protected void onDestroy() {
        isDestroyedFlag = true;
        executor.shutdownNow();
        ImageLoader.cancelAllLoads();
        super.onDestroy();
    }

    private void bindViews() {
        regionText = (TextView) findViewById(R.id.explore_region_text);
        sourceLabel = (TextView) findViewById(R.id.explore_source_label);
        categoryChipsContainer = (LinearLayout) findViewById(R.id.explore_category_chips);
        sortChipsContainer = (LinearLayout) findViewById(R.id.explore_sort_chips);
        sortScroll = (HorizontalScrollView) findViewById(R.id.explore_sort_scroll);
        listView = (ListView) findViewById(R.id.explore_list);
        loadingView = (ProgressBar) findViewById(R.id.explore_loading);
        errorPanel = findViewById(R.id.explore_error_panel);
        emptyView = (TextView) findViewById(R.id.explore_empty);

        View backBtn = findViewById(R.id.btn_explore_back);
        if (backBtn != null) {
            backBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    finish();
                }
            });
        }

        View refreshBtn = findViewById(R.id.btn_explore_refresh);
        if (refreshBtn != null) {
            refreshBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    loadExploreFeed(true);
                }
            });
        }

        View regionPill = findViewById(R.id.explore_region_pill);
        if (regionPill != null) {
            regionPill.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    CountryPickerDialog.show(ExploreActivity.this, activeCountryCode,
                            new CountryPickerDialog.OnCountrySelectedListener() {
                                @Override
                                public void onCountrySelected(CountryUtils.CountryItem item) {
                                    RegionalPreferences updated = RegionDetector.setManualCountry(item.code);
                                    activeCountryCode = updated.userCountry;
                                    updateRegionPill();
                                    Toast.makeText(
                                            ExploreActivity.this,
                                            getString(R.string.region_manual_saved, updated.countryName, updated.userCountry),
                                            Toast.LENGTH_SHORT
                                    ).show();
                                    loadExploreFeed(true);
                                }
                            });
                }
            });
        }

        Button retryBtn = (Button) findViewById(R.id.btn_explore_retry);
        if (retryBtn != null) {
            retryBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    loadExploreFeed(true);
                }
            });
        }

        adapter = new VideoAdapter(this, R.layout.item_video, videos);
        listView.setAdapter(adapter);
        listView.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                Object item = parent.getItemAtPosition(position);
                if (item instanceof VideoInfo) {
                    Intent intent = new Intent(ExploreActivity.this, VideoActivity.class);
                    intent.putExtra("ID", ((VideoInfo) item).id);
                    startActivity(intent);
                }
            }
        });
    }

    private void updateRegionPill() {
        String name = CountryUtils.getLocalizedCountryName(activeCountryCode);
        if (regionText != null) {
            regionText.setText(getString(R.string.region_badge_format, name, activeCountryCode));
        }
    }

    private void buildCategoryChips() {
        if (categoryChipsContainer == null) return;
        categoryChipsContainer.removeAllViews();

        int padH = dp(16);
        int padV = dp(8);
        int marginEnd = dp(8);

        for (int i = 0; i < CATEGORY_KEYS.length; i++) {
            final String key = CATEGORY_KEYS[i];
            TextView chip = new TextView(this);
            chip.setText(CATEGORY_LABELS[i]);
            chip.setTag(key);
            chip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
            chip.setPadding(padH, padV, padH, padV);
            chip.setMinHeight(dp(40));
            chip.setGravity(android.view.Gravity.CENTER);
            chip.setClickable(true);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.setMarginEnd(marginEnd);
            chip.setLayoutParams(lp);
            chip.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (!key.equals(activeCategory)) {
                        activeCategory = key;
                        if ("global_trending".equals(activeCategory)) {
                            activeSort = SORT_KEYS[0];
                            refreshChipSelection(sortChipsContainer, activeSort);
                        }
                        refreshChipSelection(categoryChipsContainer, activeCategory);
                        updateSortVisibility();
                        loadExploreFeed(false);
                    }
                }
            });
            categoryChipsContainer.addView(chip);
        }
        refreshChipSelection(categoryChipsContainer, activeCategory);
    }

    private void buildSortChips() {
        if (sortChipsContainer == null) return;
        sortChipsContainer.removeAllViews();

        int padH = dp(14);
        int padV = dp(7);
        int marginEnd = dp(8);

        for (int i = 0; i < SORT_KEYS.length; i++) {
            final String key = SORT_KEYS[i];
            TextView chip = new TextView(this);
            chip.setText(SORT_LABELS[i]);
            chip.setTag(key);
            chip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
            chip.setPadding(padH, padV, padH, padV);
            chip.setMinHeight(dp(38));
            chip.setGravity(android.view.Gravity.CENTER);
            chip.setClickable(true);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.setMarginEnd(marginEnd);
            chip.setLayoutParams(lp);
            chip.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (!key.equals(activeSort)) {
                        activeSort = key;
                        refreshChipSelection(sortChipsContainer, activeSort);
                        loadExploreFeed(false);
                    }
                }
            });
            sortChipsContainer.addView(chip);
        }
        refreshChipSelection(sortChipsContainer, activeSort);
    }

    private void refreshChipSelection(LinearLayout container, String selectedKey) {
        if (container == null) return;
        int selectedText = getResources().getColor(R.color.orca_on_accent);
        int normalText = getResources().getColor(R.color.orca_text_secondary);
        for (int i = 0; i < container.getChildCount(); i++) {
            View child = container.getChildAt(i);
            if (child instanceof TextView) {
                TextView tv = (TextView) child;
                boolean selected = selectedKey != null && selectedKey.equals(tv.getTag());
                tv.setBackgroundResource(selected ? R.drawable.bg_chip_selected : R.drawable.bg_chip_unselected);
                tv.setTextColor(selected ? selectedText : normalText);
                tv.setTypeface(null, selected ? Typeface.BOLD : Typeface.NORMAL);
            }
        }
    }

    private void updateSortVisibility() {
        if (sortScroll != null) {
            boolean showSort = !"global_trending".equals(activeCategory);
            sortScroll.setVisibility(showSort ? View.VISIBLE : View.GONE);
        }
    }

    private void loadExploreFeed(final boolean forceRefresh) {
        final int requestToken = ++loadRequestToken;
        final String countrySnapshot = activeCountryCode;
        final String categorySnapshot = activeCategory;
        final String sortSnapshot = activeSort;

        loadingView.setVisibility(View.VISIBLE);
        errorPanel.setVisibility(View.GONE);
        emptyView.setVisibility(View.GONE);

        executor.execute(new Runnable() {
            @Override
            public void run() {
                Metadata fallbackMeta = null;
                try {
                    fallbackMeta = Manager.getInstance().getMetadata();
                } catch (Exception ignored) {}

                DiscoveryRepository.DiscoveryFeedResult result = null;
                Exception error = null;
                try {
                    result = DiscoveryRepository.loadExploreFeed(
                            countrySnapshot,
                            categorySnapshot,
                            sortSnapshot,
                            forceRefresh,
                            fallbackMeta);
                } catch (Exception e) {
                    error = e;
                }

                final DiscoveryRepository.DiscoveryFeedResult finalResult = result;
                final Exception finalError = error;

                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (isDestroyedFlag || requestToken != loadRequestToken) return;
                        loadingView.setVisibility(View.GONE);
                        if (finalError != null && (finalResult == null || finalResult.videos.isEmpty())) {
                            videos.clear();
                            adapter.notifyDataSetChanged();
                            errorPanel.setVisibility(View.VISIBLE);
                            emptyView.setVisibility(View.GONE);
                            return;
                        }
                        if (finalResult == null || finalResult.videos.isEmpty()) {
                            videos.clear();
                            adapter.notifyDataSetChanged();
                            errorPanel.setVisibility(View.GONE);
                            emptyView.setVisibility(View.VISIBLE);
                            return;
                        }

                        videos.clear();
                        videos.addAll(finalResult.videos);
                        adapter.notifyDataSetChanged();
                        listView.setSelection(0);
                        errorPanel.setVisibility(View.GONE);
                        emptyView.setVisibility(View.GONE);

                        if (sourceLabel != null) {
                            sourceLabel.setText(finalResult.usedGlobalFallback && !finalResult.usedRegionalFeed
                                    ? R.string.explore_source_global_fallback
                                    : R.string.explore_source_regional);
                        }
                    }
                });
            }
        });
    }

    private int dp(int value) {
        return (int) TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, value, getResources().getDisplayMetrics());
    }
}
