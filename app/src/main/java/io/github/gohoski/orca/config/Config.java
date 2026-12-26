package io.github.gohoski.orca.config;

import java.util.ArrayList;
import java.util.List;

/**
 * Created by opencode on 15.02.2026.
 * Data class holding user configuration settings.
 * Uses Java 1.5 compatible getters/setters (no Lombok/data classes).
 */
public class Config {
    public static final String DEFAULT_DOWNLOAD_FOLDER = "/sdcard/Download";
    public static final String DEFAULT_INSTANCES_UPDATE_URL =
            "https://raw.githubusercontent.com/malek-hassan-ashour/ORCA/main/instances.json";
    public static final String LEGACY_INSTANCES_UPDATE_URL = "http://144.31.189.129/notPipe.json";
    public static final String FALLBACK_INSTANCES_UPDATE_URL = LEGACY_INSTANCES_UPDATE_URL;
    public static final long DEFAULT_INSTANCES_VERSION = 4L;
    public static final String[] DEFAULT_INVIDIOUS_INSTANCES = new String[] {
            "https://inv.nadeko.net",
            "https://yewtu.be",
            "https://invidious.nerdvpn.de"
    };
    public static final String[] DEFAULT_PIPED_INSTANCES = new String[] {
            "https://pipedapi.kavin.rocks",
            "https://pipedapi-libre.kavin.rocks",
            "https://pipedapi.adminforge.de",
            "https://api.piped.private.coffee"
    };
    public static final String DEFAULT_YTAPILEGACY_INSTANCE = "http://45.132.96.44:2823";
    /**
     * Hosts that shipped in the bundled lists up to v1.3.5. Measured dead, 403, or API-disabled,
     * so an upgrading install strips them instead of sweeping them before reaching TypeType.
     */
    public static final String[] LEGACY_DEAD_HOSTS = new String[] {
            "https://yt.chocolatemoo53.com",
            "https://invidious.tiekoetter.com",
            "https://inv-ygg.nadeko.net",
            "https://inv.nadeko.ygg",
            "https://inv.nadeko.net",
            "https://invidious.nerdvpn.de",
            "https://api.piped.private.coffee",
            "https://pipedapi.kavin.rocks",
            "https://pipedapi.nosebs.ru",
            "https://pipedapi.owo.si",
            "https://pipedapi.ducks.party",
            "https://piped-api.codespace.cz",
            "https://pipedapi.reallyaweso.me",
            "https://pipedapi.darkness.services",
            "https://pipedapi.orangenet.cc",
            "https://api.piped.yt",
            "https://piped-api.privacy.com.de",
            "https://pipedapi.drgns.space",
            "https://pipedapi.adminforge.de",
            "https://pipedapi.leptons.xyz",
            "https://pipedapi-libre.kavin.rocks",
    };
    public static final String LANG_SYSTEM = "system";
    public static final String LANG_ENGLISH = "en";
    public static final String LANG_ARABIC = "ar";
    private List<String> invidiousInstances;
    private List<String> yt2009Instances;
    private List<String> pipedInstances;
    private List<String> ytApiLegacyInstances;
    private List<String> typetypeInstances;
    private String preferredQuality;
    private boolean updateInstancesFromUrl;
    private String instancesUpdateUrl;
    private int updateFrequency;
    private boolean useExternalPlayer;
    private boolean streamPlayback;
    private long lastUpdate;
    private boolean convertVideos;
    private int convertCodec;
    private boolean asyncSetVideoUri;
    private boolean fullscreenRotateLandscape;
    private String downloadFolder;
    private boolean hideShortsRecommendations;
    private boolean hideShortsSubscriptions;
    private int shortLengthSeconds;
    private boolean autoClearCache;
    private long lastCacheClear;
    private String language;
    private boolean shortsEnabled;
    private boolean shortsAutoplay;
    private boolean shortsPreloadNext;
    private boolean shortsDataSaver;
    private long instancesVersion;
    private boolean intelligencePersonalizedEnabled;
    private boolean intelligenceBehaviorAnalysisEnabled;

    public Config() {
        invidiousInstances = new ArrayList<String>();
        yt2009Instances = new ArrayList<String>();
        pipedInstances = new ArrayList<String>();
        ytApiLegacyInstances = new ArrayList<String>();
        typetypeInstances = new ArrayList<String>();
        fullscreenRotateLandscape = true;
        downloadFolder = DEFAULT_DOWNLOAD_FOLDER;
        language = LANG_SYSTEM;
        shortsEnabled = true;
        shortsAutoplay = true;
        shortsPreloadNext = true;
        shortsDataSaver = false;
        instancesVersion = 1L;
        intelligencePersonalizedEnabled = true;
        intelligenceBehaviorAnalysisEnabled = true;
//        hideShortsRecommendations = true;
//        hideShortsSubscriptions = true;
//        shortLengthSeconds = 90;
    }

    /**
     * Copy constructor for creating a defensive copy.
     */
    public Config(Config other) {
        invidiousInstances = new ArrayList<String>(other.invidiousInstances);
        yt2009Instances = new ArrayList<String>(other.yt2009Instances);
        pipedInstances = new ArrayList<String>(other.pipedInstances);
        ytApiLegacyInstances = new ArrayList<String>(other.ytApiLegacyInstances);
        typetypeInstances = new ArrayList<String>(other.typetypeInstances);
        preferredQuality = other.preferredQuality;
        updateInstancesFromUrl = other.updateInstancesFromUrl;
        instancesUpdateUrl = other.instancesUpdateUrl;
        updateFrequency = other.updateFrequency;
        useExternalPlayer = other.useExternalPlayer;
        streamPlayback = other.streamPlayback;
        lastUpdate = other.lastUpdate;
        convertVideos = other.convertVideos;
        convertCodec = other.convertCodec;
        asyncSetVideoUri = other.asyncSetVideoUri;
        fullscreenRotateLandscape = other.fullscreenRotateLandscape;
        downloadFolder = other.downloadFolder;
        hideShortsRecommendations = other.hideShortsRecommendations;
        hideShortsSubscriptions = other.hideShortsSubscriptions;
        shortLengthSeconds = other.shortLengthSeconds;
        autoClearCache = other.autoClearCache;
        lastCacheClear = other.lastCacheClear;
        language = other.language != null ? other.language : LANG_SYSTEM;
        shortsEnabled = other.shortsEnabled;
        shortsAutoplay = other.shortsAutoplay;
        shortsPreloadNext = other.shortsPreloadNext;
        shortsDataSaver = other.shortsDataSaver;
        instancesVersion = other.instancesVersion;
        intelligencePersonalizedEnabled = other.intelligencePersonalizedEnabled;
        intelligenceBehaviorAnalysisEnabled = other.intelligenceBehaviorAnalysisEnabled;
    }

    public List<String> getInvidiousInstances() {
        return invidiousInstances;
    }

    public void setInvidiousInstances(List<String> instances) {
        this.invidiousInstances = instances;
    }

    public List<String> getYt2009Instances() {
        return yt2009Instances;
    }

    public void setYt2009Instances(List<String> instances) {
        this.yt2009Instances = instances;
    }

    public List<String> getPipedInstances() {
        return pipedInstances;
    }

    public void setPipedInstances(List<String> instances) {
        this.pipedInstances = instances;
    }

    public List<String> getYtApiLegacyInstances() {
        return ytApiLegacyInstances;
    }

    public void setYtApiLegacyInstances(List<String> instances) {
        this.ytApiLegacyInstances = instances;
    }

    public List<String> getTypeTypeInstances() {
        return typetypeInstances;
    }

    public void setTypeTypeInstances(List<String> instances) {
        this.typetypeInstances = instances;
    }

    public String getPreferredQuality() {
        return preferredQuality;
    }

    public void setPreferredQuality(String quality) {
        this.preferredQuality = quality;
    }

    public boolean isUpdateInstancesFromUrl() {
        return updateInstancesFromUrl;
    }

    public void setUpdateInstancesFromUrl(boolean update) {
        this.updateInstancesFromUrl = update;
    }

    public String getInstancesUpdateUrl() {
        return instancesUpdateUrl;
    }

    public void setInstancesUpdateUrl(String url) {
        this.instancesUpdateUrl = url;
    }

    public int getUpdateFrequency() {
        return updateFrequency;
    }

    public void setUpdateFrequency(int frequency) {
        this.updateFrequency = frequency;
    }

    public boolean isUseExternalPlayer() {
        return useExternalPlayer;
    }

    public void setUseExternalPlayer(boolean external) {
        this.useExternalPlayer = external;
    }

    public boolean isStreamPlayback() {
        return streamPlayback;
    }

    public void setStreamPlayback(boolean stream) {
        this.streamPlayback = stream;
    }

    public long getLastUpdate() {
        return lastUpdate;
    }

    public void setLastUpdate(long lastUpdate) {
        this.lastUpdate = lastUpdate;
    }

    public boolean isConvertVideos() {
        return convertVideos;
    }

    public void setConvertVideos(boolean convertVideos) {
        this.convertVideos = convertVideos;
    }

    public int getConvertCodec() {
        return convertCodec;
    }

    public void setConvertCodec(int convertCodec) {
        this.convertCodec = convertCodec;
    }

    public boolean isAsyncSetVideoUri() {
        return asyncSetVideoUri;
    }

    public void setAsyncSetVideoUri(boolean asyncSetVideoUri) {
        this.asyncSetVideoUri = asyncSetVideoUri;
    }

    public boolean isFullscreenRotateLandscape() {
        return fullscreenRotateLandscape;
    }

    public void setFullscreenRotateLandscape(boolean rotate) {
        this.fullscreenRotateLandscape = rotate;
    }

    public String getDownloadFolder() {
        return downloadFolder;
    }

    public void setDownloadFolder(String folder) {
        this.downloadFolder = folder;
    }

    public boolean isHideShortsRecommendations() {
        return hideShortsRecommendations;
    }

    public void setHideShortsRecommendations(boolean hide) {
        this.hideShortsRecommendations = hide;
    }

    public boolean isHideShortsSubscriptions() {
        return hideShortsSubscriptions;
    }

    public void setHideShortsSubscriptions(boolean hide) {
        this.hideShortsSubscriptions = hide;
    }

    public int getShortLengthSeconds() {
        return shortLengthSeconds;
    }

    public void setShortLengthSeconds(int seconds) {
        this.shortLengthSeconds = seconds;
    }

    public boolean isAutoClearCache() {
        return autoClearCache;
    }

    public void setAutoClearCache(boolean autoClear) {
        this.autoClearCache = autoClear;
    }

    public long getLastCacheClear() {
        return lastCacheClear;
    }

    public void setLastCacheClear(long lastClear) {
        this.lastCacheClear = lastClear;
    }

    public String getLanguage() {
        return language != null ? language : LANG_SYSTEM;
    }

    public void setLanguage(String language) {
        this.language = language != null ? language : LANG_SYSTEM;
    }

    public boolean isShortsEnabled() {
        return shortsEnabled;
    }

    public void setShortsEnabled(boolean shortsEnabled) {
        this.shortsEnabled = shortsEnabled;
    }

    public boolean isShortsAutoplay() {
        return shortsAutoplay;
    }

    public void setShortsAutoplay(boolean shortsAutoplay) {
        this.shortsAutoplay = shortsAutoplay;
    }

    public boolean isShortsPreloadNext() {
        return shortsPreloadNext;
    }

    public void setShortsPreloadNext(boolean shortsPreloadNext) {
        this.shortsPreloadNext = shortsPreloadNext;
    }

    public boolean isShortsDataSaver() {
        return shortsDataSaver;
    }

    public void setShortsDataSaver(boolean shortsDataSaver) {
        this.shortsDataSaver = shortsDataSaver;
    }

    public long getInstancesVersion() {
        return instancesVersion;
    }

    public void setInstancesVersion(long instancesVersion) {
        this.instancesVersion = Math.max(0L, instancesVersion);
    }

    public boolean isIntelligencePersonalizedEnabled() {
        return intelligencePersonalizedEnabled;
    }

    public void setIntelligencePersonalizedEnabled(boolean enabled) {
        this.intelligencePersonalizedEnabled = enabled;
    }

    public boolean isIntelligenceBehaviorAnalysisEnabled() {
        return intelligenceBehaviorAnalysisEnabled;
    }

    public void setIntelligenceBehaviorAnalysisEnabled(boolean enabled) {
        this.intelligenceBehaviorAnalysisEnabled = enabled;
    }

    /**
     * Add default instances. Called by ConfigManager.ensureInstancesConfigured()
     * when instance lists are empty. Auto-update from remote URL starts disabled
     * until the owner publishes a signed instances.json + .sig matching the pinned key.
     */
    public void applyDefaults() {
        if (invidiousInstances.isEmpty()) {
            for (int i = 0; i < DEFAULT_INVIDIOUS_INSTANCES.length; i++) {
                invidiousInstances.add(DEFAULT_INVIDIOUS_INSTANCES[i]);
            }
        }
        if (pipedInstances.isEmpty()) {
            for (int i = 0; i < DEFAULT_PIPED_INSTANCES.length; i++) {
                pipedInstances.add(DEFAULT_PIPED_INSTANCES[i]);
            }
        }
        if (ytApiLegacyInstances.isEmpty()) {
            ytApiLegacyInstances.add(DEFAULT_YTAPILEGACY_INSTANCE);
        }

        updateInstancesFromUrl = false;
        instancesUpdateUrl = DEFAULT_INSTANCES_UPDATE_URL;
        instancesVersion = DEFAULT_INSTANCES_VERSION;
        updateFrequency = 1;
        streamPlayback = true;
        fullscreenRotateLandscape = true;
    }
}