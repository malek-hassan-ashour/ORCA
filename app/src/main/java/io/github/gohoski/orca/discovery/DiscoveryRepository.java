/*
 * ORCA — Android Video Client (based on notPipe)
 * Copyright © 2026 Malek Hassan Ashour. Licensed under GPL-3.0-only.
 * SPDX-License-Identifier: GPL-3.0-only
 */
package io.github.gohoski.orca.discovery;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import io.github.gohoski.orca.api.Manager;
import io.github.gohoski.orca.api.Metadata;
import io.github.gohoski.orca.api.RegionalMetadata;
import io.github.gohoski.orca.auth.AuthManager;
import io.github.gohoski.orca.auth.SubscriptionCache;
import io.github.gohoski.orca.data.RegionalPreferences;
import io.github.gohoski.orca.data.ShortVideoItem;
import io.github.gohoski.orca.data.VideoInfo;
import io.github.gohoski.orca.db.OrcaDatabaseManager;
import io.github.gohoski.orca.region.RegionDetector;

/**
 * Coordinates Regional Discovery, Global Trending fallbacks, SQLite caching,
 * local behavioral ranking, and verified ORCA Shorts loading.
 */
public class DiscoveryRepository {

    public static class DiscoveryFeedResult {
        public final List<VideoInfo> videos;
        public final RegionalPreferences preferences;
        public final boolean usedRegionalFeed;
        public final boolean usedGlobalFallback;
        public final String sourceLabel;

        public DiscoveryFeedResult(
                List<VideoInfo> videos,
                RegionalPreferences preferences,
                boolean usedRegionalFeed,
                boolean usedGlobalFallback,
                String sourceLabel) {
            this.videos = videos != null ? videos : new ArrayList<VideoInfo>();
            this.preferences = preferences;
            this.usedRegionalFeed = usedRegionalFeed;
            this.usedGlobalFallback = usedGlobalFallback;
            this.sourceLabel = sourceLabel != null ? sourceLabel : "";
        }
    }

    /**
     * Loads Home trending discovery combining regional trending (Invidious/Piped)
     * with global fallback (YtAPILegacy / Hype playlists) and local behavioral ranking.
     */
    public static DiscoveryFeedResult loadHomeDiscovery(Metadata fallbackMetadata) throws IOException {
        OrcaDatabaseManager db = OrcaDatabaseManager.isInitialized() ? OrcaDatabaseManager.getInstance() : null;
        RegionalPreferences prefs = db != null ? db.getRegionalPreferences() : RegionalPreferences.createDefault();
        String country = prefs.userCountry;

        List<VideoInfo> regionalList = new ArrayList<VideoInfo>();
        String[] sourceOut = new String[1];
        boolean usedRegional = false;
        boolean usedGlobal = false;

        if (prefs.regionalEnabled) {
            regionalList = Manager.getInstance().fetchRegionalTrending(country, RegionalMetadata.CATEGORY_TRENDING, sourceOut);
            if (!regionalList.isEmpty()) {
                usedRegional = true;
                if (db != null) {
                    db.cacheVideosAsync(regionalList, RegionalMetadata.CATEGORY_TRENDING,
                            sourceOut[0] != null ? sourceOut[0] : "regional", country, false);
                }
            } else if (db != null) {
                List<VideoInfo> cached = db.getCachedVideos(country, RegionalMetadata.CATEGORY_TRENDING, OrcaDatabaseManager.CACHE_TTL_MS);
                if (!cached.isEmpty()) {
                    regionalList = cached;
                    usedRegional = true;
                    sourceOut[0] = "cache";
                }
            }
        }

        List<VideoInfo> globalList = new ArrayList<VideoInfo>();
        if (prefs.globalEnabled && (regionalList.isEmpty() || regionalList.size() < 20)) {
            globalList = fetchGlobalTrending(fallbackMetadata);
            if (!globalList.isEmpty()) {
                usedGlobal = true;
                if (db != null) {
                    db.cacheVideosAsync(globalList, "global_trending", "global", "GLOBAL", false);
                }
            } else if (db != null && regionalList.isEmpty()) {
                List<VideoInfo> cachedGlobal = db.getCachedVideos("GLOBAL", "global_trending", OrcaDatabaseManager.CACHE_TTL_MS);
                if (!cachedGlobal.isEmpty()) {
                    globalList = cachedGlobal;
                    usedGlobal = true;
                }
            }
        }

        List<VideoInfo> merged = mergeUniqueVideos(regionalList, globalList);
        if (merged.isEmpty()) {
            throw new IOException("No discovery videos available");
        }

        List<VideoInfo> ranked = applyLocalRanking(merged, RegionalMetadata.CATEGORY_TRENDING);
        return new DiscoveryFeedResult(ranked, prefs, usedRegional, usedGlobal, sourceOut[0]);
    }

    /**
     * Fetches subsequent pages for the continuous Home feed using provider pagination.
     * Rotates honest category/trending search queries via RegionalMetadata backends.
     */
    public static List<VideoInfo> loadHomeDiscoveryPage(int page) throws IOException {
        if (page <= 1) {
            return new ArrayList<VideoInfo>();
        }
        OrcaDatabaseManager db = OrcaDatabaseManager.isInitialized() ? OrcaDatabaseManager.getInstance() : null;
        RegionalPreferences prefs = db != null ? db.getRegionalPreferences() : RegionalPreferences.createDefault();
        String country = prefs.userCountry;

        String[] discoveryQueries = new String[] {
                "trending", "music", "technology", "documentary", "science", "gaming"
        };
        int queryIdx = (page - 2) % discoveryQueries.length;
        int providerPage = ((page - 2) / discoveryQueries.length) + 1;
        String query = discoveryQueries[queryIdx];
        if (prefs.regionalEnabled && country != null && country.length() == 2 && queryIdx == 0) {
            query = "trending " + country;
        }
        List<VideoInfo> batch = Manager.getInstance().searchWithSortPage(
                query, RegionalMetadata.SORT_TRENDING, country, providerPage);
        if (batch == null || batch.isEmpty()) {
            return new ArrayList<VideoInfo>();
        }
        return applyLocalRanking(batch, RegionalMetadata.CATEGORY_TRENDING);
    }

    /**
     * Loads Explore feed for a chosen category and sort mode honestly:
     * - local_trending -> RegionalMetadata.getRegionalTrending(country, "trending") or global fallback
     * - global_trending -> YtApiLegacy / Hype playlists
     * - music / gaming / movies -> RegionalMetadata.getRegionalTrending(country, category) or sorted search
     * - tech -> sorted search with explicit query
     */
    public static DiscoveryFeedResult loadExploreFeed(
            String countryCode,
            String categoryKey,
            String sortBy,
            boolean forceRefresh,
            Metadata fallbackMetadata) throws IOException {
        OrcaDatabaseManager db = OrcaDatabaseManager.isInitialized() ? OrcaDatabaseManager.getInstance() : null;
        RegionalPreferences prefs = RegionDetector.getActivePreferences();
        String activeCountry = (countryCode != null && countryCode.length() == 2) ? countryCode : prefs.userCountry;

        if (db != null && !forceRefresh && RegionalMetadata.SORT_TRENDING.equals(sortBy)) {
            String cacheCountry = "global_trending".equals(categoryKey) ? "GLOBAL" : activeCountry;
            List<VideoInfo> cached = db.getCachedVideos(cacheCountry, categoryKey, OrcaDatabaseManager.CACHE_TTL_MS);
            if (!cached.isEmpty()) {
                boolean isReg = !"global_trending".equals(categoryKey);
                return new DiscoveryFeedResult(
                        applyLocalRanking(cached, categoryKey),
                        prefs, isReg, !isReg, "cache");
            }
        }

        List<VideoInfo> items = new ArrayList<VideoInfo>();
        String[] sourceOut = new String[1];
        boolean usedRegional = false;
        boolean usedGlobal = false;

        if ("global_trending".equals(categoryKey)) {
            items = fetchGlobalTrending(fallbackMetadata);
            usedGlobal = !items.isEmpty();
            if (db != null && !items.isEmpty()) {
                db.cacheVideosAsync(items, "global_trending", "global", "GLOBAL", false);
            }
        } else if ("tech".equals(categoryKey)) {
            items = Manager.getInstance().searchWithSort("technology review", sortBy, activeCountry);
            usedRegional = true;
            if (db != null && !items.isEmpty() && RegionalMetadata.SORT_TRENDING.equals(sortBy)) {
                db.cacheVideosAsync(items, categoryKey, "search", activeCountry, false);
            }
        } else if (RegionalMetadata.SORT_NEWEST.equals(sortBy) || RegionalMetadata.SORT_MOST_VIEWED.equals(sortBy)) {
            String query = mapCategoryToSearchQuery(categoryKey, activeCountry);
            items = Manager.getInstance().searchWithSort(query, sortBy, activeCountry);
            usedRegional = true;
        } else {
            // Trending for local_trending, music, gaming, movies
            String apiCategory = "local_trending".equals(categoryKey) ? RegionalMetadata.CATEGORY_TRENDING : categoryKey;
            items = Manager.getInstance().fetchRegionalTrending(activeCountry, apiCategory, sourceOut);
            usedRegional = !items.isEmpty();
            if (items.isEmpty()) {
                if ("local_trending".equals(categoryKey)) {
                    items = fetchGlobalTrending(fallbackMetadata);
                    usedGlobal = !items.isEmpty();
                } else {
                    items = Manager.getInstance().searchWithSort(
                            mapCategoryToSearchQuery(categoryKey, activeCountry),
                            RegionalMetadata.SORT_TRENDING,
                            activeCountry);
                    usedRegional = !items.isEmpty();
                }
            }
            if (db != null && !items.isEmpty()) {
                db.cacheVideosAsync(
                        items,
                        categoryKey,
                        sourceOut[0] != null ? sourceOut[0] : (usedGlobal ? "global" : "regional"),
                        usedGlobal && !usedRegional ? "GLOBAL" : activeCountry,
                        false);
            }
        }

        if (RegionalMetadata.SORT_TRENDING.equals(sortBy)) {
            items = applyLocalRanking(items, categoryKey);
        }

        return new DiscoveryFeedResult(items, prefs, usedRegional, usedGlobal, sourceOut[0]);
    }

    public static List<ShortVideoItem> loadShorts(int page) throws IOException {
        RegionalPreferences prefs = RegionDetector.getActivePreferences();
        OrcaDatabaseManager db = OrcaDatabaseManager.isInitialized() ? OrcaDatabaseManager.getInstance() : null;
        List<ShortVideoItem> items = new ArrayList<ShortVideoItem>();
        IOException networkError = null;
        try {
            List<ShortVideoItem> fetched = Manager.getInstance().fetchShortsCandidates(prefs.userCountry, page);
            if (fetched != null) {
                items.addAll(fetched);
            }
        } catch (IOException e) {
            networkError = e;
        }

        if (!items.isEmpty()) {
            if (db != null) {
                List<VideoInfo> videos = new ArrayList<VideoInfo>(items.size());
                for (int i = 0; i < items.size(); i++) {
                    videos.add(items.get(i).video);
                }
                db.cacheVideosAsync(videos, "shorts", "shorts", prefs.userCountry, true);
            }
            return items;
        }

        if (page <= 1 && db != null) {
            List<VideoInfo> cached = db.getCachedVideos(prefs.userCountry, "shorts", OrcaDatabaseManager.CACHE_TTL_MS);
            if (cached.isEmpty()) {
                cached = db.getCachedVideos("GLOBAL", "shorts", OrcaDatabaseManager.CACHE_TTL_MS);
            }
            List<ShortVideoItem> verifiedCache = new ArrayList<ShortVideoItem>();
            for (int i = 0; i < cached.size(); i++) {
                ShortVideoItem verified = ShortsDetector.verifyCandidate(
                        cached.get(i), false, "", true, prefs.userCountry, "cache");
                if (verified != null) {
                    verifiedCache.add(verified);
                }
            }
            if (!verifiedCache.isEmpty()) {
                return ShortsDetector.deduplicate(verifiedCache);
            }
        }

        if (networkError != null) {
            throw networkError;
        }
        return items;
    }

    public static List<VideoInfo> applyLocalRanking(List<VideoInfo> videos, String category) {
        if (!OrcaDatabaseManager.isInitialized() || videos == null || videos.size() <= 1) {
            return videos != null ? videos : new ArrayList<VideoInfo>();
        }
        OrcaDatabaseManager db = OrcaDatabaseManager.getInstance();
        List<OrcaDatabaseManager.WatchHistoryEntry> history = db.getRecentWatchHistory(100);
        List<OrcaDatabaseManager.InteractionEntry> interactions = db.getRecentInteractions(150);
        List<String> searches = db.getRecentSearchQueries(30);
        Set<String> subs = new HashSet<String>();
        try {
            if (AuthManager.getInstance().isLoggedIn()) {
                List<String> cached = SubscriptionCache.get(AuthManager.getInstance().getAccount());
                if (cached != null) subs.addAll(cached);
            }
        } catch (Exception ignored) {}

        RecommendationRanker.UserBehaviorProfile profile =
                RecommendationRanker.buildProfile(history, interactions, searches, subs);
        return RecommendationRanker.rankVideos(videos, category, profile);
    }

    private static List<VideoInfo> fetchGlobalTrending(Metadata fallbackMetadata) {
        try {
            Metadata popular = Manager.getInstance().getPopularMetadata();
            if (popular != null) {
                List<VideoInfo> list = popular.getPopularVideos();
                if (list != null && !list.isEmpty()) return list;
            }
        } catch (Exception ignored) {}

        try {
            Metadata meta = fallbackMetadata != null ? fallbackMetadata : Manager.getInstance().getMetadata();
            if (meta != null) {
                List<VideoInfo> list = meta.getPopularVideos();
                if (list != null && !list.isEmpty()) return list;
            }
        } catch (Exception ignored) {}

        return new ArrayList<VideoInfo>();
    }

    private static List<VideoInfo> mergeUniqueVideos(List<VideoInfo> primary, List<VideoInfo> secondary) {
        Map<String, VideoInfo> merged = new LinkedHashMap<String, VideoInfo>();
        if (primary != null) {
            for (int i = 0; i < primary.size(); i++) {
                VideoInfo v = primary.get(i);
                if (v != null && v.id != null && v.id.length() > 0 && !merged.containsKey(v.id)) {
                    merged.put(v.id, v);
                }
            }
        }
        if (secondary != null) {
            for (int i = 0; i < secondary.size(); i++) {
                VideoInfo v = secondary.get(i);
                if (v != null && v.id != null && v.id.length() > 0 && !merged.containsKey(v.id)) {
                    merged.put(v.id, v);
                }
            }
        }
        return new ArrayList<VideoInfo>(merged.values());
    }

    private static String mapCategoryToSearchQuery(String categoryKey, String countryCode) {
        if (RegionalMetadata.CATEGORY_MUSIC.equals(categoryKey)) return "music";
        if (RegionalMetadata.CATEGORY_GAMING.equals(categoryKey)) return "gaming";
        if (RegionalMetadata.CATEGORY_MOVIES.equals(categoryKey)) return "movies trailers";
        if ("tech".equals(categoryKey)) return "technology";
        return "trending " + (countryCode != null ? countryCode : "");
    }
}
