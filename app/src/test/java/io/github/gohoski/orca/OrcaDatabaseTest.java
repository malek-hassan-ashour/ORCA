/*
 * ORCA — Independent Android Video Client
 * Copyright © 2026 Malek Hassan Ashour. All Rights Reserved.
 * SPDX-License-Identifier: GPL-3.0-only
 */
package io.github.gohoski.orca;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;

import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import io.github.gohoski.orca.data.RegionalPreferences;
import io.github.gohoski.orca.data.VideoInfo;
import io.github.gohoski.orca.db.OrcaDatabaseHelper;
import io.github.gohoski.orca.db.OrcaDatabaseManager;
import io.github.gohoski.orca.region.RegionDetector;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Robolectric tests for ORCA's local SQLite schema, CRUD, deduplication,
 * TTL pruning, non-destructive v1->v2 migration, and manual region persistence.
 */
@RunWith(RobolectricTestRunner.class)
@org.robolectric.annotation.Config(sdk = {36})
public class OrcaDatabaseTest {
    private Context context;
    private OrcaDatabaseManager dbManager;
    private String testDbName;

    @Before
    public void setUp() {
        context = RuntimeEnvironment.getApplication();
        testDbName = "test_orca_" + System.nanoTime() + ".db";
        dbManager = new OrcaDatabaseManager(context, testDbName);
    }

    @After
    public void tearDown() {
        if (dbManager != null) {
            dbManager.getHelper().close();
        }
        if (context != null && testDbName != null) {
            context.deleteDatabase(testDbName);
        }
    }

    @Test
    public void schemaCreation_createsAllFiveRequiredTables() {
        SQLiteDatabase db = dbManager.getHelper().getReadableDatabase();
        Set<String> tables = new HashSet<String>();
        Cursor cursor = db.rawQuery("SELECT name FROM sqlite_master WHERE type='table'", null);
        try {
            while (cursor.moveToNext()) {
                tables.add(cursor.getString(0));
            }
        } finally {
            cursor.close();
        }

        assertTrue(tables.contains(OrcaDatabaseHelper.TABLE_REGIONAL_PREFS));
        assertTrue(tables.contains(OrcaDatabaseHelper.TABLE_VIDEO_CACHE));
        assertTrue(tables.contains(OrcaDatabaseHelper.TABLE_WATCH_HISTORY));
        assertTrue(tables.contains(OrcaDatabaseHelper.TABLE_USER_INTERACTIONS));
        assertTrue(tables.contains(OrcaDatabaseHelper.TABLE_SEARCH_HISTORY));
    }

    @Test
    public void regionalPreferences_persistsManualCountryAndFlags() {
        assertFalse(dbManager.hasRegionalPreferencesRecord());

        RegionalPreferences prefs = new RegionalPreferences(
                "EG", "Egypt", RegionalPreferences.SOURCE_MANUAL, true, true, false, 123456789L);
        dbManager.saveRegionalPreferences(prefs);

        assertTrue(dbManager.hasRegionalPreferencesRecord());
        RegionalPreferences loaded = dbManager.getRegionalPreferences();
        assertEquals("EG", loaded.userCountry);
        assertEquals("Egypt", loaded.countryName);
        assertEquals(RegionalPreferences.SOURCE_MANUAL, loaded.detectionSource);
        assertTrue(loaded.isManualOverride());
        assertTrue(loaded.autoDetect);
        assertTrue(loaded.regionalEnabled);
        assertFalse(loaded.globalEnabled);
        assertEquals(123456789L, loaded.lastUpdated);
    }

    @Test
    public void videoCache_deduplicatesAndFiltersByTtlAndClear() {
        List<VideoInfo> batch = new ArrayList<VideoInfo>();
        batch.add(new VideoInfo("vid1", "First Title", "thumb1", "Chan1", "", "ch1", "1:10", 1000L, new Date(10000L)));
        batch.add(new VideoInfo("vid2", "Second Title", "thumb2", "Chan2", "", "ch2", "0:45", 2000L, new Date(20000L)));
        dbManager.cacheVideos(batch, "trending", "Invidious", "EG", false);

        // Insert duplicate key (vid1, trending, EG) with updated title -> CONFLICT_REPLACE keeps 2 rows total
        List<VideoInfo> updatedBatch = new ArrayList<VideoInfo>();
        updatedBatch.add(new VideoInfo("vid1", "Updated Title", "thumb1b", "Chan1", "", "ch1", "1:10", 1500L, new Date(10000L)));
        dbManager.cacheVideos(updatedBatch, "trending", "Invidious", "EG", false);

        assertEquals(2, dbManager.countRows(OrcaDatabaseHelper.TABLE_VIDEO_CACHE));
        List<VideoInfo> cached = dbManager.getCachedVideos("EG", "trending", OrcaDatabaseManager.CACHE_TTL_MS);
        assertEquals(2, cached.size());

        boolean foundUpdated = false;
        for (int i = 0; i < cached.size(); i++) {
            if ("vid1".equals(cached.get(i).id)) {
                assertEquals("Updated Title", cached.get(i).title);
                foundUpdated = true;
            }
        }
        assertTrue(foundUpdated);

        // Force expiration via negative cutoff? pruneExpiredVideoCache(0) deletes cached_at < now
        // Instead verify explicit old timestamp pruning directly via SQL
        SQLiteDatabase writable = dbManager.getHelper().getWritableDatabase();
        ContentValues oldCv = new ContentValues();
        oldCv.put("cached_at", System.currentTimeMillis() - (OrcaDatabaseManager.CACHE_TTL_MS + 60_000L));
        writable.update(OrcaDatabaseHelper.TABLE_VIDEO_CACHE, oldCv, "video_id = ?", new String[] { "vid2" });

        List<VideoInfo> freshOnly = dbManager.getCachedVideos("EG", "trending", OrcaDatabaseManager.CACHE_TTL_MS);
        assertEquals(1, freshOnly.size());
        assertEquals("vid1", freshOnly.get(0).id);

        int pruned = dbManager.pruneExpiredVideoCache(OrcaDatabaseManager.CACHE_TTL_MS);
        assertEquals(1, pruned);
        assertEquals(1, dbManager.countRows(OrcaDatabaseHelper.TABLE_VIDEO_CACHE));

        int cleared = dbManager.clearVideoCache();
        assertEquals(1, cleared);
        assertEquals(0, dbManager.countRows(OrcaDatabaseHelper.TABLE_VIDEO_CACHE));
    }

    @Test
    public void watchHistoryInteractionsAndSearch_roundTripCorrectly() {
        dbManager.recordWatchProgress("v100", "Desert Road", "ORCA Travel", "trending", 42L, 85.0f);
        List<OrcaDatabaseManager.WatchHistoryEntry> history = dbManager.getRecentWatchHistory(10);
        assertEquals(1, history.size());
        assertEquals("v100", history.get(0).videoId);
        assertEquals("ORCA Travel", history.get(0).channel);
        assertEquals(42L, history.get(0).watchDurationSeconds);
        assertEquals(85.0f, history.get(0).completionPercentage, 0.01f);

        dbManager.recordInteraction("v100", OrcaDatabaseManager.INTERACTION_LIKE, "ORCA Travel", "trending");
        dbManager.recordInteraction("v100", OrcaDatabaseManager.INTERACTION_SHARE, "ORCA Travel", "trending");
        assertTrue(dbManager.hasInteraction("v100", OrcaDatabaseManager.INTERACTION_LIKE));
        assertTrue(dbManager.hasInteraction("v100", OrcaDatabaseManager.INTERACTION_SHARE));

        Map<String, Integer> weights = dbManager.getInteractionWeightsByVideo();
        assertEquals(Integer.valueOf(7), weights.get("v100"));

        dbManager.removeInteraction("v100", OrcaDatabaseManager.INTERACTION_LIKE);
        assertFalse(dbManager.hasInteraction("v100", OrcaDatabaseManager.INTERACTION_LIKE));

        dbManager.recordSearchQuery("cairo skyline");
        dbManager.recordSearchQuery("android architecture");
        List<String> searches = dbManager.getRecentSearchQueries(5);
        assertEquals(2, searches.size());
        assertTrue(searches.contains("cairo skyline"));
        assertTrue(searches.contains("android architecture"));
    }

    @Test
    public void migration_v1ToV2_preservesExistingDataAndAddsColumns() {
        SQLiteDatabase memDb = SQLiteDatabase.create(null);
        try {
            OrcaDatabaseHelper.createSchemaV1(memDb);

            memDb.execSQL("INSERT INTO " + OrcaDatabaseHelper.TABLE_REGIONAL_PREFS
                    + " (id, user_country, country_name, detection_source, auto_detect, regional_enabled, global_enabled, last_updated)"
                    + " VALUES (1, 'SA', 'Saudi Arabia', 'manual', 1, 1, 1, 555)");
            memDb.execSQL("INSERT INTO " + OrcaDatabaseHelper.TABLE_WATCH_HISTORY
                    + " (video_id, watched_at, watch_duration, completion_percentage)"
                    + " VALUES ('legacyVid1', 9999, 60, 90.0)");
            memDb.execSQL("INSERT INTO " + OrcaDatabaseHelper.TABLE_USER_INTERACTIONS
                    + " (video_id, interaction_type, created_at)"
                    + " VALUES ('legacyVid1', 'like', 8888)");

            dbManager.getHelper().onUpgrade(memDb, 1, 2);

            assertTrue(OrcaDatabaseHelper.hasColumn(memDb, OrcaDatabaseHelper.TABLE_VIDEO_CACHE, "duration_seconds"));
            assertTrue(OrcaDatabaseHelper.hasColumn(memDb, OrcaDatabaseHelper.TABLE_VIDEO_CACHE, "is_short"));
            assertTrue(OrcaDatabaseHelper.hasColumn(memDb, OrcaDatabaseHelper.TABLE_WATCH_HISTORY, "title"));
            assertTrue(OrcaDatabaseHelper.hasColumn(memDb, OrcaDatabaseHelper.TABLE_WATCH_HISTORY, "channel"));
            assertTrue(OrcaDatabaseHelper.hasColumn(memDb, OrcaDatabaseHelper.TABLE_WATCH_HISTORY, "category"));
            assertTrue(OrcaDatabaseHelper.hasColumn(memDb, OrcaDatabaseHelper.TABLE_USER_INTERACTIONS, "channel"));
            assertTrue(OrcaDatabaseHelper.hasColumn(memDb, OrcaDatabaseHelper.TABLE_USER_INTERACTIONS, "category"));

            Cursor prefCursor = memDb.rawQuery(
                    "SELECT user_country, detection_source FROM " + OrcaDatabaseHelper.TABLE_REGIONAL_PREFS + " WHERE id = 1",
                    null);
            try {
                assertTrue(prefCursor.moveToFirst());
                assertEquals("SA", prefCursor.getString(0));
                assertEquals("manual", prefCursor.getString(1));
            } finally {
                prefCursor.close();
            }

            Cursor histCursor = memDb.rawQuery(
                    "SELECT video_id, watch_duration FROM " + OrcaDatabaseHelper.TABLE_WATCH_HISTORY,
                    null);
            try {
                assertTrue(histCursor.moveToFirst());
                assertEquals("legacyVid1", histCursor.getString(0));
                assertEquals(60, histCursor.getInt(1));
            } finally {
                histCursor.close();
            }
        } finally {
            memDb.close();
        }
    }

    @Test
    public void regionDetector_neverOverwritesManualOverrideOnStartup() {
        OrcaDatabaseManager.init(context);
        RegionDetector.setManualCountry("SA");

        final RegionalPreferences[] callbackResult = new RegionalPreferences[1];
        final boolean[] detectedFromNet = new boolean[] { true };

        RegionDetector.detectOnStartupIfNeeded(context, new RegionDetector.DetectionCallback() {
            @Override
            public void onResult(RegionalPreferences preferences, boolean detectedFromNetwork) {
                callbackResult[0] = preferences;
                detectedFromNet[0] = detectedFromNetwork;
            }
        });

        assertFalse(detectedFromNet[0]);
        assertEquals("SA", callbackResult[0].userCountry);
        assertEquals(RegionalPreferences.SOURCE_MANUAL, callbackResult[0].detectionSource);
        assertTrue(callbackResult[0].isManualOverride());
    }
}
