/*
 * ORCA — Android Video Client
 * Copyright © 2026 Malek Hassan Ashour. Licensed under GPL-3.0-only.
 * SPDX-License-Identifier: GPL-3.0-only
 */
package io.github.gohoski.orca;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.List;

import io.github.gohoski.orca.data.DownloadRecord;
import io.github.gohoski.orca.data.LocalSubscription;
import io.github.gohoski.orca.db.OrcaDatabaseHelper;
import io.github.gohoski.orca.db.OrcaDatabaseManager;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * Robolectric tests for ORCA v1.1.1 SQLite schema v3:
 * non-destructive v2 -> v3 migration, playback resume persistence,
 * local offline subscriptions, and background downloads queue CRUD + reconciliation.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {36})
public class OrcaDatabaseV3Test {
    private Context context;
    private OrcaDatabaseManager dbManager;
    private String testDbName;

    @Before
    public void setUp() {
        context = RuntimeEnvironment.getApplication();
        testDbName = "test_orca_v3_" + System.nanoTime() + ".db";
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
    public void migration_v2ToV3_preservesRowsAndAddsNewTablesAndColumns() {
        SQLiteDatabase memDb = SQLiteDatabase.create(null);
        try {
            OrcaDatabaseHelper.createSchemaV2(memDb);

            memDb.execSQL("INSERT INTO " + OrcaDatabaseHelper.TABLE_WATCH_HISTORY
                    + " (video_id, title, channel, category, watched_at, watch_duration, completion_percentage)"
                    + " VALUES ('v2Vid', 'Legacy Title', 'Legacy Channel', 'trending', 123456, 45, 50.0)");
            memDb.execSQL("INSERT INTO " + OrcaDatabaseHelper.TABLE_REGIONAL_PREFS
                    + " (id, user_country, country_name, detection_source, auto_detect, regional_enabled, global_enabled, last_updated)"
                    + " VALUES (1, 'EG', 'Egypt', 'manual', 1, 1, 1, 999)");

            dbManager.getHelper().onUpgrade(memDb, 2, 3);

            assertTrue(OrcaDatabaseHelper.hasColumn(memDb, OrcaDatabaseHelper.TABLE_WATCH_HISTORY, "position_ms"));
            assertTrue(OrcaDatabaseHelper.hasColumn(memDb, OrcaDatabaseHelper.TABLE_WATCH_HISTORY, "duration_ms"));

            Cursor c = memDb.rawQuery(
                    "SELECT video_id, title, position_ms, duration_ms FROM " + OrcaDatabaseHelper.TABLE_WATCH_HISTORY,
                    null);
            try {
                assertTrue(c.moveToFirst());
                assertEquals("v2Vid", c.getString(0));
                assertEquals("Legacy Title", c.getString(1));
                assertEquals(0L, c.getLong(2));
                assertEquals(0L, c.getLong(3));
            } finally {
                c.close();
            }

            Cursor pref = memDb.rawQuery(
                    "SELECT user_country FROM " + OrcaDatabaseHelper.TABLE_REGIONAL_PREFS + " WHERE id = 1",
                    null);
            try {
                assertTrue(pref.moveToFirst());
                assertEquals("EG", pref.getString(0));
            } finally {
                pref.close();
            }

            Cursor tables = memDb.rawQuery(
                    "SELECT name FROM sqlite_master WHERE type='table' AND name IN (?, ?)",
                    new String[] { OrcaDatabaseHelper.TABLE_LOCAL_SUBSCRIPTIONS, OrcaDatabaseHelper.TABLE_DOWNLOADS });
            try {
                assertEquals(2, tables.getCount());
            } finally {
                tables.close();
            }
        } finally {
            memDb.close();
        }
    }

    @Test
    public void playbackPosition_roundTripsAndResetsNearCompletion() {
        dbManager.savePlaybackPosition("vidResume", "Docu", "ORCA", "home", 45_000L, 120_000L);
        assertEquals(45_000L, dbManager.getSavedPlaybackPositionMs("vidResume"));

        // >= 97% completion resets saved resume position to 0
        dbManager.savePlaybackPosition("vidResume", "Docu", "ORCA", "home", 118_000L, 120_000L);
        assertEquals(0L, dbManager.getSavedPlaybackPositionMs("vidResume"));

        dbManager.savePlaybackPosition("vidClear", "Movie", "ORCA", "home", 30_000L, 100_000L);
        assertEquals(30_000L, dbManager.getSavedPlaybackPositionMs("vidClear"));
        dbManager.clearPlaybackPosition("vidClear");
        assertEquals(0L, dbManager.getSavedPlaybackPositionMs("vidClear"));
    }

    @Test
    public void localSubscriptions_crudAndUniquenessWorkOffline() {
        assertFalse(dbManager.isLocallySubscribed("UC123"));
        assertEquals(0, dbManager.getLocalSubscriptionCount());

        dbManager.addLocalSubscription(new LocalSubscription("UC123", "Cinema Hub", "https://img/1.png", 5000, 1000L));
        dbManager.addLocalSubscription(new LocalSubscription("UC123", "Cinema Hub HD", "https://img/2.png", 6000, 2000L));
        dbManager.addLocalSubscription(new LocalSubscription("UC456", "Tech Lab", "", 1200, 3000L));

        assertTrue(dbManager.isLocallySubscribed("UC123"));
        assertEquals(2, dbManager.getLocalSubscriptionCount());

        List<LocalSubscription> all = dbManager.getLocalSubscriptions();
        assertEquals(2, all.size());
        assertEquals("UC456", all.get(0).channelId); // ordered newest first
        assertEquals("Cinema Hub HD", all.get(1).channelName);
        assertEquals(6000, all.get(1).subscriberCount);

        dbManager.removeLocalSubscription("UC123");
        assertFalse(dbManager.isLocallySubscribed("UC123"));
        assertEquals(1, dbManager.getLocalSubscriptionCount());
    }

    @Test
    public void downloads_crudCompletionAndInterruptedReconciliation() {
        DownloadRecord active = new DownloadRecord(
                "dl-1", "vid1", "Active Video", "thumb1", "3:12", "720",
                "invidious.example", "https://invidious.example/stream.mp4",
                "", "", DownloadRecord.STORAGE_INTERNAL_APP,
                DownloadRecord.STATE_DOWNLOADING, 1024L, 4096L, "", 1000L, 1000L);
        DownloadRecord queued = new DownloadRecord(
                "dl-2", "vid2", "Queued Video", "thumb2", "1:45", "360",
                "piped.example", "", "", "", DownloadRecord.STORAGE_SHARED_MEDIASTORE,
                DownloadRecord.STATE_QUEUED, 0L, -1L, "", 2000L, 2000L);
        dbManager.upsertDownload(active);
        dbManager.upsertDownload(queued);

        assertEquals(2, dbManager.getAllDownloads().size());
        DownloadRecord loaded = dbManager.getDownloadById("dl-1");
        assertNotNull(loaded);
        assertEquals(25, loaded.getProgressPercent());

        int reconciled = dbManager.reconcileInterruptedDownloads();
        assertEquals(1, reconciled);
        DownloadRecord paused = dbManager.getDownloadById("dl-1");
        assertNotNull(paused);
        assertEquals(DownloadRecord.STATE_PAUSED, paused.state);
        assertEquals("interrupted", paused.errorMessage);
        assertEquals(DownloadRecord.STATE_QUEUED, dbManager.getDownloadById("dl-2").state);

        dbManager.updateDownloadCompletion(
                "dl-1", "/tmp/video.mp4", "", DownloadRecord.STORAGE_INTERNAL_APP, 4096L);
        DownloadRecord done = dbManager.getLatestDownloadForVideo("vid1");
        assertNotNull(done);
        assertTrue(done.isCompleted());
        assertEquals(100, done.getProgressPercent());
        assertEquals(4096L, done.bytesDownloaded);
        assertEquals("", done.errorMessage);

        dbManager.deleteDownloadRecord("dl-1");
        assertNull(dbManager.getDownloadById("dl-1"));
        assertEquals(1, dbManager.getAllDownloads().size());
    }
}
