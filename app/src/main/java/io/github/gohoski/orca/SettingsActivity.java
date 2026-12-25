/*
 * ORCA — Android Video Client (based on notPipe)
 * Copyright © 2026 Malek Hassan Ashour. Licensed under GPL-3.0-only.
 * SPDX-License-Identifier: GPL-3.0-only
 *
 * Categorized Settings architecture by ORCA; preserves notPipe backend configuration model.
 */
package io.github.gohoski.orca;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.AdapterView;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;
import android.widget.ViewAnimator;

import java.io.File;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import io.github.gohoski.orca.api.Manager;
import io.github.gohoski.orca.auth.AuthManager;
import io.github.gohoski.orca.config.Config;
import io.github.gohoski.orca.config.ConfigManager;
import io.github.gohoski.orca.data.Account;
import io.github.gohoski.orca.data.RegionalPreferences;
import io.github.gohoski.orca.db.OrcaDatabaseManager;
import io.github.gohoski.orca.http.HttpClient;
import io.github.gohoski.orca.region.RegionDetector;
import io.github.gohoski.orca.ui.CountryPickerDialog;
import io.github.gohoski.orca.ui.InstanceSection;
import io.github.gohoski.orca.ui.Loading;
import io.github.gohoski.orca.util.CountryUtils;
import io.github.gohoski.orca.util.InstancesUpdater;
import io.github.gohoski.orca.util.LegacyTask;
import io.github.gohoski.orca.util.LocaleHelper;

/**
 * Categorized Settings hub and detail pages for ORCA.
 * Organizes General, Region & Discovery, ORCA Shorts, Playback, Downloads,
 * Network & Services, Privacy & Security, Storage, and About ORCA into dedicated views
 * while preserving all Config / ConfigManager preference keys.
 */
public class SettingsActivity extends Activity implements InstancesUpdater.OnInstancesUpdatedListener {
    public static final String EXTRA_START_PAGE = "start_page";
    public static final int PAGE_HUB = 0;
    public static final int PAGE_GENERAL = 1;
    public static final int PAGE_PLAYBACK = 2;
    public static final int PAGE_DOWNLOADS = 3;
    public static final int PAGE_NETWORK = 4;
    public static final int PAGE_PRIVACY = 5;
    public static final int PAGE_STORAGE = 6;
    public static final int PAGE_ABOUT = 7;
    public static final int PAGE_REGION = 8;
    public static final int PAGE_SHORTS = 9;
    public static final int PAGE_INTELLIGENCE = 10;

    private static final String STATE_PAGE = "settings_current_page";
    private static final String STATE_INITIAL_LANG = "settings_initial_language";

    private ViewAnimator viewAnimator;
    private TextView topTitleView;
    private int currentPage = PAGE_HUB;

    // General
    private Spinner languageSpinner;
    private CheckBox fullscreenRotateChk;
    private EditText shortLengthEdit;
    private CheckBox hideShortsRecChk;
    private CheckBox hideShortsSubsChk;

    // Playback
    private Spinner playerSpinner;
    private CheckBox streamPlaybackChk;
    private CheckBox asyncUriChk;
    private Spinner qualitySpinner;
    private CheckBox convertVideosChk;
    private LinearLayout convertLayout;
    private Spinner codecSpinner;

    // Downloads
    private EditText downloadFolderEdit;
    private Button browseDownloadsBtn;

    // Network & Services
    private CheckBox updateInstancesChk;
    private LinearLayout updateInstancesLayout;
    private EditText instancesUrlEdit;
    private Spinner updateFreqSpinner;
    private Button updateBtn;
    private Button testServersBtn;
    private Button resetServersBtn;
    private Button showInstancesButton;
    private LinearLayout apiInstancesContainer;
    private InstanceSection invidiousSection;
    private InstanceSection ytApiLegacySection;
    private InstanceSection yt2009Section;
    private InstanceSection pipedSection;
    private InstanceSection typetypeSection;

    // Privacy & Security
    private TextView privacyAccountStatus;
    private Button privacyAccountActionBtn;

    // Storage
    private TextView storageCacheSizeText;
    private TextView storageDownloadsSizeText;
    private CheckBox autoClearCacheChk;
    private Button clearCacheButton;

    // About
    private Button aboutFullNoticesBtn;

    // Region & Discovery
    private TextView regionCurrentCountryValue;
    private TextView regionDetectionSourceValue;
    private Button regionChangeCountryBtn;
    private Button regionRetryDetectBtn;
    private CheckBox regionAutoDetectChk;
    private CheckBox regionEnableRegionalChk;
    private CheckBox regionEnableGlobalChk;
    private Button regionClearCacheBtn;

    // ORCA Shorts
    private CheckBox shortsEnableChk;
    private CheckBox shortsAutoplayChk;
    private CheckBox shortsPreloadChk;
    private CheckBox shortsDataSaverChk;

    // Intelligence & Recommendations (v1.3.0)
    private TextView intelStatsText;
    private CheckBox intelPersonalizedChk;
    private CheckBox intelBehaviorChk;
    private Button intelExcludedChannelsBtn;
    private Button intelClearHistoryBtn;
    private Button intelResetProfileBtn;

    private ConfigManager configManager;
    private Config config;
    private Context context;

    private String initialLanguage;
    private boolean initializingUi;

    @Override
    protected void attachBaseContext(Context newBase) {
        super.attachBaseContext(LocaleHelper.wrapContext(newBase));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        LocaleHelper.applyWindowLayoutDirection(this);
        setContentView(R.layout.activity_settings);

        context = this;
        configManager = ConfigManager.getInstance();
        config = configManager.getConfig();

        if (savedInstanceState != null) {
            currentPage = savedInstanceState.getInt(STATE_PAGE, PAGE_HUB);
            initialLanguage = savedInstanceState.getString(STATE_INITIAL_LANG);
        } else if (getIntent() != null && getIntent().hasExtra(EXTRA_START_PAGE)) {
            currentPage = getIntent().getIntExtra(EXTRA_START_PAGE, PAGE_HUB);
        }
        if (initialLanguage == null) {
            initialLanguage = LocaleHelper.normalizeLanguage(config.getLanguage());
        }

        bindViews();
        bindHubNavigation();
        populateFromConfig();
        bindControlListeners();
        refreshStorageStats();
        refreshPrivacyStatus();
        refreshRegionStatus();
        showPage(currentPage, false);
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshStorageStats();
        refreshPrivacyStatus();
        refreshRegionStatus();
    }

    @Override
    protected void onPause() {
        saveSettings();
        super.onPause();
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putInt(STATE_PAGE, currentPage);
        outState.putString(STATE_INITIAL_LANG, initialLanguage);
    }

    @Override
    public void onBackPressed() {
        handleBackNavigation();
    }

    private void bindViews() {
        viewAnimator = (ViewAnimator) findViewById(R.id.settings_view_animator);
        topTitleView = (TextView) findViewById(R.id.settings_top_title);

        View settingsBack = findViewById(R.id.btn_settings_back);
        if (settingsBack != null) {
            settingsBack.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    handleBackNavigation();
                }
            });
        }

        // General
        languageSpinner = (Spinner) findViewById(R.id.language_spinner);
        fullscreenRotateChk = (CheckBox) findViewById(R.id.fullscreen_rotate_chk);
        shortLengthEdit = (EditText) findViewById(R.id.short_length_edit);
        hideShortsRecChk = (CheckBox) findViewById(R.id.hide_shorts_rec_chk);
        hideShortsSubsChk = (CheckBox) findViewById(R.id.hide_shorts_subs_chk);

        // Playback
        playerSpinner = (Spinner) findViewById(R.id.player_spinner);
        streamPlaybackChk = (CheckBox) findViewById(R.id.stream_playback_chk);
        asyncUriChk = (CheckBox) findViewById(R.id.async_uri_chk);
        qualitySpinner = (Spinner) findViewById(R.id.quality_spinner);
        convertVideosChk = (CheckBox) findViewById(R.id.convert_chk);
        convertLayout = (LinearLayout) findViewById(R.id.codec_layout);
        codecSpinner = (Spinner) findViewById(R.id.codec_spinner);

        // Downloads
        downloadFolderEdit = (EditText) findViewById(R.id.download_folder_edit);
        browseDownloadsBtn = (Button) findViewById(R.id.btn_browse_downloads);

        // Network & Services
        updateInstancesChk = (CheckBox) findViewById(R.id.update_chk);
        updateInstancesLayout = (LinearLayout) findViewById(R.id.update_instances);
        instancesUrlEdit = (EditText) findViewById(R.id.instances_url);
        updateFreqSpinner = (Spinner) findViewById(R.id.update_spinner);
        updateBtn = (Button) findViewById(R.id.update_btn);
        testServersBtn = (Button) findViewById(R.id.test_servers_btn);
        resetServersBtn = (Button) findViewById(R.id.reset_servers_btn);
        showInstancesButton = (Button) findViewById(R.id.show_instances_btn);
        apiInstancesContainer = (LinearLayout) findViewById(R.id.apiInstancesContainer);

        // Privacy & Security
        privacyAccountStatus = (TextView) findViewById(R.id.privacy_account_status);
        privacyAccountActionBtn = (Button) findViewById(R.id.btn_privacy_account_action);

        // Storage
        storageCacheSizeText = (TextView) findViewById(R.id.storage_cache_size);
        storageDownloadsSizeText = (TextView) findViewById(R.id.storage_downloads_size);
        autoClearCacheChk = (CheckBox) findViewById(R.id.auto_clear_cache_chk);
        clearCacheButton = (Button) findViewById(R.id.clear_cache_btn);

        // About
        aboutFullNoticesBtn = (Button) findViewById(R.id.btn_about_full_notices);

        // Region & Discovery
        regionCurrentCountryValue = (TextView) findViewById(R.id.region_current_country_value);
        regionDetectionSourceValue = (TextView) findViewById(R.id.region_detection_source_value);
        regionChangeCountryBtn = (Button) findViewById(R.id.btn_region_change_country);
        regionRetryDetectBtn = (Button) findViewById(R.id.btn_region_retry_detect);
        regionAutoDetectChk = (CheckBox) findViewById(R.id.region_auto_detect_chk);
        regionEnableRegionalChk = (CheckBox) findViewById(R.id.region_enable_regional_chk);
        regionEnableGlobalChk = (CheckBox) findViewById(R.id.region_enable_global_chk);
        regionClearCacheBtn = (Button) findViewById(R.id.btn_region_clear_cache);

        // ORCA Shorts
        shortsEnableChk = (CheckBox) findViewById(R.id.shorts_enable_chk);
        shortsAutoplayChk = (CheckBox) findViewById(R.id.shorts_autoplay_chk);
        shortsPreloadChk = (CheckBox) findViewById(R.id.shorts_preload_chk);
        shortsDataSaverChk = (CheckBox) findViewById(R.id.shorts_data_saver_chk);

        // Intelligence & Recommendations
        intelStatsText = (TextView) findViewById(R.id.intel_stats_text);
        intelPersonalizedChk = (CheckBox) findViewById(R.id.intel_personalized_chk);
        intelBehaviorChk = (CheckBox) findViewById(R.id.intel_behavior_chk);
        intelExcludedChannelsBtn = (Button) findViewById(R.id.btn_intel_excluded_channels);
        intelClearHistoryBtn = (Button) findViewById(R.id.btn_intel_clear_history);
        intelResetProfileBtn = (Button) findViewById(R.id.btn_intel_reset_profile);
    }

    private void bindHubNavigation() {
        setCategoryClick(R.id.cat_general, PAGE_GENERAL);
        setCategoryClick(R.id.cat_intelligence, PAGE_INTELLIGENCE);
        setCategoryClick(R.id.cat_region, PAGE_REGION);
        setCategoryClick(R.id.cat_shorts, PAGE_SHORTS);
        setCategoryClick(R.id.cat_playback, PAGE_PLAYBACK);
        setCategoryClick(R.id.cat_downloads, PAGE_DOWNLOADS);
        setCategoryClick(R.id.cat_network, PAGE_NETWORK);
        setCategoryClick(R.id.cat_privacy, PAGE_PRIVACY);
        setCategoryClick(R.id.cat_storage, PAGE_STORAGE);
        setCategoryClick(R.id.cat_about, PAGE_ABOUT);
    }

    private void setCategoryClick(int viewId, final int targetPage) {
        View card = findViewById(viewId);
        if (card != null) {
            card.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    showPage(targetPage, true);
                }
            });
        }
    }

    private void showPage(int page, boolean animate) {
        if (page < PAGE_HUB || page > PAGE_INTELLIGENCE) {
            page = PAGE_HUB;
        }
        currentPage = page;
        if (viewAnimator != null) {
            if (!animate) {
                viewAnimator.setInAnimation(null);
                viewAnimator.setOutAnimation(null);
            } else {
                viewAnimator.setInAnimation(this, android.R.anim.fade_in);
                viewAnimator.setOutAnimation(this, android.R.anim.fade_out);
            }
            viewAnimator.setDisplayedChild(page);
            View displayed = viewAnimator.getChildAt(page);
            if (displayed instanceof ScrollView) {
                ((ScrollView) displayed).scrollTo(0, 0);
            }
        }
        if (topTitleView != null) {
            topTitleView.setText(getPageTitleRes(page));
        }
        if (page == PAGE_STORAGE) {
            refreshStorageStats();
        } else if (page == PAGE_PRIVACY) {
            refreshPrivacyStatus();
        } else if (page == PAGE_REGION) {
            refreshRegionStatus();
        } else if (page == PAGE_INTELLIGENCE) {
            refreshIntelligenceStats();
        }
    }

    private int getPageTitleRes(int page) {
        switch (page) {
            case PAGE_GENERAL:
                return R.string.settings_cat_general;
            case PAGE_INTELLIGENCE:
                return R.string.settings_cat_intelligence;
            case PAGE_REGION:
                return R.string.settings_cat_region;
            case PAGE_SHORTS:
                return R.string.settings_cat_shorts;
            case PAGE_PLAYBACK:
                return R.string.settings_cat_playback;
            case PAGE_DOWNLOADS:
                return R.string.settings_cat_downloads;
            case PAGE_NETWORK:
                return R.string.settings_cat_network;
            case PAGE_PRIVACY:
                return R.string.settings_cat_privacy;
            case PAGE_STORAGE:
                return R.string.settings_cat_storage;
            case PAGE_ABOUT:
                return R.string.settings_cat_about;
            case PAGE_HUB:
            default:
                return R.string.settings;
        }
    }

    private void handleBackNavigation() {
        saveSettings();
        if (currentPage != PAGE_HUB) {
            showPage(PAGE_HUB, true);
            return;
        }
        exitSettings();
    }

    private void exitSettings() {
        String currentLang = LocaleHelper.normalizeLanguage(config.getLanguage());
        if (!currentLang.equals(initialLanguage)) {
            Intent mainIntent = new Intent(context, MainActivity.class);
            mainIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
            startActivity(mainIntent);
            finish();
            return;
        }
        if (isTaskRoot()) {
            startActivity(new Intent(context, MainActivity.class));
        }
        finish();
    }

    private void populateFromConfig() {
        initializingUi = true;
        try {
            String activeLang = LocaleHelper.normalizeLanguage(config.getLanguage());
            if (Config.LANG_ENGLISH.equals(activeLang)) {
                languageSpinner.setSelection(1);
            } else if (Config.LANG_ARABIC.equals(activeLang)) {
                languageSpinner.setSelection(2);
            } else {
                languageSpinner.setSelection(0);
            }

            fullscreenRotateChk.setChecked(config.isFullscreenRotateLandscape());
            shortLengthEdit.setText(String.valueOf(config.getShortLengthSeconds()));
            hideShortsRecChk.setChecked(config.isHideShortsRecommendations());
            hideShortsSubsChk.setChecked(config.isHideShortsSubscriptions());

            playerSpinner.setSelection(config.isUseExternalPlayer() ? 1 : 0);
            streamPlaybackChk.setChecked(config.isStreamPlayback());
            asyncUriChk.setChecked(config.isAsyncSetVideoUri());
            setSpinnerSelection(qualitySpinner, config.getPreferredQuality() + "p");
            convertVideosChk.setChecked(config.isConvertVideos());
            convertLayout.setVisibility(config.isConvertVideos() ? View.VISIBLE : View.GONE);
            qualitySpinner.setEnabled(!config.isConvertVideos());
            codecSpinner.setSelection(config.getConvertCodec());

            String folder = config.getDownloadFolder();
            if (folder == null || folder.trim().length() == 0) {
                folder = Config.DEFAULT_DOWNLOAD_FOLDER;
            }
            downloadFolderEdit.setText(folder);

            updateInstancesChk.setChecked(config.isUpdateInstancesFromUrl());
            updateInstancesLayout.setVisibility(config.isUpdateInstancesFromUrl() ? View.VISIBLE : View.GONE);
            instancesUrlEdit.setText(config.getInstancesUpdateUrl());
            updateFreqSpinner.setSelection(config.getUpdateFrequency());

            autoClearCacheChk.setChecked(config.isAutoClearCache());

            invidiousSection = new InstanceSection(context, "Invidious", config.getInvidiousInstances());
            yt2009Section = new InstanceSection(context, "yt2009", config.getYt2009Instances());
            pipedSection = new InstanceSection(context, "Piped", config.getPipedInstances());
            typetypeSection = new InstanceSection(context, "TypeType", config.getTypeTypeInstances());
            ytApiLegacySection = new InstanceSection(context, "YtAPILegacy", config.getYtApiLegacyInstances());

            apiInstancesContainer.removeAllViews();
            apiInstancesContainer.addView(invidiousSection);
            apiInstancesContainer.addView(yt2009Section);
            apiInstancesContainer.addView(pipedSection);
            apiInstancesContainer.addView(typetypeSection);
            apiInstancesContainer.addView(ytApiLegacySection);

            if (shortsEnableChk != null) {
                shortsEnableChk.setChecked(config.isShortsEnabled());
            }
            if (shortsAutoplayChk != null) {
                shortsAutoplayChk.setChecked(config.isShortsAutoplay());
            }
            if (shortsPreloadChk != null) {
                shortsPreloadChk.setChecked(config.isShortsPreloadNext());
            }
            if (shortsDataSaverChk != null) {
                shortsDataSaverChk.setChecked(config.isShortsDataSaver());
            }
            if (intelPersonalizedChk != null) {
                intelPersonalizedChk.setChecked(config.isIntelligencePersonalizedEnabled());
            }
            if (intelBehaviorChk != null) {
                intelBehaviorChk.setChecked(config.isIntelligenceBehaviorAnalysisEnabled());
            }
        } finally {
            initializingUi = false;
        }
    }

    private void bindControlListeners() {
        languageSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                if (initializingUi) return;
                String selectedLang = getSelectedLanguageCode(position);
                String currentLang = LocaleHelper.normalizeLanguage(config.getLanguage());
                if (!selectedLang.equals(currentLang)) {
                    saveSettings();
                    recreate();
                }
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {
            }
        });

        qualitySpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                if (initializingUi) return;
                if ("1080p".equals(parent.getItemAtPosition(position))) {
                    new AlertDialog.Builder(context)
                            .setTitle(android.R.string.dialog_alert_title)
                            .setMessage(R.string.experimental_1080)
                            .setPositiveButton(android.R.string.ok, null)
                            .show();
                }
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {
            }
        });

        convertVideosChk.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                if (isChecked) {
                    convertLayout.setVisibility(View.VISIBLE);
                    setSpinnerSelection(qualitySpinner, "360p");
                    playerSpinner.setSelection(0);
                    qualitySpinner.setEnabled(false);
                } else {
                    convertLayout.setVisibility(View.GONE);
                    qualitySpinner.setEnabled(true);
                    if (OrcaApp.SDK < 11) {
                        playerSpinner.setSelection(1);
                    }
                }
            }
        });

        updateInstancesChk.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                updateInstancesLayout.setVisibility(isChecked ? View.VISIBLE : View.GONE);
            }
        });

        showInstancesButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showInstancesButton.setVisibility(View.GONE);
                apiInstancesContainer.setVisibility(View.VISIBLE);
            }
        });

        updateBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                saveSettings();
                new InstancesUpdater(context, SettingsActivity.this).updateInstances();
            }
        });

        if (testServersBtn != null) {
            testServersBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    saveSettings();
                    runServerHealthCheck();
                }
            });
        }

        if (resetServersBtn != null) {
            resetServersBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    confirmResetDefaultServers();
                }
            });
        }

        browseDownloadsBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showDownloadsCollectionDialog();
            }
        });

        clearCacheButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showClearCacheDialog();
            }
        });

        privacyAccountActionBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                handlePrivacyAccountAction();
            }
        });

        aboutFullNoticesBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showFullNoticesDialog();
            }
        });

        if (regionChangeCountryBtn != null) {
            regionChangeCountryBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    RegionalPreferences current = RegionDetector.getActivePreferences();
                    CountryPickerDialog.show(context, current.userCountry,
                            new CountryPickerDialog.OnCountrySelectedListener() {
                                @Override
                                public void onCountrySelected(CountryUtils.CountryItem item) {
                                    RegionalPreferences updated = RegionDetector.setManualCountry(item.code);
                                    refreshRegionStatus();
                                    Toast.makeText(
                                            context,
                                            getString(R.string.region_manual_saved, updated.countryName, updated.userCountry),
                                            Toast.LENGTH_SHORT
                                    ).show();
                                }
                            });
                }
            });
        }

        if (regionRetryDetectBtn != null) {
            regionRetryDetectBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    Toast.makeText(context, R.string.region_detecting, Toast.LENGTH_SHORT).show();
                    regionRetryDetectBtn.setEnabled(false);
                    RegionDetector.retryDetection(context, new RegionDetector.DetectionCallback() {
                        @Override
                        public void onResult(final RegionalPreferences preferences, final boolean detectedFromNetwork) {
                            runOnUiThread(new Runnable() {
                                @Override
                                public void run() {
                                    if (isFinishing()) return;
                                    regionRetryDetectBtn.setEnabled(true);
                                    refreshRegionStatus();
                                    String name = CountryUtils.getLocalizedCountryName(preferences.userCountry);
                                    if (detectedFromNetwork) {
                                        Toast.makeText(
                                                context,
                                                getString(R.string.region_detect_success, name, preferences.userCountry),
                                                Toast.LENGTH_SHORT
                                        ).show();
                                    } else {
                                        Toast.makeText(
                                                context,
                                                getString(R.string.region_detect_failed, name),
                                                Toast.LENGTH_SHORT
                                        ).show();
                                    }
                                }
                            });
                        }
                    });
                }
            });
        }

        CompoundButton.OnCheckedChangeListener regionToggleListener = new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                if (initializingUi) return;
                if (OrcaDatabaseManager.isInitialized()) {
                    RegionDetector.updateToggles(
                            regionAutoDetectChk == null || regionAutoDetectChk.isChecked(),
                            regionEnableRegionalChk == null || regionEnableRegionalChk.isChecked(),
                            regionEnableGlobalChk == null || regionEnableGlobalChk.isChecked());
                }
            }
        };
        if (regionAutoDetectChk != null) regionAutoDetectChk.setOnCheckedChangeListener(regionToggleListener);
        if (regionEnableRegionalChk != null) regionEnableRegionalChk.setOnCheckedChangeListener(regionToggleListener);
        if (regionEnableGlobalChk != null) regionEnableGlobalChk.setOnCheckedChangeListener(regionToggleListener);

        if (regionClearCacheBtn != null) {
            regionClearCacheBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (!OrcaDatabaseManager.isInitialized()) return;
                    int cleared = OrcaDatabaseManager.getInstance().clearVideoCache();
                    Toast.makeText(
                            context,
                            getString(R.string.region_cache_cleared, cleared),
                            Toast.LENGTH_SHORT
                    ).show();
                }
            });
        }

        if (intelClearHistoryBtn != null) {
            intelClearHistoryBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (!OrcaDatabaseManager.isInitialized()) return;
                    new AlertDialog.Builder(context)
                            .setTitle(R.string.intel_clear_history_btn)
                            .setMessage(R.string.intel_clear_history_confirm)
                            .setPositiveButton(android.R.string.ok, new DialogInterface.OnClickListener() {
                                @Override
                                public void onClick(DialogInterface dialog, int which) {
                                    OrcaDatabaseManager.getInstance().clearInteractionHistory();
                                    Toast.makeText(context, R.string.intel_clear_history_done, Toast.LENGTH_SHORT).show();
                                    refreshIntelligenceStats();
                                }
                            })
                            .setNegativeButton(android.R.string.cancel, null)
                            .show();
                }
            });
        }

        if (intelResetProfileBtn != null) {
            intelResetProfileBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (!OrcaDatabaseManager.isInitialized()) return;
                    new AlertDialog.Builder(context)
                            .setTitle(R.string.intel_reset_profile_btn)
                            .setMessage(R.string.intel_reset_profile_confirm)
                            .setPositiveButton(android.R.string.ok, new DialogInterface.OnClickListener() {
                                @Override
                                public void onClick(DialogInterface dialog, int which) {
                                    OrcaDatabaseManager.getInstance().resetInterestProfile();
                                    Toast.makeText(context, R.string.intel_reset_profile_done, Toast.LENGTH_SHORT).show();
                                    refreshIntelligenceStats();
                                }
                            })
                            .setNegativeButton(android.R.string.cancel, null)
                            .show();
                }
            });
        }

        if (intelExcludedChannelsBtn != null) {
            intelExcludedChannelsBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    showExcludedChannelsDialog();
                }
            });
        }
    }

    private void refreshIntelligenceStats() {
        if (intelStatsText == null || !OrcaDatabaseManager.isInitialized()) return;
        OrcaDatabaseManager db = OrcaDatabaseManager.getInstance();
        int events = db.countBehaviorEvents();
        int topics = db.countInterestEntries();
        int excluded = db.getExcludedChannels().size();
        intelStatsText.setText(getString(R.string.intel_stats_format, events, topics, excluded));
    }

    private void showExcludedChannelsDialog() {
        if (!OrcaDatabaseManager.isInitialized()) return;
        final OrcaDatabaseManager db = OrcaDatabaseManager.getInstance();
        final List<io.github.gohoski.orca.data.LocalSubscription> allSubs = db.getLocalSubscriptions();
        final List<io.github.gohoski.orca.data.LocalSubscription> excludedList = db.getExcludedChannels();
        final List<io.github.gohoski.orca.data.LocalSubscription> combined = new ArrayList<io.github.gohoski.orca.data.LocalSubscription>();
        java.util.Set<String> seenIds = new java.util.HashSet<String>();
        for (int i = 0; i < excludedList.size(); i++) {
            io.github.gohoski.orca.data.LocalSubscription s = excludedList.get(i);
            if (seenIds.add(s.channelId)) combined.add(s);
        }
        for (int i = 0; i < allSubs.size(); i++) {
            io.github.gohoski.orca.data.LocalSubscription s = allSubs.get(i);
            if (seenIds.add(s.channelId)) combined.add(s);
        }
        if (combined.isEmpty()) {
            new AlertDialog.Builder(context)
                    .setTitle(R.string.intel_excluded_dialog_title)
                    .setMessage(R.string.intel_excluded_empty)
                    .setPositiveButton(android.R.string.ok, null)
                    .show();
            return;
        }
        final String[] names = new String[combined.size()];
        final boolean[] checked = new boolean[combined.size()];
        for (int i = 0; i < combined.size(); i++) {
            io.github.gohoski.orca.data.LocalSubscription s = combined.get(i);
            names[i] = (s.channelName != null && s.channelName.length() > 0) ? s.channelName : s.channelId;
            checked[i] = s.excludedFromRecs;
        }
        new AlertDialog.Builder(context)
                .setTitle(R.string.intel_excluded_dialog_title)
                .setMultiChoiceItems(names, checked, new DialogInterface.OnMultiChoiceClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which, boolean isChecked) {
                        io.github.gohoski.orca.data.LocalSubscription target = combined.get(which);
                        db.setChannelExcludedFromRecs(target.channelId, target.channelName, isChecked);
                        Toast.makeText(
                                context,
                                isChecked ? R.string.intel_channel_excluded_toast : R.string.intel_channel_included_toast,
                                Toast.LENGTH_SHORT
                        ).show();
                        refreshIntelligenceStats();
                    }
                })
                .setPositiveButton(android.R.string.ok, null)
                .show();
    }

    private void refreshRegionStatus() {
        RegionalPreferences prefs = RegionDetector.getActivePreferences();
        if (regionCurrentCountryValue != null) {
            String localizedName = CountryUtils.getLocalizedCountryName(prefs.userCountry);
            regionCurrentCountryValue.setText(getString(R.string.region_badge_format, localizedName, prefs.userCountry));
        }
        if (regionDetectionSourceValue != null) {
            int sourceRes;
            if (RegionalPreferences.SOURCE_MANUAL.equals(prefs.detectionSource)) {
                sourceRes = R.string.region_source_manual;
            } else if (RegionalPreferences.SOURCE_AUTO_IP.equals(prefs.detectionSource)) {
                sourceRes = R.string.region_source_auto_ip;
            } else {
                sourceRes = R.string.region_source_default;
            }
            regionDetectionSourceValue.setText(sourceRes);
        }
        boolean wasInit = initializingUi;
        initializingUi = true;
        try {
            if (regionAutoDetectChk != null) regionAutoDetectChk.setChecked(prefs.autoDetect);
            if (regionEnableRegionalChk != null) regionEnableRegionalChk.setChecked(prefs.regionalEnabled);
            if (regionEnableGlobalChk != null) regionEnableGlobalChk.setChecked(prefs.globalEnabled);
        } finally {
            initializingUi = wasInit;
        }
    }

    private void handlePrivacyAccountAction() {
        try {
            AuthManager authManager = AuthManager.getInstance();
            if (authManager.isLoggedIn()) {
                authManager.clearAccount();
                Toast.makeText(context, R.string.logged_out, Toast.LENGTH_SHORT).show();
                refreshPrivacyStatus();
            } else {
                startActivity(new Intent(context, LoginActivity.class));
            }
        } catch (IllegalStateException e) {
            Toast.makeText(context, R.string.logout_failed, Toast.LENGTH_SHORT).show();
        }
    }

    private void refreshPrivacyStatus() {
        if (privacyAccountStatus == null || privacyAccountActionBtn == null) return;
        try {
            AuthManager authManager = AuthManager.getInstance();
            if (authManager.isLoggedIn()) {
                Account account = authManager.getAccount();
                String status = getString(R.string.settings_privacy_account_signed_in);
                if (account != null && account.instanceUrl != null && account.instanceUrl.length() > 0) {
                    status = status + " (" + account.instanceUrl + ")";
                }
                privacyAccountStatus.setText(status);
                privacyAccountActionBtn.setText(R.string.logout);
            } else {
                privacyAccountStatus.setText(R.string.settings_privacy_account_guest);
                privacyAccountActionBtn.setText(R.string.login);
            }
        } catch (IllegalStateException e) {
            privacyAccountStatus.setText(R.string.settings_privacy_account_guest);
            privacyAccountActionBtn.setText(R.string.login);
        }
    }

    private void refreshStorageStats() {
        if (storageCacheSizeText != null) {
            long cacheBytes = VideoStorage.getUsedBytes(context);
            storageCacheSizeText.setText(formatSize(cacheBytes));
        }
        if (storageDownloadsSizeText != null) {
            long downloadsBytes = getDirBytes(VideoStorage.getAppDownloadsDir(context));
            storageDownloadsSizeText.setText(formatSize(downloadsBytes));
        }
    }

    private long getDirBytes(File dir) {
        if (dir == null || !dir.exists() || !dir.isDirectory()) return 0;
        File[] files = dir.listFiles();
        if (files == null) return 0;
        long total = 0;
        for (int i = 0; i < files.length; i++) {
            File f = files[i];
            if (f != null && f.isFile()) {
                total += f.length();
            }
        }
        return total;
    }

    private void showDownloadsCollectionDialog() {
        final List<File> downloadedFiles = new ArrayList<File>();
        Set<String> seenPaths = new HashSet<String>();
        File[] dirs = new File[] {
                VideoStorage.getAppDownloadsDir(this),
                VideoStorage.getVideosDir(this)
        };
        for (int d = 0; d < dirs.length; d++) {
            File dir = dirs[d];
            if (dir != null && dir.exists() && dir.isDirectory()) {
                File[] files = dir.listFiles();
                if (files != null) {
                    for (int f = 0; f < files.length; f++) {
                        File file = files[f];
                        if (file != null && file.isFile() && file.length() > 0) {
                            String name = file.getName().toLowerCase();
                            if ((name.endsWith(".mp4") || name.endsWith(".3gp") || name.endsWith(".webm"))
                                    && seenPaths.add(file.getAbsolutePath())) {
                                downloadedFiles.add(file);
                            }
                        }
                    }
                }
            }
        }
        if (downloadedFiles.isEmpty()) {
            new AlertDialog.Builder(this)
                    .setTitle(R.string.downloads_title)
                    .setMessage(R.string.no_downloads)
                    .setPositiveButton(android.R.string.ok, null)
                    .show();
            return;
        }
        CharSequence[] items = new CharSequence[downloadedFiles.size()];
        for (int i = 0; i < downloadedFiles.size(); i++) {
            File file = downloadedFiles.get(i);
            items[i] = file.getName() + " (" + VideoStorage.formatSize(file.length()) + ")";
        }
        new AlertDialog.Builder(this)
                .setTitle(R.string.downloads_title)
                .setItems(items, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        File selected = downloadedFiles.get(which);
                        try {
                            Uri contentUri = VideoStorage.getVideoUri(SettingsActivity.this, selected);
                            Intent playIntent = new Intent(SettingsActivity.this, VideoActivity.class);
                            playIntent.putExtra(VideoActivity.EXTRA_LOCAL_URI, contentUri.toString());
                            playIntent.putExtra(VideoActivity.EXTRA_LOCAL_TITLE, selected.getName());
                            playIntent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                            startActivity(playIntent);
                        } catch (Exception e) {
                            Toast.makeText(SettingsActivity.this, R.string.unsupported_format, Toast.LENGTH_SHORT).show();
                        }
                    }
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void showFullNoticesDialog() {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 20f, getResources().getDisplayMetrics());
        layout.setPadding(pad, pad, pad, pad);

        ImageView imageView = new ImageView(this);
        int iconSize = (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 64f, getResources().getDisplayMetrics());
        LinearLayout.LayoutParams iconLp = new LinearLayout.LayoutParams(iconSize, iconSize);
        iconLp.gravity = Gravity.CENTER_HORIZONTAL;
        iconLp.bottomMargin = pad / 2;
        imageView.setLayoutParams(iconLp);
        imageView.setImageResource(R.drawable.ic_launcher_orca);
        layout.addView(imageView);

        TextView app = new TextView(this);
        app.setText(getString(R.string.app_name) + " v" + BuildConfig.VERSION_NAME);
        app.setTextSize(20);
        app.setTextColor(getResources().getColor(R.color.orca_text_primary));
        app.setGravity(Gravity.CENTER_HORIZONTAL);
        layout.addView(app);

        TextView text = new TextView(this);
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

        new AlertDialog.Builder(this)
                .setTitle(R.string.about_notices_title)
                .setView(scrollView)
                .setPositiveButton(android.R.string.ok, null)
                .show();
    }

    /**
     * Confirms and deletes all cached videos from external and internal storage.
     */
    private void showClearCacheDialog() {
        long used = VideoStorage.getUsedBytes(context);
        if (used <= 0) {
            Toast.makeText(context, R.string.clear_cache_empty, Toast.LENGTH_SHORT).show();
            return;
        }
        new AlertDialog.Builder(context)
                .setTitle(R.string.clear_video_cache)
                .setMessage(getString(R.string.clear_cache_confirm, formatSize(used)))
                .setPositiveButton(android.R.string.ok, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        clearVideoCache();
                    }
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void clearVideoCache() {
        new LegacyTask<Void, Void, Long>() {
            @Override
            protected Long doInBackground(Void... params) {
                return VideoStorage.clearAll(context);
            }

            @Override
            protected void onPostExecute(Long freed) {
                long bytes = freed != null ? freed : 0;
                if (bytes <= 0) {
                    Toast.makeText(context, R.string.clear_cache_empty, Toast.LENGTH_SHORT).show();
                } else {
                    Toast.makeText(context, getString(R.string.clear_cache_done, formatSize(bytes)), Toast.LENGTH_SHORT).show();
                }
                refreshStorageStats();
            }
        }.execute();
    }

    private String formatSize(long bytes) {
        if (bytes <= 0) {
            return getString(R.string.settings_storage_empty);
        }
        if (bytes >= 1024L * 1024L) {
            return getString(R.string.size_mb, bytes / (1024.0 * 1024.0));
        }
        return getString(R.string.size_kb, bytes / 1024L);
    }

    private String getSelectedLanguageCode(int pos) {
        if (pos == 1) {
            return Config.LANG_ENGLISH;
        } else if (pos == 2) {
            return Config.LANG_ARABIC;
        }
        return Config.LANG_SYSTEM;
    }

    private void saveSettings() {
        config.setUpdateInstancesFromUrl(updateInstancesChk.isChecked());
        config.setInstancesUpdateUrl(instancesUrlEdit.getText().toString().trim());
        config.setUpdateFrequency(updateFreqSpinner.getSelectedItemPosition());
        config.setUseExternalPlayer(playerSpinner.getSelectedItemPosition() == 1);
        config.setStreamPlayback(streamPlaybackChk.isChecked());
        config.setPreferredQuality(((String) qualitySpinner.getSelectedItem()).replace("p", ""));
        config.setConvertVideos(convertVideosChk.isChecked());
        config.setConvertCodec(codecSpinner.getSelectedItemPosition());
        config.setAsyncSetVideoUri(asyncUriChk.isChecked());
        config.setFullscreenRotateLandscape(fullscreenRotateChk.isChecked());
        config.setLanguage(getSelectedLanguageCode(languageSpinner.getSelectedItemPosition()));
        config.setHideShortsRecommendations(hideShortsRecChk.isChecked());
        config.setHideShortsSubscriptions(hideShortsSubsChk.isChecked());
        config.setAutoClearCache(autoClearCacheChk.isChecked());

        String downloadFolder = downloadFolderEdit.getText().toString().trim();
        if (downloadFolder.length() == 0) {
            downloadFolder = Config.DEFAULT_DOWNLOAD_FOLDER;
        }
        config.setDownloadFolder(downloadFolder);

        int shortLength = 90;
        try {
            shortLength = Integer.parseInt(shortLengthEdit.getText().toString().trim());
        } catch (Exception ignored) {}
        config.setShortLengthSeconds(shortLength);

        config.setInvidiousInstances(invidiousSection.getInstances());
        config.setYt2009Instances(yt2009Section.getInstances());
        config.setPipedInstances(pipedSection.getInstances());
        config.setTypeTypeInstances(typetypeSection.getInstances());
        config.setYtApiLegacyInstances(ytApiLegacySection.getInstances());

        if (shortsEnableChk != null) config.setShortsEnabled(shortsEnableChk.isChecked());
        if (shortsAutoplayChk != null) config.setShortsAutoplay(shortsAutoplayChk.isChecked());
        if (shortsPreloadChk != null) config.setShortsPreloadNext(shortsPreloadChk.isChecked());
        if (shortsDataSaverChk != null) config.setShortsDataSaver(shortsDataSaverChk.isChecked());
        if (intelPersonalizedChk != null) config.setIntelligencePersonalizedEnabled(intelPersonalizedChk.isChecked());
        if (intelBehaviorChk != null) config.setIntelligenceBehaviorAnalysisEnabled(intelBehaviorChk.isChecked());

        configManager.saveConfig(config);
        Manager.getInstance().reloadInstances();
    }

    private void setSpinnerSelection(Spinner spinner, String value) {
        for (int i = 0; i < spinner.getCount(); i++) {
            if (spinner.getItemAtPosition(i).toString().equals(value)) {
                spinner.setSelection(i);
                return;
            }
        }
    }

    private void confirmResetDefaultServers() {
        new AlertDialog.Builder(context)
                .setTitle(R.string.servers_reset_confirm_title)
                .setMessage(R.string.servers_reset_confirm_msg)
                .setPositiveButton(android.R.string.ok, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        configManager.resetInstancesToDefaults();
                        config = configManager.getConfig();
                        Manager.getInstance().reloadInstances();
                        invidiousSection.setInstances(config.getInvidiousInstances());
                        yt2009Section.setInstances(config.getYt2009Instances());
                        pipedSection.setInstances(config.getPipedInstances());
                        typetypeSection.setInstances(config.getTypeTypeInstances());
                        ytApiLegacySection.setInstances(config.getYtApiLegacyInstances());
                        Toast.makeText(context, R.string.servers_reset_done, Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void runServerHealthCheck() {
        final List<String[]> targets = new ArrayList<String[]>();
        addProbeTargets(targets, config.getInvidiousInstances(), "Invidious", "/api/v1/stats");
        addProbeTargets(targets, config.getPipedInstances(), "Piped", "/trending?region=US");
        addProbeTargets(targets, config.getYt2009Instances(), "yt2009", "/");
        addProbeTargets(targets, config.getTypeTypeInstances(), "TypeType", "/");
        addProbeTargets(targets, config.getYtApiLegacyInstances(), "YtAPILegacy", "/");

        if (targets.isEmpty()) {
            Toast.makeText(context, R.string.servers_test_empty, Toast.LENGTH_SHORT).show();
            return;
        }

        if (testServersBtn != null) testServersBtn.setEnabled(false);

        new LegacyTask<Void, Void, String[]>() {
            private Loading loadingDialog;

            @Override
            protected void onPreExecute() {
                loadingDialog = new Loading(context, R.string.servers_testing);
            }

            @Override
            protected String[] doInBackground(Void... params) {
                int online = 0;
                StringBuilder report = new StringBuilder();
                for (int i = 0; i < targets.size(); i++) {
                    String[] entry = targets.get(i);
                    String label = entry[0];
                    String probeUrl = entry[1];
                    long start = System.currentTimeMillis();
                    HttpURLConnection conn = null;
                    try {
                        conn = (HttpURLConnection) new URL(probeUrl).openConnection();
                        conn.setRequestMethod("GET");
                        conn.setConnectTimeout(5000);
                        conn.setReadTimeout(5000);
                        conn.setInstanceFollowRedirects(true);
                        conn.setRequestProperty("User-Agent", HttpClient.USER_AGENT);
                        int code = conn.getResponseCode();
                        long ms = Math.max(1L, System.currentTimeMillis() - start);
                        if (code >= 200 && code < 400) {
                            online++;
                            if (report.length() > 0) report.append("\n");
                            report.append(getString(R.string.servers_test_online, label, ms, code));
                        } else {
                            if (report.length() > 0) report.append("\n");
                            report.append(getString(R.string.servers_test_offline, label, "HTTP " + code));
                        }
                    } catch (Exception e) {
                        String reason = e.getClass().getSimpleName();
                        if (e.getMessage() != null && e.getMessage().length() > 0 && e.getMessage().length() <= 48) {
                            reason = e.getMessage();
                        }
                        if (report.length() > 0) report.append("\n");
                        report.append(getString(R.string.servers_test_offline, label, reason));
                    } finally {
                        if (conn != null) {
                            try { conn.disconnect(); } catch (Exception ignored) {}
                        }
                    }
                }
                return new String[] { String.valueOf(online), String.valueOf(targets.size()), report.toString() };
            }

            @Override
            protected void onPostExecute(String[] result) {
                if (loadingDialog != null) loadingDialog.dismiss();
                if (testServersBtn != null) testServersBtn.setEnabled(true);
                if (isFinishing() || result == null) return;
                int online = Integer.parseInt(result[0]);
                int total = Integer.parseInt(result[1]);
                new AlertDialog.Builder(context)
                        .setTitle(getString(R.string.servers_test_title, online, total))
                        .setMessage(result[2])
                        .setPositiveButton(android.R.string.ok, null)
                        .show();
            }
        }.execute();
    }

    private static void addProbeTargets(List<String[]> out, List<String> rawList, String type, String probePath) {
        if (rawList == null) return;
        for (int i = 0; i < rawList.size(); i++) {
            String raw = rawList.get(i);
            if (raw == null) continue;
            String base = raw.split(",", 2)[0].trim();
            while (base.endsWith("/")) {
                base = base.substring(0, base.length() - 1);
            }
            if (base.length() == 0) continue;
            String host = base.replace("https://", "").replace("http://", "");
            out.add(new String[] { type + ": " + host, base + probePath });
        }
    }

    @Override
    public void onInstancesUpdated() {
        config = configManager.getConfig();
        invidiousSection.setInstances(config.getInvidiousInstances());
        yt2009Section.setInstances(config.getYt2009Instances());
        pipedSection.setInstances(config.getPipedInstances());
        typetypeSection.setInstances(config.getTypeTypeInstances());
        ytApiLegacySection.setInstances(config.getYtApiLegacyInstances());
        Toast.makeText(this, R.string.ins_upd, Toast.LENGTH_SHORT).show();
    }

    @Override
    public void onInstancesUpdateFailed(Exception error) {
        // Error toast already displayed by InstancesUpdater; keep existing instances intact.
    }
}
