/*
 * ORCA — Android Video Client (based on notPipe)
 * Copyright © 2026 Malek Hassan Ashour. Licensed under GPL-3.0-only.
 * SPDX-License-Identifier: GPL-3.0-only
 */
package io.github.gohoski.orca.db;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import io.github.gohoski.orca.data.DownloadRecord;
import io.github.gohoski.orca.data.LocalSubscription;
import io.github.gohoski.orca.data.RegionalPreferences;
import io.github.gohoski.orca.data.VideoInfo;
import io.github.gohoski.orca.discovery.ShortsDetector;

/**
 * Thread-safe local SQLite data access manager for Regional Discovery,
 * video metadata caching, watch history signals, user interactions, and searches.
 */
public class OrcaDatabaseManager {
    public static final long CACHE_TTL_MS = 3L * 60L * 60L * 1000L; // 3 hours

    public static final String INTERACTION_LIKE = "like";
    public static final String INTERACTION_DISLIKE = "dislike";
    public static final String INTERACTION_SHARE = "share";
    public static final String INTERACTION_SUBSCRIBE = "subscribe";
    public static final String INTERACTION_SAVE = "save";

    private static OrcaDatabaseManager instance;
    private final OrcaDatabaseHelper helper;
    private final ExecutorService writeExecutor;

    public static class WatchHistoryEntry {
        public final String videoId;
        public final String title;
        public final String channel;
        public final String category;
        public final long watchedAt;
        public final long watchDurationSeconds;
        public final float completionPercentage;

        public WatchHistoryEntry(
                String videoId,
                String title,
                String channel,
                String category,
                long watchedAt,
                long watchDurationSeconds,
                float completionPercentage) {
            this.videoId = videoId;
            this.title = title;
            this.channel = channel;
            this.category = category;
            this.watchedAt = watchedAt;
            this.watchDurationSeconds = watchDurationSeconds;
            this.completionPercentage = completionPercentage;
        }
    }

    public static class InteractionEntry {
        public final String videoId;
        public final String interactionType;
        public final String channel;
        public final String category;
        public final long createdAt;

        public InteractionEntry(
                String videoId,
                String interactionType,
                String channel,
                String category,
                long createdAt) {
            this.videoId = videoId;
            this.interactionType = interactionType;
            this.channel = channel;
            this.category = category;
            this.createdAt = createdAt;
        }
    }

    public OrcaDatabaseManager(Context context, String dbName) {
        this.helper = new OrcaDatabaseHelper(context.getApplicationContext(), dbName);
        this.writeExecutor = Executors.newSingleThreadExecutor();
    }

    private OrcaDatabaseManager(Context context) {
        this(context, OrcaDatabaseHelper.DATABASE_NAME);
    }

    public static synchronized void init(Context context) {
        if (instance == null) {
            instance = new OrcaDatabaseManager(context);
        }
    }

    public static synchronized OrcaDatabaseManager getInstance() {
        if (instance == null) {
            throw new IllegalStateException("OrcaDatabaseManager.init(Context) must be called first!");
        }
        return instance;
    }

    public static synchronized boolean isInitialized() {
        return instance != null;
    }

    public OrcaDatabaseHelper getHelper() {
        return helper;
    }

    // --- Regional Preferences ---

    public RegionalPreferences getRegionalPreferences() {
        SQLiteDatabase db = helper.getReadableDatabase();
        Cursor cursor = null;
        try {
            cursor = db.rawQuery(
                    "SELECT user_country, country_name, detection_source, auto_detect, "
                            + "regional_enabled, global_enabled, last_updated "
                            + "FROM " + OrcaDatabaseHelper.TABLE_REGIONAL_PREFS + " WHERE id = 1",
                    null);
            if (cursor.moveToFirst()) {
                return new RegionalPreferences(
                        cursor.getString(0),
                        cursor.getString(1),
                        cursor.getString(2),
                        cursor.getInt(3) == 1,
                        cursor.getInt(4) == 1,
                        cursor.getInt(5) == 1,
                        cursor.getLong(6)
                );
            }
            return RegionalPreferences.createDefault();
        } finally {
            if (cursor != null) {
                cursor.close();
            }
        }
    }

    public boolean hasRegionalPreferencesRecord() {
        SQLiteDatabase db = helper.getReadableDatabase();
        Cursor cursor = null;
        try {
            cursor = db.rawQuery(
                    "SELECT COUNT(*) FROM " + OrcaDatabaseHelper.TABLE_REGIONAL_PREFS + " WHERE id = 1",
                    null);
            return cursor.moveToFirst() && cursor.getInt(0) > 0;
        } finally {
            if (cursor != null) {
                cursor.close();
            }
        }
    }

    public void saveRegionalPreferences(final RegionalPreferences prefs) {
        if (prefs == null) return;
        ContentValues cv = new ContentValues();
        cv.put("id", 1);
        cv.put("user_country", prefs.userCountry);
        cv.put("country_name", prefs.countryName);
        cv.put("detection_source", prefs.detectionSource);
        cv.put("auto_detect", prefs.autoDetect ? 1 : 0);
        cv.put("regional_enabled", prefs.regionalEnabled ? 1 : 0);
        cv.put("global_enabled", prefs.globalEnabled ? 1 : 0);
        cv.put("last_updated", prefs.lastUpdated);

        SQLiteDatabase db = helper.getWritableDatabase();
        db.insertWithOnConflict(
                OrcaDatabaseHelper.TABLE_REGIONAL_PREFS,
                null,
                cv,
                SQLiteDatabase.CONFLICT_REPLACE);
    }

    public void saveRegionalPreferencesAsync(final RegionalPreferences prefs) {
        if (prefs == null) return;
        writeExecutor.execute(new Runnable() {
            @Override
            public void run() {
                saveRegionalPreferences(prefs);
            }
        });
    }

    // --- Video Cache ---

    public void cacheVideos(
            List<VideoInfo> videos,
            String category,
            String source,
            String countryCode,
            boolean isShort) {
        if (videos == null || videos.isEmpty()) return;
        String safeCategory = category != null && category.length() > 0 ? category : "trending";
        String safeSource = source != null && source.length() > 0 ? source : "unknown";
        String safeCountry = countryCode != null && countryCode.length() > 0 ? countryCode : "GLOBAL";
        long now = System.currentTimeMillis();

        SQLiteDatabase db = helper.getWritableDatabase();
        db.beginTransaction();
        try {
            for (int i = 0; i < videos.size(); i++) {
                VideoInfo v = videos.get(i);
                if (v == null || v.id == null || v.id.length() == 0) continue;
                ContentValues cv = new ContentValues();
                cv.put("video_id", v.id);
                cv.put("title", v.title != null ? v.title : "");
                cv.put("thumbnail", v.thumbnail != null ? v.thumbnail : "");
                cv.put("channel", v.channel != null ? v.channel : "");
                cv.put("channel_id", v.channelId != null ? v.channelId : "");
                cv.put("duration", v.duration != null ? v.duration : "");
                cv.put("duration_seconds", ShortsDetector.parseDurationSeconds(v.duration));
                cv.put("views", v.views);
                cv.put("published_at", v.publishedAt != null ? v.publishedAt.getTime() : 0L);
                cv.put("category", safeCategory);
                cv.put("source", safeSource);
                cv.put("country_code", safeCountry);
                cv.put("is_short", isShort ? 1 : 0);
                cv.put("cached_at", now);
                db.insertWithOnConflict(
                        OrcaDatabaseHelper.TABLE_VIDEO_CACHE,
                        null,
                        cv,
                        SQLiteDatabase.CONFLICT_REPLACE);
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    public void cacheVideosAsync(
            final List<VideoInfo> videos,
            final String category,
            final String source,
            final String countryCode,
            final boolean isShort) {
        if (videos == null || videos.isEmpty()) return;
        final List<VideoInfo> copy = new ArrayList<VideoInfo>(videos);
        writeExecutor.execute(new Runnable() {
            @Override
            public void run() {
                cacheVideos(copy, category, source, countryCode, isShort);
            }
        });
    }

    public List<VideoInfo> getCachedVideos(String countryCode, String category, long maxAgeMs) {
        List<VideoInfo> result = new ArrayList<VideoInfo>();
        String safeCountry = countryCode != null && countryCode.length() > 0 ? countryCode : "GLOBAL";
        String safeCategory = category != null && category.length() > 0 ? category : "trending";
        long minTimestamp = maxAgeMs > 0 ? (System.currentTimeMillis() - maxAgeMs) : 0L;

        SQLiteDatabase db = helper.getReadableDatabase();
        Cursor cursor = null;
        try {
            cursor = db.rawQuery(
                    "SELECT video_id, title, thumbnail, channel, channel_id, duration, views, published_at "
                            + "FROM " + OrcaDatabaseHelper.TABLE_VIDEO_CACHE
                            + " WHERE country_code = ? AND category = ? AND cached_at >= ?"
                            + " ORDER BY id ASC",
                    new String[] { safeCountry, safeCategory, String.valueOf(minTimestamp) });
            while (cursor.moveToNext()) {
                long publishedMs = cursor.getLong(7);
                Date published = publishedMs > 0 ? new Date(publishedMs) : null;
                result.add(new VideoInfo(
                        cursor.getString(0),
                        cursor.getString(1),
                        cursor.getString(2),
                        cursor.getString(3),
                        "",
                        cursor.getString(4),
                        cursor.getString(5),
                        cursor.getLong(6),
                        published
                ));
            }
        } finally {
            if (cursor != null) {
                cursor.close();
            }
        }
        return result;
    }

    public int pruneExpiredVideoCache(long maxAgeMs) {
        long cutoff = System.currentTimeMillis() - maxAgeMs;
        SQLiteDatabase db = helper.getWritableDatabase();
        return db.delete(
                OrcaDatabaseHelper.TABLE_VIDEO_CACHE,
                "cached_at < ?",
                new String[] { String.valueOf(cutoff) });
    }

    public int clearVideoCache() {
        SQLiteDatabase db = helper.getWritableDatabase();
        return db.delete(OrcaDatabaseHelper.TABLE_VIDEO_CACHE, null, null);
    }

    // --- Watch History ---

    public void recordWatchProgress(
            String videoId,
            String title,
            String channel,
            String category,
            long watchDurationSeconds,
            float completionPercentage) {
        if (videoId == null || videoId.trim().length() == 0) return;
        float clampedPct = Math.max(0f, Math.min(100f, completionPercentage));
        long safeDuration = Math.max(0L, watchDurationSeconds);

        ContentValues cv = new ContentValues();
        cv.put("video_id", videoId.trim());
        cv.put("title", title != null ? title : "");
        cv.put("channel", channel != null ? channel : "");
        cv.put("category", category != null ? category : "");
        cv.put("watched_at", System.currentTimeMillis());
        cv.put("watch_duration", safeDuration);
        cv.put("completion_percentage", clampedPct);

        SQLiteDatabase db = helper.getWritableDatabase();
        db.insertWithOnConflict(
                OrcaDatabaseHelper.TABLE_WATCH_HISTORY,
                null,
                cv,
                SQLiteDatabase.CONFLICT_REPLACE);
    }

    public void recordWatchProgressAsync(
            final String videoId,
            final String title,
            final String channel,
            final String category,
            final long watchDurationSeconds,
            final float completionPercentage) {
        if (videoId == null || videoId.trim().length() == 0) return;
        writeExecutor.execute(new Runnable() {
            @Override
            public void run() {
                recordWatchProgress(videoId, title, channel, category, watchDurationSeconds, completionPercentage);
            }
        });
    }

    public List<WatchHistoryEntry> getRecentWatchHistory(int limit) {
        List<WatchHistoryEntry> list = new ArrayList<WatchHistoryEntry>();
        SQLiteDatabase db = helper.getReadableDatabase();
        Cursor cursor = null;
        try {
            cursor = db.rawQuery(
                    "SELECT video_id, title, channel, category, watched_at, watch_duration, completion_percentage "
                            + "FROM " + OrcaDatabaseHelper.TABLE_WATCH_HISTORY
                            + " ORDER BY watched_at DESC LIMIT ?",
                    new String[] { String.valueOf(Math.max(1, limit)) });
            while (cursor.moveToNext()) {
                list.add(new WatchHistoryEntry(
                        cursor.getString(0),
                        cursor.getString(1),
                        cursor.getString(2),
                        cursor.getString(3),
                        cursor.getLong(4),
                        cursor.getLong(5),
                        cursor.getFloat(6)
                ));
            }
        } finally {
            if (cursor != null) {
                cursor.close();
            }
        }
        return list;
    }

    /**
     * Persists exact playback position in milliseconds without erasing metadata columns.
     */
    public void savePlaybackPosition(
            String videoId,
            String title,
            String channel,
            String category,
            long positionMs,
            long durationMs) {
        if (videoId == null || videoId.trim().length() == 0) return;
        String safeId = videoId.trim();
        long safePos = Math.max(0L, positionMs);
        long safeDur = Math.max(0L, durationMs);
        if (safeDur > 0L && safePos > safeDur) {
            safePos = safeDur;
        }
        // If user essentially finished the video (>=97% or within last 3 seconds), reset resume point to 0
        long storedPos = safePos;
        float completionPct = 0f;
        if (safeDur > 0L) {
            completionPct = Math.max(0f, Math.min(100f, (safePos * 100f) / safeDur));
            if (completionPct >= 97f || (safeDur > 10000L && safeDur - safePos <= 3000L)) {
                storedPos = 0L;
                completionPct = 100f;
            }
        }

        ContentValues cv = new ContentValues();
        cv.put("video_id", safeId);
        cv.put("title", title != null ? title : "");
        cv.put("channel", channel != null ? channel : "");
        cv.put("category", category != null ? category : "");
        cv.put("watched_at", System.currentTimeMillis());
        cv.put("watch_duration", safePos / 1000L);
        cv.put("completion_percentage", completionPct);
        cv.put("position_ms", storedPos);
        cv.put("duration_ms", safeDur);

        SQLiteDatabase db = helper.getWritableDatabase();
        db.insertWithOnConflict(
                OrcaDatabaseHelper.TABLE_WATCH_HISTORY,
                null,
                cv,
                SQLiteDatabase.CONFLICT_REPLACE);
    }

    public void savePlaybackPositionAsync(
            final String videoId,
            final String title,
            final String channel,
            final String category,
            final long positionMs,
            final long durationMs) {
        if (videoId == null || videoId.trim().length() == 0) return;
        writeExecutor.execute(new Runnable() {
            @Override
            public void run() {
                savePlaybackPosition(videoId, title, channel, category, positionMs, durationMs);
            }
        });
    }

    public long getSavedPlaybackPositionMs(String videoId) {
        if (videoId == null || videoId.trim().length() == 0) return 0L;
        SQLiteDatabase db = helper.getReadableDatabase();
        Cursor cursor = null;
        try {
            cursor = db.rawQuery(
                    "SELECT position_ms FROM " + OrcaDatabaseHelper.TABLE_WATCH_HISTORY
                            + " WHERE video_id = ? LIMIT 1",
                    new String[] { videoId.trim() });
            if (cursor.moveToFirst()) {
                return Math.max(0L, cursor.getLong(0));
            }
            return 0L;
        } finally {
            if (cursor != null) {
                cursor.close();
            }
        }
    }

    public void clearPlaybackPosition(String videoId) {
        if (videoId == null || videoId.trim().length() == 0) return;
        ContentValues cv = new ContentValues();
        cv.put("position_ms", 0L);
        SQLiteDatabase db = helper.getWritableDatabase();
        db.update(
                OrcaDatabaseHelper.TABLE_WATCH_HISTORY,
                cv,
                "video_id = ?",
                new String[] { videoId.trim() });
    }

    // --- User Interactions ---

    public void recordInteraction(String videoId, String interactionType, String channel, String category) {
        if (videoId == null || videoId.trim().length() == 0) return;
        if (interactionType == null || interactionType.trim().length() == 0) return;
        ContentValues cv = new ContentValues();
        cv.put("video_id", videoId.trim());
        cv.put("interaction_type", interactionType.trim());
        cv.put("channel", channel != null ? channel : "");
        cv.put("category", category != null ? category : "");
        cv.put("created_at", System.currentTimeMillis());

        SQLiteDatabase db = helper.getWritableDatabase();
        db.insertWithOnConflict(
                OrcaDatabaseHelper.TABLE_USER_INTERACTIONS,
                null,
                cv,
                SQLiteDatabase.CONFLICT_REPLACE);
    }

    public void removeInteraction(String videoId, String interactionType) {
        if (videoId == null || interactionType == null) return;
        SQLiteDatabase db = helper.getWritableDatabase();
        db.delete(
                OrcaDatabaseHelper.TABLE_USER_INTERACTIONS,
                "video_id = ? AND interaction_type = ?",
                new String[] { videoId.trim(), interactionType.trim() });
    }

    public void recordInteractionAsync(
            final String videoId,
            final String interactionType,
            final String channel,
            final String category) {
        if (videoId == null || interactionType == null) return;
        writeExecutor.execute(new Runnable() {
            @Override
            public void run() {
                recordInteraction(videoId, interactionType, channel, category);
            }
        });
    }

    public void removeInteractionAsync(final String videoId, final String interactionType) {
        if (videoId == null || interactionType == null) return;
        writeExecutor.execute(new Runnable() {
            @Override
            public void run() {
                removeInteraction(videoId, interactionType);
            }
        });
    }

    public boolean hasInteraction(String videoId, String interactionType) {
        if (videoId == null || interactionType == null) return false;
        SQLiteDatabase db = helper.getReadableDatabase();
        Cursor cursor = null;
        try {
            cursor = db.rawQuery(
                    "SELECT COUNT(*) FROM " + OrcaDatabaseHelper.TABLE_USER_INTERACTIONS
                            + " WHERE video_id = ? AND interaction_type = ?",
                    new String[] { videoId.trim(), interactionType.trim() });
            return cursor.moveToFirst() && cursor.getInt(0) > 0;
        } finally {
            if (cursor != null) {
                cursor.close();
            }
        }
    }

    public List<InteractionEntry> getRecentInteractions(int limit) {
        List<InteractionEntry> list = new ArrayList<InteractionEntry>();
        SQLiteDatabase db = helper.getReadableDatabase();
        Cursor cursor = null;
        try {
            cursor = db.rawQuery(
                    "SELECT video_id, interaction_type, channel, category, created_at "
                            + "FROM " + OrcaDatabaseHelper.TABLE_USER_INTERACTIONS
                            + " ORDER BY created_at DESC LIMIT ?",
                    new String[] { String.valueOf(Math.max(1, limit)) });
            while (cursor.moveToNext()) {
                list.add(new InteractionEntry(
                        cursor.getString(0),
                        cursor.getString(1),
                        cursor.getString(2),
                        cursor.getString(3),
                        cursor.getLong(4)
                ));
            }
        } finally {
            if (cursor != null) {
                cursor.close();
            }
        }
        return list;
    }

    public Map<String, Integer> getInteractionWeightsByVideo() {
        Map<String, Integer> map = new HashMap<String, Integer>();
        List<InteractionEntry> entries = getRecentInteractions(200);
        for (int i = 0; i < entries.size(); i++) {
            InteractionEntry entry = entries.get(i);
            Integer current = map.get(entry.videoId);
            int score = current != null ? current : 0;
            if (INTERACTION_LIKE.equals(entry.interactionType)) score += 3;
            else if (INTERACTION_SHARE.equals(entry.interactionType)) score += 4;
            else if (INTERACTION_SAVE.equals(entry.interactionType)) score += 3;
            else if (INTERACTION_SUBSCRIBE.equals(entry.interactionType)) score += 4;
            else if (INTERACTION_DISLIKE.equals(entry.interactionType)) score -= 5;
            map.put(entry.videoId, score);
        }
        return map;
    }

    // --- Search History ---

    public void recordSearchQuery(String query) {
        if (query == null) return;
        String normalized = query.trim();
        if (normalized.length() == 0) return;

        ContentValues cv = new ContentValues();
        cv.put("query", normalized);
        cv.put("searched_at", System.currentTimeMillis());

        SQLiteDatabase db = helper.getWritableDatabase();
        db.insertWithOnConflict(
                OrcaDatabaseHelper.TABLE_SEARCH_HISTORY,
                null,
                cv,
                SQLiteDatabase.CONFLICT_REPLACE);
    }

    public void recordSearchQueryAsync(final String query) {
        if (query == null || query.trim().length() == 0) return;
        writeExecutor.execute(new Runnable() {
            @Override
            public void run() {
                recordSearchQuery(query);
            }
        });
    }

    public List<String> getRecentSearchQueries(int limit) {
        List<String> queries = new ArrayList<String>();
        SQLiteDatabase db = helper.getReadableDatabase();
        Cursor cursor = null;
        try {
            cursor = db.rawQuery(
                    "SELECT query FROM " + OrcaDatabaseHelper.TABLE_SEARCH_HISTORY
                            + " ORDER BY searched_at DESC LIMIT ?",
                    new String[] { String.valueOf(Math.max(1, limit)) });
            while (cursor.moveToNext()) {
                String q = cursor.getString(0);
                if (q != null && q.length() > 0) {
                    queries.add(q);
                }
            }
        } finally {
            if (cursor != null) {
                cursor.close();
            }
        }
        return queries;
    }

    public int countRows(String table) {
        SQLiteDatabase db = helper.getReadableDatabase();
        Cursor cursor = null;
        try {
            cursor = db.rawQuery("SELECT COUNT(*) FROM " + table, null);
            return cursor.moveToFirst() ? cursor.getInt(0) : 0;
        } finally {
            if (cursor != null) {
                cursor.close();
            }
        }
    }

    // --- Local Channel Subscriptions ---

    public void addLocalSubscription(LocalSubscription sub) {
        if (sub == null || sub.channelId.trim().length() == 0) return;
        String id = sub.channelId.trim();
        long now = System.currentTimeMillis();
        ContentValues cv = new ContentValues();
        cv.put("channel_id", id);
        cv.put("channel_name", sub.channelName != null && sub.channelName.length() > 0
                ? sub.channelName : id);
        cv.put("avatar_url", sub.avatarUrl != null ? sub.avatarUrl : "");
        cv.put("subscriber_count", sub.subscriberCount);
        cv.put("subscribed_at", sub.subscribedAt > 0 ? sub.subscribedAt : now);
        cv.put("is_active", sub.isActive ? 1 : 0);
        cv.put("last_fetched_at", sub.lastFetchedAt);
        cv.put("excluded_from_recs", sub.excludedFromRecs ? 1 : 0);
        cv.put("description", sub.description != null ? sub.description : "");
        cv.put("last_updated_at", sub.lastUpdatedAt > 0 ? sub.lastUpdatedAt : now);

        SQLiteDatabase db = helper.getWritableDatabase();
        db.insertWithOnConflict(
                OrcaDatabaseHelper.TABLE_LOCAL_SUBSCRIPTIONS,
                null,
                cv,
                SQLiteDatabase.CONFLICT_REPLACE);
    }

    /**
     * Soft-unsubscribe keeps the channel record (with is_active = 0) so watch history
     * and recommendation exclusions remain intact across resubscriptions.
     */
    public void deactivateLocalSubscription(String channelId) {
        if (channelId == null || channelId.trim().length() == 0) return;
        ContentValues cv = new ContentValues();
        cv.put("is_active", 0);
        cv.put("last_updated_at", System.currentTimeMillis());
        SQLiteDatabase db = helper.getWritableDatabase();
        db.update(
                OrcaDatabaseHelper.TABLE_LOCAL_SUBSCRIPTIONS,
                cv,
                "channel_id = ?",
                new String[] { channelId.trim() });
    }

    public void removeLocalSubscription(String channelId) {
        deactivateLocalSubscription(channelId);
    }

    public void deleteLocalSubscriptionHard(String channelId) {
        if (channelId == null || channelId.trim().length() == 0) return;
        SQLiteDatabase db = helper.getWritableDatabase();
        db.delete(
                OrcaDatabaseHelper.TABLE_LOCAL_SUBSCRIPTIONS,
                "channel_id = ?",
                new String[] { channelId.trim() });
    }

    public void setChannelExcludedFromRecs(String channelId, String channelName, boolean excluded) {
        if (channelId == null || channelId.trim().length() == 0) return;
        String id = channelId.trim();
        SQLiteDatabase db = helper.getWritableDatabase();
        long now = System.currentTimeMillis();
        ContentValues updateCv = new ContentValues();
        updateCv.put("excluded_from_recs", excluded ? 1 : 0);
        updateCv.put("last_updated_at", now);
        int updated = db.update(
                OrcaDatabaseHelper.TABLE_LOCAL_SUBSCRIPTIONS,
                updateCv,
                "channel_id = ?",
                new String[] { id });
        if (updated == 0 && excluded) {
            ContentValues insertCv = new ContentValues();
            insertCv.put("channel_id", id);
            insertCv.put("channel_name", channelName != null && channelName.trim().length() > 0
                    ? channelName.trim() : id);
            insertCv.put("avatar_url", "");
            insertCv.put("subscriber_count", -1);
            insertCv.put("subscribed_at", now);
            insertCv.put("is_active", 0);
            insertCv.put("last_fetched_at", 0L);
            insertCv.put("excluded_from_recs", 1);
            insertCv.put("description", "");
            insertCv.put("last_updated_at", now);
            db.insertWithOnConflict(
                    OrcaDatabaseHelper.TABLE_LOCAL_SUBSCRIPTIONS,
                    null,
                    insertCv,
                    SQLiteDatabase.CONFLICT_REPLACE);
        }
    }

    public void updateLocalSubscriptionMetadata(
            String channelId,
            String channelName,
            String avatarUrl,
            int subscriberCount,
            String description,
            long lastFetchedAt) {
        if (channelId == null || channelId.trim().length() == 0) return;
        ContentValues cv = new ContentValues();
        if (channelName != null && channelName.trim().length() > 0) {
            cv.put("channel_name", channelName.trim());
        }
        if (avatarUrl != null && avatarUrl.trim().length() > 0) {
            cv.put("avatar_url", avatarUrl.trim());
        }
        if (subscriberCount >= 0) {
            cv.put("subscriber_count", subscriberCount);
        }
        if (description != null) {
            cv.put("description", description);
        }
        if (lastFetchedAt > 0L) {
            cv.put("last_fetched_at", lastFetchedAt);
        }
        cv.put("last_updated_at", System.currentTimeMillis());
        SQLiteDatabase db = helper.getWritableDatabase();
        db.update(
                OrcaDatabaseHelper.TABLE_LOCAL_SUBSCRIPTIONS,
                cv,
                "channel_id = ?",
                new String[] { channelId.trim() });
    }

    public boolean isLocallySubscribed(String channelId) {
        if (channelId == null || channelId.trim().length() == 0) return false;
        SQLiteDatabase db = helper.getReadableDatabase();
        Cursor cursor = null;
        try {
            cursor = db.rawQuery(
                    "SELECT COUNT(*) FROM " + OrcaDatabaseHelper.TABLE_LOCAL_SUBSCRIPTIONS
                            + " WHERE channel_id = ? AND is_active = 1",
                    new String[] { channelId.trim() });
            return cursor.moveToFirst() && cursor.getInt(0) > 0;
        } finally {
            if (cursor != null) {
                cursor.close();
            }
        }
    }

    public LocalSubscription getLocalSubscription(String channelId) {
        if (channelId == null || channelId.trim().length() == 0) return null;
        SQLiteDatabase db = helper.getReadableDatabase();
        Cursor cursor = null;
        try {
            cursor = db.rawQuery(
                    "SELECT channel_id, channel_name, avatar_url, subscriber_count, subscribed_at, "
                            + "is_active, last_fetched_at, excluded_from_recs, description, last_updated_at "
                            + "FROM " + OrcaDatabaseHelper.TABLE_LOCAL_SUBSCRIPTIONS
                            + " WHERE channel_id = ? LIMIT 1",
                    new String[] { channelId.trim() });
            if (cursor.moveToFirst()) {
                return readLocalSubscription(cursor);
            }
            return null;
        } finally {
            if (cursor != null) {
                cursor.close();
            }
        }
    }

    public List<LocalSubscription> getLocalSubscriptions() {
        return getLocalSubscriptionsInternal(true);
    }

    public List<LocalSubscription> getAllLocalSubscriptionsIncludingInactive() {
        return getLocalSubscriptionsInternal(false);
    }

    private List<LocalSubscription> getLocalSubscriptionsInternal(boolean activeOnly) {
        List<LocalSubscription> list = new ArrayList<LocalSubscription>();
        SQLiteDatabase db = helper.getReadableDatabase();
        Cursor cursor = null;
        try {
            String sql = "SELECT channel_id, channel_name, avatar_url, subscriber_count, subscribed_at, "
                    + "is_active, last_fetched_at, excluded_from_recs, description, last_updated_at "
                    + "FROM " + OrcaDatabaseHelper.TABLE_LOCAL_SUBSCRIPTIONS
                    + (activeOnly ? " WHERE is_active = 1" : "")
                    + " ORDER BY subscribed_at DESC";
            cursor = db.rawQuery(sql, null);
            while (cursor.moveToNext()) {
                list.add(readLocalSubscription(cursor));
            }
        } finally {
            if (cursor != null) {
                cursor.close();
            }
        }
        return list;
    }

    public List<LocalSubscription> getExcludedChannels() {
        List<LocalSubscription> list = new ArrayList<LocalSubscription>();
        SQLiteDatabase db = helper.getReadableDatabase();
        Cursor cursor = null;
        try {
            cursor = db.rawQuery(
                    "SELECT channel_id, channel_name, avatar_url, subscriber_count, subscribed_at, "
                            + "is_active, last_fetched_at, excluded_from_recs, description, last_updated_at "
                            + "FROM " + OrcaDatabaseHelper.TABLE_LOCAL_SUBSCRIPTIONS
                            + " WHERE excluded_from_recs = 1 ORDER BY channel_name COLLATE NOCASE ASC",
                    null);
            while (cursor.moveToNext()) {
                list.add(readLocalSubscription(cursor));
            }
        } finally {
            if (cursor != null) {
                cursor.close();
            }
        }
        return list;
    }

    public Set<String> getExcludedChannelIds() {
        Set<String> set = new HashSet<String>();
        List<LocalSubscription> list = getExcludedChannels();
        for (int i = 0; i < list.size(); i++) {
            set.add(list.get(i).channelId);
        }
        return set;
    }

    public Set<String> getActiveSubscribedChannelIds() {
        Set<String> set = new HashSet<String>();
        List<LocalSubscription> list = getLocalSubscriptions();
        for (int i = 0; i < list.size(); i++) {
            set.add(list.get(i).channelId);
        }
        return set;
    }

    public int getLocalSubscriptionCount() {
        SQLiteDatabase db = helper.getReadableDatabase();
        Cursor cursor = null;
        try {
            cursor = db.rawQuery(
                    "SELECT COUNT(*) FROM " + OrcaDatabaseHelper.TABLE_LOCAL_SUBSCRIPTIONS
                            + " WHERE is_active = 1",
                    null);
            return cursor.moveToFirst() ? cursor.getInt(0) : 0;
        } finally {
            if (cursor != null) {
                cursor.close();
            }
        }
    }

    private static LocalSubscription readLocalSubscription(Cursor cursor) {
        return new LocalSubscription(
                cursor.getString(0),
                cursor.getString(1),
                cursor.getString(2),
                cursor.getInt(3),
                cursor.getLong(4),
                cursor.getInt(5) != 0,
                cursor.getLong(6),
                cursor.getInt(7) != 0,
                cursor.getString(8),
                cursor.getLong(9)
        );
    }

    // --- Background Downloads Queue ---

    public void upsertDownload(DownloadRecord record) {
        if (record == null || record.downloadId.trim().length() == 0) return;
        ContentValues cv = new ContentValues();
        cv.put("download_id", record.downloadId);
        cv.put("video_id", record.videoId);
        cv.put("title", record.title);
        cv.put("thumbnail", record.thumbnail);
        cv.put("duration", record.duration);
        cv.put("quality", record.quality);
        cv.put("source_host", record.sourceHost);
        cv.put("source_url", record.sourceUrl);
        cv.put("file_path", record.filePath);
        cv.put("media_store_uri", record.mediaStoreUri);
        cv.put("storage_kind", record.storageKind);
        cv.put("state", record.state);
        cv.put("bytes_downloaded", record.bytesDownloaded);
        cv.put("total_bytes", record.totalBytes);
        cv.put("error_message", record.errorMessage);
        cv.put("created_at", record.createdAt);
        cv.put("updated_at", record.updatedAt);

        SQLiteDatabase db = helper.getWritableDatabase();
        db.insertWithOnConflict(
                OrcaDatabaseHelper.TABLE_DOWNLOADS,
                null,
                cv,
                SQLiteDatabase.CONFLICT_REPLACE);
    }

    public DownloadRecord getDownloadById(String downloadId) {
        if (downloadId == null || downloadId.trim().length() == 0) return null;
        SQLiteDatabase db = helper.getReadableDatabase();
        Cursor cursor = null;
        try {
            cursor = db.rawQuery(
                    "SELECT download_id, video_id, title, thumbnail, duration, quality, "
                            + "source_host, source_url, file_path, media_store_uri, storage_kind, "
                            + "state, bytes_downloaded, total_bytes, error_message, created_at, updated_at "
                            + "FROM " + OrcaDatabaseHelper.TABLE_DOWNLOADS
                            + " WHERE download_id = ? LIMIT 1",
                    new String[] { downloadId.trim() });
            if (cursor.moveToFirst()) {
                return readDownloadRecord(cursor);
            }
            return null;
        } finally {
            if (cursor != null) {
                cursor.close();
            }
        }
    }

    public DownloadRecord getLatestDownloadForVideo(String videoId) {
        if (videoId == null || videoId.trim().length() == 0) return null;
        SQLiteDatabase db = helper.getReadableDatabase();
        Cursor cursor = null;
        try {
            cursor = db.rawQuery(
                    "SELECT download_id, video_id, title, thumbnail, duration, quality, "
                            + "source_host, source_url, file_path, media_store_uri, storage_kind, "
                            + "state, bytes_downloaded, total_bytes, error_message, created_at, updated_at "
                            + "FROM " + OrcaDatabaseHelper.TABLE_DOWNLOADS
                            + " WHERE video_id = ? ORDER BY updated_at DESC LIMIT 1",
                    new String[] { videoId.trim() });
            if (cursor.moveToFirst()) {
                return readDownloadRecord(cursor);
            }
            return null;
        } finally {
            if (cursor != null) {
                cursor.close();
            }
        }
    }

    public List<DownloadRecord> getAllDownloads() {
        List<DownloadRecord> list = new ArrayList<DownloadRecord>();
        SQLiteDatabase db = helper.getReadableDatabase();
        Cursor cursor = null;
        try {
            cursor = db.rawQuery(
                    "SELECT download_id, video_id, title, thumbnail, duration, quality, "
                            + "source_host, source_url, file_path, media_store_uri, storage_kind, "
                            + "state, bytes_downloaded, total_bytes, error_message, created_at, updated_at "
                            + "FROM " + OrcaDatabaseHelper.TABLE_DOWNLOADS
                            + " ORDER BY updated_at DESC",
                    null);
            while (cursor.moveToNext()) {
                list.add(readDownloadRecord(cursor));
            }
        } finally {
            if (cursor != null) {
                cursor.close();
            }
        }
        return list;
    }

    public void updateDownloadProgress(String downloadId, long bytesDownloaded, long totalBytes) {
        if (downloadId == null || downloadId.trim().length() == 0) return;
        ContentValues cv = new ContentValues();
        cv.put("bytes_downloaded", Math.max(0L, bytesDownloaded));
        if (totalBytes > 0L) {
            cv.put("total_bytes", totalBytes);
        }
        cv.put("updated_at", System.currentTimeMillis());
        SQLiteDatabase db = helper.getWritableDatabase();
        db.update(
                OrcaDatabaseHelper.TABLE_DOWNLOADS,
                cv,
                "download_id = ?",
                new String[] { downloadId.trim() });
    }

    public void updateDownloadState(String downloadId, String state, String errorMessage) {
        if (downloadId == null || downloadId.trim().length() == 0) return;
        if (!DownloadRecord.isValidState(state)) return;
        ContentValues cv = new ContentValues();
        cv.put("state", state);
        cv.put("error_message", errorMessage != null ? errorMessage : "");
        cv.put("updated_at", System.currentTimeMillis());
        SQLiteDatabase db = helper.getWritableDatabase();
        db.update(
                OrcaDatabaseHelper.TABLE_DOWNLOADS,
                cv,
                "download_id = ?",
                new String[] { downloadId.trim() });
    }

    public void updateDownloadCompletion(
            String downloadId,
            String filePath,
            String mediaStoreUri,
            String storageKind,
            long finalBytes) {
        if (downloadId == null || downloadId.trim().length() == 0) return;
        ContentValues cv = new ContentValues();
        cv.put("file_path", filePath != null ? filePath : "");
        cv.put("media_store_uri", mediaStoreUri != null ? mediaStoreUri : "");
        cv.put("storage_kind", storageKind != null ? storageKind : DownloadRecord.STORAGE_INTERNAL_APP);
        cv.put("state", DownloadRecord.STATE_COMPLETED);
        cv.put("bytes_downloaded", Math.max(0L, finalBytes));
        cv.put("total_bytes", Math.max(0L, finalBytes));
        cv.put("error_message", "");
        cv.put("updated_at", System.currentTimeMillis());
        SQLiteDatabase db = helper.getWritableDatabase();
        db.update(
                OrcaDatabaseHelper.TABLE_DOWNLOADS,
                cv,
                "download_id = ?",
                new String[] { downloadId.trim() });
    }

    public void updateDownloadSourceUrl(String downloadId, String sourceUrl, String sourceHost) {
        if (downloadId == null || downloadId.trim().length() == 0) return;
        ContentValues cv = new ContentValues();
        cv.put("source_url", sourceUrl != null ? sourceUrl : "");
        cv.put("source_host", sourceHost != null ? sourceHost : "");
        cv.put("updated_at", System.currentTimeMillis());
        SQLiteDatabase db = helper.getWritableDatabase();
        db.update(
                OrcaDatabaseHelper.TABLE_DOWNLOADS,
                cv,
                "download_id = ?",
                new String[] { downloadId.trim() });
    }

    public void deleteDownloadRecord(String downloadId) {
        if (downloadId == null || downloadId.trim().length() == 0) return;
        SQLiteDatabase db = helper.getWritableDatabase();
        db.delete(
                OrcaDatabaseHelper.TABLE_DOWNLOADS,
                "download_id = ?",
                new String[] { downloadId.trim() });
    }

    /**
     * Reconciles any rows left in DOWNLOADING after process death or force-stop
     * by marking them PAUSED so the user can resume them cleanly.
     */
    public int reconcileInterruptedDownloads() {
        ContentValues cv = new ContentValues();
        cv.put("state", DownloadRecord.STATE_PAUSED);
        cv.put("error_message", "interrupted");
        cv.put("updated_at", System.currentTimeMillis());
        SQLiteDatabase db = helper.getWritableDatabase();
        return db.update(
                OrcaDatabaseHelper.TABLE_DOWNLOADS,
                cv,
                "state = ?",
                new String[] { DownloadRecord.STATE_DOWNLOADING });
    }

    public void reconcileInterruptedDownloadsAsync() {
        writeExecutor.execute(new Runnable() {
            @Override
            public void run() {
                reconcileInterruptedDownloads();
            }
        });
    }

    private static DownloadRecord readDownloadRecord(Cursor cursor) {
        return new DownloadRecord(
                cursor.getString(0),
                cursor.getString(1),
                cursor.getString(2),
                cursor.getString(3),
                cursor.getString(4),
                cursor.getString(5),
                cursor.getString(6),
                cursor.getString(7),
                cursor.getString(8),
                cursor.getString(9),
                cursor.getString(10),
                cursor.getString(11),
                cursor.getLong(12),
                cursor.getLong(13),
                cursor.getString(14),
                cursor.getLong(15),
                cursor.getLong(16)
        );
    }

    // --- ORCA Intelligence v1.3.0 (Behavior Events, Interest Profile, Sync State, Feed, Meta) ---

    public static class BehaviorEventRecord {
        public final String eventId;
        public final String entityId;
        public final String entityType;
        public final String eventType;
        public final String channelId;
        public final String channelName;
        public final String title;
        public final String category;
        public final long watchDurationSec;
        public final float completionPct;
        public final String source;
        public final long createdAt;
        public final String dedupeKey;

        public BehaviorEventRecord(
                String eventId,
                String entityId,
                String entityType,
                String eventType,
                String channelId,
                String channelName,
                String title,
                String category,
                long watchDurationSec,
                float completionPct,
                String source,
                long createdAt,
                String dedupeKey) {
            this.eventId = eventId;
            this.entityId = entityId;
            this.entityType = entityType;
            this.eventType = eventType;
            this.channelId = channelId != null ? channelId : "";
            this.channelName = channelName != null ? channelName : "";
            this.title = title != null ? title : "";
            this.category = category != null ? category : "";
            this.watchDurationSec = Math.max(0L, watchDurationSec);
            this.completionPct = Math.max(0f, Math.min(100f, completionPct));
            this.source = source != null ? source : "";
            this.createdAt = createdAt;
            this.dedupeKey = dedupeKey;
        }
    }

    public static class InterestProfileEntry {
        public final String topicKey;
        public final String topicLabel;
        public final double score;
        public final double confidence;
        public final int signalCount;
        public final long updatedAt;

        public InterestProfileEntry(
                String topicKey,
                String topicLabel,
                double score,
                double confidence,
                int signalCount,
                long updatedAt) {
            this.topicKey = topicKey;
            this.topicLabel = topicLabel;
            this.score = score;
            this.confidence = confidence;
            this.signalCount = signalCount;
            this.updatedAt = updatedAt;
        }
    }

    public static class ChannelSyncState {
        public final String channelId;
        public final long lastAttemptAt;
        public final long lastSuccessAt;
        public final String lastStatus;
        public final String nextPageToken;
        public final String errorMessage;

        public ChannelSyncState(
                String channelId,
                long lastAttemptAt,
                long lastSuccessAt,
                String lastStatus,
                String nextPageToken,
                String errorMessage) {
            this.channelId = channelId;
            this.lastAttemptAt = lastAttemptAt;
            this.lastSuccessAt = lastSuccessAt;
            this.lastStatus = lastStatus != null ? lastStatus : "idle";
            this.nextPageToken = nextPageToken != null ? nextPageToken : "";
            this.errorMessage = errorMessage != null ? errorMessage : "";
        }
    }

    public void runAsync(Runnable task) {
        if (task != null) {
            writeExecutor.execute(task);
        }
    }

    public String getIntelligenceMeta(String key) {
        if (key == null || key.length() == 0) return null;
        SQLiteDatabase db = helper.getReadableDatabase();
        Cursor cursor = null;
        try {
            cursor = db.rawQuery(
                    "SELECT value FROM " + OrcaDatabaseHelper.TABLE_INTELLIGENCE_META
                            + " WHERE key = ? LIMIT 1",
                    new String[] { key });
            return cursor.moveToFirst() ? cursor.getString(0) : null;
        } finally {
            if (cursor != null) {
                cursor.close();
            }
        }
    }

    public void setIntelligenceMeta(String key, String value) {
        if (key == null || key.length() == 0) return;
        ContentValues cv = new ContentValues();
        cv.put("key", key);
        cv.put("value", value != null ? value : "");
        SQLiteDatabase db = helper.getWritableDatabase();
        db.insertWithOnConflict(
                OrcaDatabaseHelper.TABLE_INTELLIGENCE_META,
                null,
                cv,
                SQLiteDatabase.CONFLICT_REPLACE);
    }

    /**
     * Inserts a behavior event, returning true if newly stored or false if ignored by dedupe_key.
     */
    public boolean insertBehaviorEvent(BehaviorEventRecord record) {
        if (record == null || record.eventId == null || record.entityId == null) return false;
        ContentValues cv = new ContentValues();
        cv.put("event_id", record.eventId);
        cv.put("entity_id", record.entityId);
        cv.put("entity_type", record.entityType);
        cv.put("event_type", record.eventType);
        cv.put("channel_id", record.channelId);
        cv.put("channel_name", record.channelName);
        cv.put("title", record.title);
        cv.put("category", record.category);
        cv.put("watch_duration_sec", record.watchDurationSec);
        cv.put("completion_pct", record.completionPct);
        cv.put("source", record.source);
        cv.put("created_at", record.createdAt);
        cv.put("dedupe_key", record.dedupeKey);

        SQLiteDatabase db = helper.getWritableDatabase();
        long rowId = db.insertWithOnConflict(
                OrcaDatabaseHelper.TABLE_BEHAVIOR_EVENTS,
                null,
                cv,
                SQLiteDatabase.CONFLICT_IGNORE);
        return rowId != -1L;
    }

    public List<BehaviorEventRecord> getRecentBehaviorEvents(int limit) {
        List<BehaviorEventRecord> list = new ArrayList<BehaviorEventRecord>();
        SQLiteDatabase db = helper.getReadableDatabase();
        Cursor cursor = null;
        try {
            cursor = db.rawQuery(
                    "SELECT event_id, entity_id, entity_type, event_type, channel_id, channel_name, "
                            + "title, category, watch_duration_sec, completion_pct, source, created_at, dedupe_key "
                            + "FROM " + OrcaDatabaseHelper.TABLE_BEHAVIOR_EVENTS
                            + " ORDER BY created_at DESC LIMIT ?",
                    new String[] { String.valueOf(Math.max(1, limit)) });
            while (cursor.moveToNext()) {
                list.add(new BehaviorEventRecord(
                        cursor.getString(0),
                        cursor.getString(1),
                        cursor.getString(2),
                        cursor.getString(3),
                        cursor.getString(4),
                        cursor.getString(5),
                        cursor.getString(6),
                        cursor.getString(7),
                        cursor.getLong(8),
                        cursor.getFloat(9),
                        cursor.getString(10),
                        cursor.getLong(11),
                        cursor.getString(12)
                ));
            }
        } finally {
            if (cursor != null) {
                cursor.close();
            }
        }
        return list;
    }

    public int countBehaviorEventsForEntity(String entityId, String eventType) {
        if (entityId == null || eventType == null) return 0;
        SQLiteDatabase db = helper.getReadableDatabase();
        Cursor cursor = null;
        try {
            cursor = db.rawQuery(
                    "SELECT COUNT(*) FROM " + OrcaDatabaseHelper.TABLE_BEHAVIOR_EVENTS
                            + " WHERE entity_id = ? AND event_type = ?",
                    new String[] { entityId, eventType });
            return cursor.moveToFirst() ? cursor.getInt(0) : 0;
        } finally {
            if (cursor != null) {
                cursor.close();
            }
        }
    }

    public int pruneOldBehaviorEvents(int maxRows) {
        int cap = Math.max(100, maxRows);
        SQLiteDatabase db = helper.getWritableDatabase();
        return db.delete(
                OrcaDatabaseHelper.TABLE_BEHAVIOR_EVENTS,
                "event_id NOT IN (SELECT event_id FROM " + OrcaDatabaseHelper.TABLE_BEHAVIOR_EVENTS
                        + " ORDER BY created_at DESC LIMIT ?)",
                new String[] { String.valueOf(cap) });
    }

    public InterestProfileEntry getInterestEntry(String topicKey) {
        if (topicKey == null || topicKey.length() == 0) return null;
        SQLiteDatabase db = helper.getReadableDatabase();
        Cursor cursor = null;
        try {
            cursor = db.rawQuery(
                    "SELECT topic_key, topic_label, score, confidence, signal_count, updated_at "
                            + "FROM " + OrcaDatabaseHelper.TABLE_INTEREST_PROFILE
                            + " WHERE topic_key = ? LIMIT 1",
                    new String[] { topicKey });
            if (cursor.moveToFirst()) {
                return new InterestProfileEntry(
                        cursor.getString(0),
                        cursor.getString(1),
                        cursor.getDouble(2),
                        cursor.getDouble(3),
                        cursor.getInt(4),
                        cursor.getLong(5)
                );
            }
            return null;
        } finally {
            if (cursor != null) {
                cursor.close();
            }
        }
    }

    public void upsertInterestEntry(InterestProfileEntry entry) {
        if (entry == null || entry.topicKey == null || entry.topicKey.length() == 0) return;
        ContentValues cv = new ContentValues();
        cv.put("topic_key", entry.topicKey);
        cv.put("topic_label", entry.topicLabel != null ? entry.topicLabel : entry.topicKey);
        cv.put("score", entry.score);
        cv.put("confidence", Math.max(0.0, Math.min(1.0, entry.confidence)));
        cv.put("signal_count", Math.max(0, entry.signalCount));
        cv.put("updated_at", entry.updatedAt);

        SQLiteDatabase db = helper.getWritableDatabase();
        db.insertWithOnConflict(
                OrcaDatabaseHelper.TABLE_INTEREST_PROFILE,
                null,
                cv,
                SQLiteDatabase.CONFLICT_REPLACE);
    }

    public List<InterestProfileEntry> getAllInterestEntries() {
        List<InterestProfileEntry> list = new ArrayList<InterestProfileEntry>();
        SQLiteDatabase db = helper.getReadableDatabase();
        Cursor cursor = null;
        try {
            cursor = db.rawQuery(
                    "SELECT topic_key, topic_label, score, confidence, signal_count, updated_at "
                            + "FROM " + OrcaDatabaseHelper.TABLE_INTEREST_PROFILE
                            + " ORDER BY score DESC",
                    null);
            while (cursor.moveToNext()) {
                list.add(new InterestProfileEntry(
                        cursor.getString(0),
                        cursor.getString(1),
                        cursor.getDouble(2),
                        cursor.getDouble(3),
                        cursor.getInt(4),
                        cursor.getLong(5)
                ));
            }
        } finally {
            if (cursor != null) {
                cursor.close();
            }
        }
        return list;
    }

    public void upsertChannelSyncState(ChannelSyncState state) {
        if (state == null || state.channelId == null || state.channelId.trim().length() == 0) return;
        ContentValues cv = new ContentValues();
        cv.put("channel_id", state.channelId.trim());
        cv.put("last_attempt_at", state.lastAttemptAt);
        cv.put("last_success_at", state.lastSuccessAt);
        cv.put("last_status", state.lastStatus);
        cv.put("next_page_token", state.nextPageToken);
        cv.put("error_message", state.errorMessage);
        SQLiteDatabase db = helper.getWritableDatabase();
        db.insertWithOnConflict(
                OrcaDatabaseHelper.TABLE_CHANNEL_SYNC_STATE,
                null,
                cv,
                SQLiteDatabase.CONFLICT_REPLACE);
    }

    public ChannelSyncState getChannelSyncState(String channelId) {
        if (channelId == null || channelId.trim().length() == 0) return null;
        SQLiteDatabase db = helper.getReadableDatabase();
        Cursor cursor = null;
        try {
            cursor = db.rawQuery(
                    "SELECT channel_id, last_attempt_at, last_success_at, last_status, "
                            + "next_page_token, error_message "
                            + "FROM " + OrcaDatabaseHelper.TABLE_CHANNEL_SYNC_STATE
                            + " WHERE channel_id = ? LIMIT 1",
                    new String[] { channelId.trim() });
            if (cursor.moveToFirst()) {
                return new ChannelSyncState(
                        cursor.getString(0),
                        cursor.getLong(1),
                        cursor.getLong(2),
                        cursor.getString(3),
                        cursor.getString(4),
                        cursor.getString(5)
                );
            }
            return null;
        } finally {
            if (cursor != null) {
                cursor.close();
            }
        }
    }

    public void upsertSubscriptionFeedVideos(String channelId, String fallbackChannelName, List<VideoInfo> videos, long fetchedAt) {
        if (channelId == null || channelId.trim().length() == 0 || videos == null || videos.isEmpty()) return;
        String cid = channelId.trim();
        SQLiteDatabase db = helper.getWritableDatabase();
        db.beginTransaction();
        try {
            for (int i = 0; i < videos.size(); i++) {
                VideoInfo v = videos.get(i);
                if (v == null || v.id == null || v.id.trim().length() == 0 || v.title == null) continue;
                ContentValues cv = new ContentValues();
                cv.put("video_id", v.id.trim());
                cv.put("channel_id", (v.channelId != null && v.channelId.trim().length() > 0) ? v.channelId.trim() : cid);
                String chName = (v.channel != null && v.channel.trim().length() > 0)
                        ? v.channel.trim()
                        : (fallbackChannelName != null ? fallbackChannelName.trim() : cid);
                cv.put("channel_name", chName);
                cv.put("title", v.title);
                cv.put("thumbnail", v.thumbnail != null ? v.thumbnail : "");
                cv.put("duration", v.duration != null ? v.duration : "");
                cv.put("views", v.views);
                cv.put("published_at", v.publishedAt != null ? v.publishedAt.getTime() : 0L);
                cv.put("fetched_at", fetchedAt);
                db.insertWithOnConflict(
                        OrcaDatabaseHelper.TABLE_SUBSCRIPTION_FEED,
                        null,
                        cv,
                        SQLiteDatabase.CONFLICT_REPLACE);
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    public List<VideoInfo> getSubscriptionFeedVideos(int limit) {
        List<VideoInfo> list = new ArrayList<VideoInfo>();
        SQLiteDatabase db = helper.getReadableDatabase();
        Cursor cursor = null;
        try {
            cursor = db.rawQuery(
                    "SELECT sf.video_id, sf.title, sf.thumbnail, sf.channel_name, sf.channel_id, "
                            + "sf.duration, sf.views, sf.published_at "
                            + "FROM " + OrcaDatabaseHelper.TABLE_SUBSCRIPTION_FEED + " sf "
                            + "INNER JOIN " + OrcaDatabaseHelper.TABLE_LOCAL_SUBSCRIPTIONS + " ls "
                            + "ON sf.channel_id = ls.channel_id AND ls.is_active = 1 "
                            + "ORDER BY CASE WHEN sf.published_at > 0 THEN sf.published_at ELSE sf.fetched_at END DESC "
                            + "LIMIT ?",
                    new String[] { String.valueOf(Math.max(1, limit)) });
            while (cursor.moveToNext()) {
                long pubMs = cursor.getLong(7);
                Date pubDate = pubMs > 0L ? new Date(pubMs) : null;
                list.add(new VideoInfo(
                        cursor.getString(0),
                        cursor.getString(1),
                        cursor.getString(2),
                        cursor.getString(3),
                        "",
                        cursor.getString(4),
                        cursor.getString(5),
                        cursor.getLong(6),
                        pubDate
                ));
            }
        } finally {
            if (cursor != null) {
                cursor.close();
            }
        }
        return list;
    }

    public void clearBehaviorEvents() {
        SQLiteDatabase db = helper.getWritableDatabase();
        db.delete(OrcaDatabaseHelper.TABLE_BEHAVIOR_EVENTS, null, null);
    }

    public void clearUserInteractions() {
        SQLiteDatabase db = helper.getWritableDatabase();
        db.delete(OrcaDatabaseHelper.TABLE_USER_INTERACTIONS, null, null);
    }

    public void resetInterestProfile() {
        SQLiteDatabase db = helper.getWritableDatabase();
        db.delete(OrcaDatabaseHelper.TABLE_INTEREST_PROFILE, null, null);
    }

    public void clearInteractionHistory() {
        SQLiteDatabase db = helper.getWritableDatabase();
        db.beginTransaction();
        try {
            db.delete(OrcaDatabaseHelper.TABLE_BEHAVIOR_EVENTS, null, null);
            db.delete(OrcaDatabaseHelper.TABLE_USER_INTERACTIONS, null, null);
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    public int countBehaviorEvents() {
        return countRows(OrcaDatabaseHelper.TABLE_BEHAVIOR_EVENTS);
    }

    public int countInterestEntries() {
        return countRows(OrcaDatabaseHelper.TABLE_INTEREST_PROFILE);
    }

    public Set<String> getDislikedVideoIds() {
        Set<String> set = new HashSet<String>();
        SQLiteDatabase db = helper.getReadableDatabase();
        Cursor cursor = null;
        try {
            cursor = db.rawQuery(
                    "SELECT video_id FROM " + OrcaDatabaseHelper.TABLE_USER_INTERACTIONS
                            + " WHERE interaction_type = ?",
                    new String[] { INTERACTION_DISLIKE });
            while (cursor.moveToNext()) {
                String id = cursor.getString(0);
                if (id != null && id.length() > 0) set.add(id);
            }
        } finally {
            if (cursor != null) cursor.close();
        }
        Cursor be = null;
        try {
            be = db.rawQuery(
                    "SELECT entity_id FROM " + OrcaDatabaseHelper.TABLE_BEHAVIOR_EVENTS
                            + " WHERE event_type = 'VIDEO_DISLIKED'",
                    null);
            while (be.moveToNext()) {
                String id = be.getString(0);
                if (id != null && id.length() > 0) set.add(id);
            }
        } finally {
            if (be != null) be.close();
        }
        return set;
    }

    public Set<String> getWatchedVideoIds() {
        Set<String> set = new HashSet<String>();
        SQLiteDatabase db = helper.getReadableDatabase();
        Cursor cursor = null;
        try {
            cursor = db.rawQuery(
                    "SELECT video_id FROM " + OrcaDatabaseHelper.TABLE_WATCH_HISTORY
                            + " WHERE completion_percentage >= 25.0 OR watch_duration >= 30",
                    null);
            while (cursor.moveToNext()) {
                String id = cursor.getString(0);
                if (id != null && id.length() > 0) set.add(id);
            }
        } finally {
            if (cursor != null) cursor.close();
        }
        return set;
    }
}
