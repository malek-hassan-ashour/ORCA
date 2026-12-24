/*
 * ORCA — Android Video Client (based on notPipe)
 * Copyright © 2026 Malek Hassan Ashour. Licensed under GPL-3.0-only.
 * SPDX-License-Identifier: GPL-3.0-only
 */
package io.github.gohoski.orca.db;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

/**
 * Versioned local SQLite helper for ORCA Regional Discovery, Shorts cache,
 * watch progress, interactions, and search history.
 * Never stores authentication tokens, cookies, passwords, or PII.
 */
public class OrcaDatabaseHelper extends SQLiteOpenHelper {
    public static final String DATABASE_NAME = "orca_discovery.db";
    public static final int DATABASE_VERSION = 3;

    public static final String TABLE_REGIONAL_PREFS = "regional_preferences";
    public static final String TABLE_VIDEO_CACHE = "video_cache";
    public static final String TABLE_WATCH_HISTORY = "watch_history";
    public static final String TABLE_USER_INTERACTIONS = "user_interactions";
    public static final String TABLE_SEARCH_HISTORY = "search_history";
    public static final String TABLE_LOCAL_SUBSCRIPTIONS = "local_subscriptions";
    public static final String TABLE_DOWNLOADS = "downloads";

    public OrcaDatabaseHelper(Context context) {
        this(context, DATABASE_NAME);
    }

    public OrcaDatabaseHelper(Context context, String name) {
        super(context, name, null, DATABASE_VERSION);
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        createSchemaV1(db);
        applyV2Upgrade(db);
        applyV3Upgrade(db);
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        if (oldVersion < 2) {
            applyV2Upgrade(db);
        }
        if (oldVersion < 3) {
            applyV3Upgrade(db);
        }
    }

    /**
     * Baseline schema v1 kept distinct so migration tests can construct v1,
     * populate existing user records, and validate safe non-destructive upgrades.
     */
    public static void createSchemaV1(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE IF NOT EXISTS " + TABLE_REGIONAL_PREFS + " ("
                + "id INTEGER PRIMARY KEY CHECK (id = 1), "
                + "user_country TEXT NOT NULL DEFAULT 'US', "
                + "country_name TEXT NOT NULL DEFAULT 'United States', "
                + "detection_source TEXT NOT NULL DEFAULT 'default', "
                + "auto_detect INTEGER NOT NULL DEFAULT 1, "
                + "regional_enabled INTEGER NOT NULL DEFAULT 1, "
                + "global_enabled INTEGER NOT NULL DEFAULT 1, "
                + "last_updated INTEGER NOT NULL DEFAULT 0"
                + ")");

        db.execSQL("CREATE TABLE IF NOT EXISTS " + TABLE_VIDEO_CACHE + " ("
                + "id INTEGER PRIMARY KEY AUTOINCREMENT, "
                + "video_id TEXT NOT NULL, "
                + "title TEXT NOT NULL, "
                + "thumbnail TEXT, "
                + "channel TEXT, "
                + "channel_id TEXT, "
                + "duration TEXT, "
                + "views INTEGER NOT NULL DEFAULT -1, "
                + "published_at INTEGER NOT NULL DEFAULT 0, "
                + "category TEXT NOT NULL DEFAULT 'trending', "
                + "source TEXT NOT NULL DEFAULT 'unknown', "
                + "country_code TEXT NOT NULL DEFAULT 'GLOBAL', "
                + "cached_at INTEGER NOT NULL, "
                + "UNIQUE(video_id, category, country_code) ON CONFLICT REPLACE"
                + ")");

        db.execSQL("CREATE TABLE IF NOT EXISTS " + TABLE_WATCH_HISTORY + " ("
                + "id INTEGER PRIMARY KEY AUTOINCREMENT, "
                + "video_id TEXT NOT NULL UNIQUE ON CONFLICT REPLACE, "
                + "watched_at INTEGER NOT NULL, "
                + "watch_duration INTEGER NOT NULL DEFAULT 0, "
                + "completion_percentage REAL NOT NULL DEFAULT 0"
                + ")");

        db.execSQL("CREATE TABLE IF NOT EXISTS " + TABLE_USER_INTERACTIONS + " ("
                + "id INTEGER PRIMARY KEY AUTOINCREMENT, "
                + "video_id TEXT NOT NULL, "
                + "interaction_type TEXT NOT NULL, "
                + "created_at INTEGER NOT NULL, "
                + "UNIQUE(video_id, interaction_type) ON CONFLICT REPLACE"
                + ")");

        db.execSQL("CREATE TABLE IF NOT EXISTS " + TABLE_SEARCH_HISTORY + " ("
                + "id INTEGER PRIMARY KEY AUTOINCREMENT, "
                + "query TEXT NOT NULL UNIQUE ON CONFLICT REPLACE, "
                + "searched_at INTEGER NOT NULL"
                + ")");
    }

    private static void applyV2Upgrade(SQLiteDatabase db) {
        addColumnIfMissing(db, TABLE_VIDEO_CACHE, "duration_seconds", "INTEGER NOT NULL DEFAULT -1");
        addColumnIfMissing(db, TABLE_VIDEO_CACHE, "is_short", "INTEGER NOT NULL DEFAULT 0");

        addColumnIfMissing(db, TABLE_WATCH_HISTORY, "title", "TEXT");
        addColumnIfMissing(db, TABLE_WATCH_HISTORY, "channel", "TEXT");
        addColumnIfMissing(db, TABLE_WATCH_HISTORY, "category", "TEXT");

        addColumnIfMissing(db, TABLE_USER_INTERACTIONS, "channel", "TEXT");
        addColumnIfMissing(db, TABLE_USER_INTERACTIONS, "category", "TEXT");

        db.execSQL("CREATE INDEX IF NOT EXISTS idx_video_cache_lookup "
                + "ON " + TABLE_VIDEO_CACHE + " (country_code, category, cached_at DESC)");
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_watch_history_time "
                + "ON " + TABLE_WATCH_HISTORY + " (watched_at DESC)");
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_interactions_type "
                + "ON " + TABLE_USER_INTERACTIONS + " (interaction_type, created_at DESC)");
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_search_history_time "
                + "ON " + TABLE_SEARCH_HISTORY + " (searched_at DESC)");
    }

    /**
     * Public so automated migration tests can construct a v2 schema directly and verify v2 -> v3 upgrade.
     */
    public static void createSchemaV2(SQLiteDatabase db) {
        createSchemaV1(db);
        applyV2Upgrade(db);
    }

    private static void applyV3Upgrade(SQLiteDatabase db) {
        addColumnIfMissing(db, TABLE_WATCH_HISTORY, "position_ms", "INTEGER NOT NULL DEFAULT 0");
        addColumnIfMissing(db, TABLE_WATCH_HISTORY, "duration_ms", "INTEGER NOT NULL DEFAULT 0");

        db.execSQL("CREATE TABLE IF NOT EXISTS " + TABLE_LOCAL_SUBSCRIPTIONS + " ("
                + "channel_id TEXT PRIMARY KEY, "
                + "channel_name TEXT NOT NULL, "
                + "avatar_url TEXT, "
                + "subscriber_count INTEGER NOT NULL DEFAULT -1, "
                + "subscribed_at INTEGER NOT NULL"
                + ")");

        db.execSQL("CREATE TABLE IF NOT EXISTS " + TABLE_DOWNLOADS + " ("
                + "download_id TEXT PRIMARY KEY, "
                + "video_id TEXT NOT NULL, "
                + "title TEXT NOT NULL, "
                + "thumbnail TEXT, "
                + "duration TEXT, "
                + "quality TEXT, "
                + "source_host TEXT, "
                + "source_url TEXT, "
                + "file_path TEXT, "
                + "media_store_uri TEXT, "
                + "storage_kind TEXT NOT NULL DEFAULT 'internal_app', "
                + "state TEXT NOT NULL DEFAULT 'QUEUED', "
                + "bytes_downloaded INTEGER NOT NULL DEFAULT 0, "
                + "total_bytes INTEGER NOT NULL DEFAULT -1, "
                + "error_message TEXT, "
                + "created_at INTEGER NOT NULL, "
                + "updated_at INTEGER NOT NULL"
                + ")");

        db.execSQL("CREATE INDEX IF NOT EXISTS idx_local_subs_time "
                + "ON " + TABLE_LOCAL_SUBSCRIPTIONS + " (subscribed_at DESC)");
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_downloads_state_time "
                + "ON " + TABLE_DOWNLOADS + " (state, updated_at DESC)");
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_downloads_video_id "
                + "ON " + TABLE_DOWNLOADS + " (video_id)");
    }

    private static void addColumnIfMissing(SQLiteDatabase db, String table, String column, String definition) {
        if (hasColumn(db, table, column)) {
            return;
        }
        db.execSQL("ALTER TABLE " + table + " ADD COLUMN " + column + " " + definition);
    }

    public static boolean hasColumn(SQLiteDatabase db, String table, String column) {
        Cursor cursor = null;
        try {
            cursor = db.rawQuery("PRAGMA table_info(" + table + ")", null);
            int nameIndex = cursor.getColumnIndex("name");
            while (cursor.moveToNext()) {
                if (nameIndex >= 0 && column.equals(cursor.getString(nameIndex))) {
                    return true;
                }
            }
            return false;
        } finally {
            if (cursor != null) {
                cursor.close();
            }
        }
    }
}
