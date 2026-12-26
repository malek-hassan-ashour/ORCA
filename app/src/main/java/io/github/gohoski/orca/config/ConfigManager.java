package io.github.gohoski.orca.config;

import android.content.Context;
import android.content.SharedPreferences;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import io.github.gohoski.orca.OrcaApp;
import io.github.gohoski.orca.R;
import io.github.gohoski.orca.Utils;
import io.github.gohoski.orca.util.InstancesVerifier;

/**
 * Created by opencode on 15.02.2026.
 * Singleton manager for loading and saving user configuration.
 * Uses SharedPreferences for persistence.
 */
public class ConfigManager {
    private static final String PREFS_NAME = "orca_config";
    private static final String KEY_INVIDIOUS = "invidious";
    private static final String KEY_YT2009 = "yt2009";
    private static final String KEY_PIPED = "piped";
    private static final String KEY_YTAPILEGACY = "ytapilegacy";
    private static final String KEY_TYPETYPE = "typetype";
    private static final String KEY_PREFERRED_QUALITY = "preferred_quality";
    private static final String KEY_UPDATE_INSTANCES = "update_instances_from_url";
    private static final String KEY_INSTANCES_URL = "instances_update_url";
    private static final String KEY_UPDATE_FREQUENCY = "update_frequency";
    private static final String KEY_EXTERNAL_PLAYER = "external_player";
    private static final String KEY_STREAM_PLAYBACK = "stream_playback";
    private static final String KEY_LAST_UPDATE = "last_update";
    private static final String KEY_CONVERT_VIDEOS = "convert_videos";
    private static final String KEY_CONVERT_CODEC = "convert_codec";
    private static final String KEY_ASYNC_SET_VIDEO_URI = "async_set_video_uri";
    private static final String KEY_FULLSCREEN_ROTATE = "fullscreen_rotate_landscape";
    private static final String KEY_DOWNLOAD_FOLDER = "download_folder";
    private static final String KEY_HIDE_SHORTS_RECOMMENDATIONS = "hide_shorts_recommendations";
    private static final String KEY_HIDE_SHORTS_SUBSCRIPTIONS = "hide_shorts_subscriptions";
    private static final String KEY_SHORT_LENGTH_SECONDS = "short_length_seconds";
    private static final String KEY_AUTO_CLEAR_CACHE = "auto_clear_cache";
    private static final String KEY_LAST_CACHE_CLEAR = "last_cache_clear";
    private static final String KEY_LANGUAGE = "app_language";
    private static final String KEY_SHORTS_ENABLED = "shorts_enabled";
    private static final String KEY_SHORTS_AUTOPLAY = "shorts_autoplay";
    private static final String KEY_SHORTS_PRELOAD_NEXT = "shorts_preload_next";
    private static final String KEY_SHORTS_DATA_SAVER = "shorts_data_saver";
    private static final String KEY_INSTANCES_VERSION = "instances_version";
    private static final String KEY_INTELLIGENCE_PERSONALIZED = "intelligence_personalized_enabled";
    private static final String KEY_INTELLIGENCE_BEHAVIOR_ANALYSIS = "intelligence_behavior_analysis_enabled";

    private static final String SEPARATOR = ";";

    private static ConfigManager instance;
    private final Context appContext;
    private Config config;
    private SharedPreferences prefs;

    private ConfigManager(Context context) {
        this.appContext = context.getApplicationContext();
        prefs = this.appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        loadConfig();
    }

    public static void init(Context context) {
        if (instance == null) {
            instance = new ConfigManager(context);
        }
    }

    public static ConfigManager getInstance() {
        if (instance == null) {
            throw new IllegalStateException("ConfigManager.init(Context) must be called first!");
        }
        return instance;
    }

    static void resetForTest() {
        instance = null;
    }

    /**
     * Get a copy of the current configuration.
     */
    public Config getConfig() {
        return new Config(config);
    }

    /**
     * Save the given configuration to SharedPreferences.
     */
    public void saveConfig(Config config) {
        this.config = new Config(config);
        saveToPrefs();
    }

    private void saveToPrefs() {
        SharedPreferences.Editor editor = prefs.edit();

        editor.putString(KEY_INVIDIOUS, joinList(config.getInvidiousInstances()));
        editor.putString(KEY_YT2009, joinList(config.getYt2009Instances()));
        editor.putString(KEY_PIPED, joinList(config.getPipedInstances()));
        editor.putString(KEY_YTAPILEGACY, joinList(config.getYtApiLegacyInstances()));
        editor.putString(KEY_TYPETYPE, joinList(config.getTypeTypeInstances()));
        editor.putString(KEY_PREFERRED_QUALITY, config.getPreferredQuality());
        editor.putBoolean(KEY_UPDATE_INSTANCES, config.isUpdateInstancesFromUrl());
        editor.putString(KEY_INSTANCES_URL, config.getInstancesUpdateUrl());
        editor.putInt(KEY_UPDATE_FREQUENCY, config.getUpdateFrequency());
        editor.putBoolean(KEY_EXTERNAL_PLAYER, config.isUseExternalPlayer());
        editor.putBoolean(KEY_STREAM_PLAYBACK, config.isStreamPlayback());
        editor.putLong(KEY_LAST_UPDATE, config.getLastUpdate());
        editor.putBoolean(KEY_CONVERT_VIDEOS, config.isConvertVideos());
        editor.putInt(KEY_CONVERT_CODEC, config.getConvertCodec());
        editor.putBoolean(KEY_ASYNC_SET_VIDEO_URI, config.isAsyncSetVideoUri());
        editor.putBoolean(KEY_FULLSCREEN_ROTATE, config.isFullscreenRotateLandscape());
        editor.putBoolean(KEY_HIDE_SHORTS_RECOMMENDATIONS, config.isHideShortsRecommendations());
        editor.putBoolean(KEY_HIDE_SHORTS_SUBSCRIPTIONS, config.isHideShortsSubscriptions());
        editor.putInt(KEY_SHORT_LENGTH_SECONDS, config.getShortLengthSeconds());
        editor.putBoolean(KEY_AUTO_CLEAR_CACHE, config.isAutoClearCache());
        editor.putLong(KEY_LAST_CACHE_CLEAR, config.getLastCacheClear());
        String downloadFolder = config.getDownloadFolder();
        if (downloadFolder == null || downloadFolder.trim().length() == 0) {
            downloadFolder = Config.DEFAULT_DOWNLOAD_FOLDER;
        }
        editor.putString(KEY_DOWNLOAD_FOLDER, downloadFolder);
        editor.putString(KEY_LANGUAGE, config.getLanguage());
        editor.putBoolean(KEY_SHORTS_ENABLED, config.isShortsEnabled());
        editor.putBoolean(KEY_SHORTS_AUTOPLAY, config.isShortsAutoplay());
        editor.putBoolean(KEY_SHORTS_PRELOAD_NEXT, config.isShortsPreloadNext());
        editor.putBoolean(KEY_SHORTS_DATA_SAVER, config.isShortsDataSaver());
        editor.putLong(KEY_INSTANCES_VERSION, config.getInstancesVersion());
        editor.putBoolean(KEY_INTELLIGENCE_PERSONALIZED, config.isIntelligencePersonalizedEnabled());
        editor.putBoolean(KEY_INTELLIGENCE_BEHAVIOR_ANALYSIS, config.isIntelligenceBehaviorAnalysisEnabled());
        editor.commit();
    }

    /**
     * Load configuration from SharedPreferences
     */
    private void loadConfig() {
        config = new Config();

        String invidiousStr = prefs.getString(KEY_INVIDIOUS, "");
        if (invidiousStr.length() > 0) {
            config.setInvidiousInstances(parseList(invidiousStr));
        }

        String yt2009Str = prefs.getString(KEY_YT2009, "");
        if (yt2009Str.length() > 0) {
            config.setYt2009Instances(parseList(yt2009Str));
        }

        String pipedStr = prefs.getString(KEY_PIPED, "");
        if (pipedStr.length() > 0) {
            config.setPipedInstances(parseList(pipedStr));
        }

        String ytApiLegacyStr = prefs.getString(KEY_YTAPILEGACY, "");
        if (ytApiLegacyStr.length() > 0) {
            config.setYtApiLegacyInstances(parseList(ytApiLegacyStr));
        }

        String typetypeStr = prefs.getString(KEY_TYPETYPE, "");
        if (typetypeStr.length() > 0) {
            config.setTypeTypeInstances(parseList(typetypeStr));
        }

        config.setPreferredQuality(prefs.getString(KEY_PREFERRED_QUALITY, "360"));
        config.setUpdateInstancesFromUrl(prefs.getBoolean(KEY_UPDATE_INSTANCES, false));
        String storedUpdateUrl = prefs.getString(KEY_INSTANCES_URL, Config.DEFAULT_INSTANCES_UPDATE_URL);
        if (storedUpdateUrl == null || storedUpdateUrl.trim().length() == 0
                || Config.LEGACY_INSTANCES_UPDATE_URL.equalsIgnoreCase(storedUpdateUrl.trim())) {
            storedUpdateUrl = Config.DEFAULT_INSTANCES_UPDATE_URL;
        }
        config.setInstancesUpdateUrl(storedUpdateUrl);
        config.setUpdateFrequency(prefs.getInt(KEY_UPDATE_FREQUENCY, 1));
        config.setInstancesVersion(prefs.getLong(KEY_INSTANCES_VERSION, 1L));
        config.setUseExternalPlayer(prefs.getBoolean(KEY_EXTERNAL_PLAYER, false));
        config.setLastUpdate(prefs.getLong(KEY_LAST_UPDATE, 0L));
        config.setAsyncSetVideoUri(prefs.getBoolean(KEY_ASYNC_SET_VIDEO_URI, OrcaApp.SDK >= 14 && OrcaApp.SDK <= 18));
        config.setFullscreenRotateLandscape(prefs.getBoolean(KEY_FULLSCREEN_ROTATE, true));
        config.setHideShortsRecommendations(prefs.getBoolean(KEY_HIDE_SHORTS_RECOMMENDATIONS, true));
        config.setHideShortsSubscriptions(prefs.getBoolean(KEY_HIDE_SHORTS_SUBSCRIPTIONS, true));
        config.setShortLengthSeconds(prefs.getInt(KEY_SHORT_LENGTH_SECONDS, 90));
        config.setAutoClearCache(prefs.getBoolean(KEY_AUTO_CLEAR_CACHE, false));
        config.setLastCacheClear(prefs.getLong(KEY_LAST_CACHE_CLEAR, 0L));

        String downloadFolder = prefs.getString(KEY_DOWNLOAD_FOLDER, Config.DEFAULT_DOWNLOAD_FOLDER);
        if (downloadFolder != null && downloadFolder.trim().length() > 0) {
            config.setDownloadFolder(downloadFolder.trim());
        }
        config.setLanguage(prefs.getString(KEY_LANGUAGE, Config.LANG_SYSTEM));
        config.setShortsEnabled(prefs.getBoolean(KEY_SHORTS_ENABLED, true));
        config.setShortsAutoplay(prefs.getBoolean(KEY_SHORTS_AUTOPLAY, true));
        config.setShortsPreloadNext(prefs.getBoolean(KEY_SHORTS_PRELOAD_NEXT, true));
        config.setShortsDataSaver(prefs.getBoolean(KEY_SHORTS_DATA_SAVER, false));
        config.setIntelligencePersonalizedEnabled(prefs.getBoolean(KEY_INTELLIGENCE_PERSONALIZED, true));
        config.setIntelligenceBehaviorAnalysisEnabled(prefs.getBoolean(KEY_INTELLIGENCE_BEHAVIOR_ANALYSIS, true));

        if (prefs.contains(KEY_CONVERT_VIDEOS)) {
            config.setStreamPlayback(prefs.getBoolean(KEY_STREAM_PLAYBACK, true));
            config.setConvertVideos(prefs.getBoolean(KEY_CONVERT_VIDEOS, false));
            config.setUseExternalPlayer(prefs.getBoolean(KEY_EXTERNAL_PLAYER, false));
            config.setConvertCodec(prefs.getInt(KEY_CONVERT_CODEC, 0));
        } else { // First time setup
            boolean convert, external = false;
            boolean notV7 = !Utils.isV7();
            if (OrcaApp.SDK < 5 || (OrcaApp.SDK < 11 && notV7)) {
                convert = true;
            } else {
                convert = false;
            }
            config.setConvertVideos(convert);
            config.setStreamPlayback(true);
            config.setUseExternalPlayer(external);
            config.setConvertCodec(0);
            SharedPreferences.Editor editor = prefs.edit();
            editor.putBoolean(KEY_CONVERT_VIDEOS, convert);
            editor.putBoolean(KEY_STREAM_PLAYBACK, true);
            editor.putBoolean(KEY_EXTERNAL_PLAYER, external);
            editor.putInt(KEY_CONVERT_CODEC, 0);
            editor.commit();
        }
    }

    public void resetToDefaults() {
        config = new Config();
        config.applyDefaults();
        loadBundledFallbackSnapshot(config);
        saveToPrefs();
    }

    /**
     * Reset only backend server instance lists to bundled defaults while preserving user settings.
     */
    public void resetInstancesToDefaults() {
        config.setInvidiousInstances(new ArrayList<String>());
        config.setYt2009Instances(new ArrayList<String>());
        config.setPipedInstances(new ArrayList<String>());
        config.setTypeTypeInstances(new ArrayList<String>());
        config.setYtApiLegacyInstances(new ArrayList<String>());
        if (!loadBundledFallbackSnapshot(config)) {
            for (int i = 0; i < Config.DEFAULT_INVIDIOUS_INSTANCES.length; i++) {
                config.getInvidiousInstances().add(Config.DEFAULT_INVIDIOUS_INSTANCES[i]);
            }
            for (int i = 0; i < Config.DEFAULT_PIPED_INSTANCES.length; i++) {
                config.getPipedInstances().add(Config.DEFAULT_PIPED_INSTANCES[i]);
            }
            config.getYtApiLegacyInstances().add(Config.DEFAULT_YTAPILEGACY_INSTANCE);
            config.setInstancesVersion(Config.DEFAULT_INSTANCES_VERSION);
        }
        saveToPrefs();
    }

    /**
     * Apply default instances if no instances are configured, or merge bundled Invidious/Piped
     * servers when upgrading an old v1 config that only stored the single legacy HTTP server.
     */
    public void ensureInstancesConfigured() {
        boolean allEmpty = config.getInvidiousInstances().isEmpty()
                && config.getYt2009Instances().isEmpty()
                && config.getPipedInstances().isEmpty()
                && config.getYtApiLegacyInstances().isEmpty()
                && config.getTypeTypeInstances().isEmpty();
        if (allEmpty) {
            config.applyDefaults();
            loadBundledFallbackSnapshot(config);
            saveToPrefs();
            return;
        }

        if (config.getInvidiousInstances().isEmpty()
                && config.getPipedInstances().isEmpty()
                && config.getInstancesVersion() < Config.DEFAULT_INSTANCES_VERSION) {
            InstancesVerifier.VerifiedInstancesPayload fallback = readBundledFallbackSnapshot();
            if (fallback != null) {
                if (config.getInvidiousInstances().isEmpty()) {
                    config.setInvidiousInstances(new ArrayList<String>(fallback.invidious));
                }
                if (config.getPipedInstances().isEmpty()) {
                    config.setPipedInstances(new ArrayList<String>(fallback.piped));
                }
                if (config.getTypeTypeInstances().isEmpty()) {
                    config.setTypeTypeInstances(new ArrayList<String>(fallback.typetype));
                }
                config.setInstancesVersion(Math.max(config.getInstancesVersion(), fallback.version));
            } else {
                for (int i = 0; i < Config.DEFAULT_INVIDIOUS_INSTANCES.length; i++) {
                    config.getInvidiousInstances().add(Config.DEFAULT_INVIDIOUS_INSTANCES[i]);
                }
                for (int i = 0; i < Config.DEFAULT_PIPED_INSTANCES.length; i++) {
                    config.getPipedInstances().add(Config.DEFAULT_PIPED_INSTANCES[i]);
                }
                config.setInstancesVersion(Config.DEFAULT_INSTANCES_VERSION);
            }
            saveToPrefs();
        }

        // v3 migration: configs saved before the TypeType backend existed keep their own
        // Invidious/Piped lists, so seed TypeType from the bundled snapshot instead of wiping them.
        if (config.getTypeTypeInstances().isEmpty()
                && config.getInstancesVersion() < Config.DEFAULT_INSTANCES_VERSION) {
            InstancesVerifier.VerifiedInstancesPayload bundled = readBundledFallbackSnapshot();
            if (bundled != null && !bundled.typetype.isEmpty()) {
                config.setTypeTypeInstances(new ArrayList<String>(bundled.typetype));
                config.setInstancesVersion(Math.max(config.getInstancesVersion(), bundled.version));
                saveToPrefs();
            }
        }

        // v4 migration: every host bundled up to v1.3.5 is dead, so strip them from saved
        // configs. Without this an upgrading install keeps sweeping them before it reaches
        // TypeType, which is the spinner this release removes.
        if (config.getInstancesVersion() < Config.DEFAULT_INSTANCES_VERSION) {
            InstancesVerifier.VerifiedInstancesPayload bundled = readBundledFallbackSnapshot();
            if (bundled != null) {
                pruneDeadHosts(config.getInvidiousInstances());
                pruneDeadHosts(config.getPipedInstances());
                pruneDeadHosts(config.getYt2009Instances());
                pruneDeadHosts(config.getYtApiLegacyInstances());
                if (!bundled.typetype.isEmpty()) {
                    if (config.getTypeTypeInstances().isEmpty()) {
                        config.setTypeTypeInstances(new ArrayList<String>(bundled.typetype));
                    } else if (!containsHost(config.getTypeTypeInstances(), bundled.typetype.get(0))) {
                        config.getTypeTypeInstances().add(0, bundled.typetype.get(0));
                    }
                }
                config.setInstancesVersion(Math.max(config.getInstancesVersion(), bundled.version));
                saveToPrefs();
            }
        }
    }

    /**
     * Removes hosts that shipped in the bundled lists up to v1.3.5 and are known dead.
     * Hosts the user added themselves are left alone.
     */
    private boolean pruneDeadHosts(List<String> hosts) {
        if (hosts == null) return false;
        boolean changed = false;
        for (int i = hosts.size() - 1; i >= 0; i--) {
            String host = hostPart(hosts.get(i));
            if (host == null) continue;
            for (int j = 0; j < Config.LEGACY_DEAD_HOSTS.length; j++) {
                if (Config.LEGACY_DEAD_HOSTS[j].equalsIgnoreCase(host)) {
                    hosts.remove(i);
                    changed = true;
                    break;
                }
            }
        }
        return changed;
    }

    private boolean containsHost(List<String> hosts, String host) {
        if (hosts == null || host == null) return false;
        String wanted = hostPart(host);
        for (int i = 0; i < hosts.size(); i++) {
            String entry = hostPart(hosts.get(i));
            if (entry != null && entry.equalsIgnoreCase(wanted)) return true;
        }
        return false;
    }

    /** Piped entries may carry a ",proxy" suffix; compare only the host part. */
    private String hostPart(String entry) {
        if (entry == null) return null;
        String trimmed = entry.trim();
        if (trimmed.length() == 0) return null;
        int comma = trimmed.indexOf(',');
        if (comma >= 0) trimmed = trimmed.substring(0, comma).trim();
        return trimmed;
    }

    private InstancesVerifier.VerifiedInstancesPayload readBundledFallbackSnapshot() {
        if (appContext == null) return null;
        InputStream in = null;
        try {
            in = appContext.getResources().openRawResource(R.raw.default_instances);
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            byte[] buf = new byte[2048];
            int n;
            while ((n = in.read(buf)) != -1) {
                baos.write(buf, 0, n);
            }
            String json = new String(baos.toByteArray(), StandardCharsets.UTF_8);
            return InstancesVerifier.parseBundledFallback(json);
        } catch (Exception ignored) {
            return null;
        } finally {
            if (in != null) {
                try { in.close(); } catch (Exception ignored) {}
            }
        }
    }

    private boolean loadBundledFallbackSnapshot(Config target) {
        InstancesVerifier.VerifiedInstancesPayload fallback = readBundledFallbackSnapshot();
        if (fallback == null) {
            return false;
        }
        target.setInvidiousInstances(new ArrayList<String>(fallback.invidious));
        target.setYt2009Instances(new ArrayList<String>(fallback.yt2009));
        target.setPipedInstances(new ArrayList<String>(fallback.piped));
        target.setTypeTypeInstances(new ArrayList<String>(fallback.typetype));
        target.setYtApiLegacyInstances(new ArrayList<String>(fallback.ytapilegacy));
        target.setInstancesVersion(fallback.version);
        return true;
    }

    private List<String> parseList(String value) {
        List<String> result = new ArrayList<String>();
        if (value == null || value.length() == 0) {
            return result;
        }
        String[] parts = value.split(SEPARATOR);
        for (int i = 0; i < parts.length; i++) {
            String trimmed = parts[i].trim();
            if (trimmed.length() > 0) {
                result.add(trimmed);
            }
        }
        return result;
    }

    private String joinList(List<String> list) {
        if (list == null || list.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < list.size(); i++) {
            if (i > 0) {
                sb.append(SEPARATOR);
            }
            sb.append(list.get(i));
        }
        return sb.toString();
    }
}