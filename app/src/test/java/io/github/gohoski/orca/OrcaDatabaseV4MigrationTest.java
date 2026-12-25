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

import io.github.gohoski.orca.db.OrcaDatabaseHelper;
import io.github.gohoski.orca.db.OrcaDatabaseManager;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * Verifies non-destructive SQLite schema upgrade from v3 to v4 for ORCA Intelligence v1.3.0.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {36})
public class OrcaDatabaseV4MigrationTest {
    private Context context;
    private OrcaDatabaseManager dbManager;
    private String testDbName;

    @Before
    public void setUp() {
        context = RuntimeEnvironment.getApplication();
        testDbName = "test_orca_v4_" + System.nanoTime() + ".db";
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
    public void migration_v3ToV4_preservesAllExistingUserDataAndAddsIntelligenceSchema() {
        SQLiteDatabase memDb = SQLiteDatabase.create(null);
        try {
            OrcaDatabaseHelper.createSchemaV3(memDb);

            memDb.execSQL("INSERT INTO " + OrcaDatabaseHelper.TABLE_LOCAL_SUBSCRIPTIONS
                    + " (channel_id, channel_name, avatar_url, subscriber_count, subscribed_at)"
                    + " VALUES ('UC_LEGACY_1', 'Space Channel', 'https://img/a.png', 12000, 1700000000000)");
            memDb.execSQL("INSERT INTO " + OrcaDatabaseHelper.TABLE_WATCH_HISTORY
                    + " (video_id, title, channel, category, watched_at, watch_duration, completion_percentage, position_ms, duration_ms)"
                    + " VALUES ('vid_old', 'Mars Documentary', 'Space Channel', 'science', 1700000001000, 120, 60.0, 120000, 200000)");
            memDb.execSQL("INSERT INTO " + OrcaDatabaseHelper.TABLE_USER_INTERACTIONS
                    + " (video_id, interaction_type, channel, category, created_at)"
                    + " VALUES ('vid_old', 'like', 'Space Channel', 'science', 1700000002000)");
            memDb.execSQL("INSERT INTO " + OrcaDatabaseHelper.TABLE_DOWNLOADS
                    + " (download_id, video_id, title, state, created_at, updated_at)"
                    + " VALUES ('dl_old', 'vid_old', 'Mars Documentary', 'COMPLETED', 1700000003000, 1700000003000)");

            dbManager.getHelper().onUpgrade(memDb, 3, 4);

            // Check new columns on local_subscriptions
            assertTrue(OrcaDatabaseHelper.hasColumn(memDb, OrcaDatabaseHelper.TABLE_LOCAL_SUBSCRIPTIONS, "is_active"));
            assertTrue(OrcaDatabaseHelper.hasColumn(memDb, OrcaDatabaseHelper.TABLE_LOCAL_SUBSCRIPTIONS, "last_fetched_at"));
            assertTrue(OrcaDatabaseHelper.hasColumn(memDb, OrcaDatabaseHelper.TABLE_LOCAL_SUBSCRIPTIONS, "excluded_from_recs"));
            assertTrue(OrcaDatabaseHelper.hasColumn(memDb, OrcaDatabaseHelper.TABLE_LOCAL_SUBSCRIPTIONS, "description"));
            assertTrue(OrcaDatabaseHelper.hasColumn(memDb, OrcaDatabaseHelper.TABLE_LOCAL_SUBSCRIPTIONS, "last_updated_at"));

            // Existing subscription preserved with defaults
            Cursor sub = memDb.rawQuery(
                    "SELECT channel_id, channel_name, is_active, excluded_from_recs FROM "
                            + OrcaDatabaseHelper.TABLE_LOCAL_SUBSCRIPTIONS,
                    null);
            try {
                assertTrue(sub.moveToFirst());
                assertEquals("UC_LEGACY_1", sub.getString(0));
                assertEquals("Space Channel", sub.getString(1));
                assertEquals(1, sub.getInt(2));
                assertEquals(0, sub.getInt(3));
            } finally {
                sub.close();
            }

            // Existing watch history, interactions, and downloads intact
            assertEquals(1, count(memDb, OrcaDatabaseHelper.TABLE_WATCH_HISTORY));
            assertEquals(1, count(memDb, OrcaDatabaseHelper.TABLE_USER_INTERACTIONS));
            assertEquals(1, count(memDb, OrcaDatabaseHelper.TABLE_DOWNLOADS));

            // New v4 tables exist
            Cursor tables = memDb.rawQuery(
                    "SELECT name FROM sqlite_master WHERE type='table' AND name IN (?, ?, ?, ?, ?)",
                    new String[] {
                            OrcaDatabaseHelper.TABLE_BEHAVIOR_EVENTS,
                            OrcaDatabaseHelper.TABLE_INTEREST_PROFILE,
                            OrcaDatabaseHelper.TABLE_CHANNEL_SYNC_STATE,
                            OrcaDatabaseHelper.TABLE_INTELLIGENCE_META,
                            OrcaDatabaseHelper.TABLE_SUBSCRIPTION_FEED
                    });
            try {
                assertEquals(5, tables.getCount());
            } finally {
                tables.close();
            }
        } finally {
            memDb.close();
        }
    }

    private static int count(SQLiteDatabase db, String table) {
        Cursor c = db.rawQuery("SELECT COUNT(*) FROM " + table, null);
        try {
            return c.moveToFirst() ? c.getInt(0) : 0;
        } finally {
            c.close();
        }
    }
}
