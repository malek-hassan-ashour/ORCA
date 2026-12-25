/*
 * ORCA — Android Video Client
 * Copyright © 2026 Malek Hassan Ashour. Licensed under GPL-3.0-only.
 * SPDX-License-Identifier: GPL-3.0-only
 */
package io.github.gohoski.orca.intelligence;

import android.content.Context;
import android.content.SharedPreferences;
import android.database.sqlite.SQLiteDatabase;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import io.github.gohoski.orca.data.LocalSubscription;
import io.github.gohoski.orca.db.OrcaDatabaseHelper;
import io.github.gohoski.orca.db.OrcaDatabaseManager;

/**
 * Local-first Subscription Manager for ORCA Intelligence v1.3.0.
 * Handles one-time safe migration from legacy SharedPreferences("orca_subs")
 * into SQLite local_subscriptions without deleting or modifying legacy keys.
 */
public class SubscriptionManager {
    public static final String LEGACY_SUBS_PREFS = "orca_subs";
    public static final String LEGACY_SUBS_IDS_KEY = "subs_ids";
    public static final String META_LEGACY_MIGRATED_KEY = "orca_subs_migrated_v1";

    private static final Object MIGRATION_LOCK = new Object();

    private final OrcaDatabaseManager dbManager;

    public SubscriptionManager(OrcaDatabaseManager dbManager) {
        this.dbManager = dbManager;
    }

    public static SubscriptionManager getDefault() {
        if (!OrcaDatabaseManager.isInitialized()) {
            return null;
        }
        return new SubscriptionManager(OrcaDatabaseManager.getInstance());
    }

    /**
     * Runs the one-time legacy subscription migration asynchronously on the DB executor.
     */
    public static void migrateLegacySubscriptionsAsync(final Context context) {
        if (context == null || !OrcaDatabaseManager.isInitialized()) {
            return;
        }
        final Context appContext = context.getApplicationContext();
        final OrcaDatabaseManager db = OrcaDatabaseManager.getInstance();
        db.runAsync(new Runnable() {
            @Override
            public void run() {
                new SubscriptionManager(db).migrateLegacySubscriptions(appContext);
            }
        });
    }

    /**
     * Migrates channel IDs from SharedPreferences("orca_subs") into local_subscriptions once.
     * Safe and idempotent: never clears, modifies, or deletes orca_subs.
     *
     * @return number of newly migrated channel records (0 if already migrated or empty)
     */
    public int migrateLegacySubscriptions(Context context) {
        if (context == null || dbManager == null) {
            return 0;
        }
        synchronized (MIGRATION_LOCK) {
            if ("1".equals(dbManager.getIntelligenceMeta(META_LEGACY_MIGRATED_KEY))) {
                return 0;
            }
            SharedPreferences prefs = context.getSharedPreferences(LEGACY_SUBS_PREFS, Context.MODE_PRIVATE);
            String rawIds = prefs.getString(LEGACY_SUBS_IDS_KEY, "");
            Set<String> validIds = parseValidChannelIds(rawIds);

            int migrated = 0;
            long now = System.currentTimeMillis();
            SQLiteDatabase db = dbManager.getHelper().getWritableDatabase();
            db.beginTransaction();
            try {
                for (String channelId : validIds) {
                    LocalSubscription existing = dbManager.getLocalSubscription(channelId);
                    if (existing == null) {
                        dbManager.addLocalSubscription(new LocalSubscription(
                                channelId,
                                channelId,
                                "",
                                -1,
                                now,
                                true,
                                0L,
                                false,
                                "",
                                now
                        ));
                        migrated++;
                    }
                }
                dbManager.setIntelligenceMeta(META_LEGACY_MIGRATED_KEY, "1");
                db.setTransactionSuccessful();
            } finally {
                db.endTransaction();
            }
            return migrated;
        }
    }

    public void subscribe(String channelId, String channelName, String avatarUrl, int subscriberCount) {
        if (dbManager == null || !isValidChannelId(channelId)) return;
        String id = channelId.trim();
        LocalSubscription existing = dbManager.getLocalSubscription(id);
        long now = System.currentTimeMillis();
        String name = (channelName != null && channelName.trim().length() > 0)
                ? channelName.trim()
                : (existing != null && existing.channelName.length() > 0 ? existing.channelName : id);
        String avatar = (avatarUrl != null && avatarUrl.trim().length() > 0)
                ? avatarUrl.trim()
                : (existing != null ? existing.avatarUrl : "");
        int subs = subscriberCount >= 0
                ? subscriberCount
                : (existing != null ? existing.subscriberCount : -1);
        boolean excluded = existing != null && existing.excludedFromRecs;
        long lastFetched = existing != null ? existing.lastFetchedAt : 0L;
        String desc = existing != null ? existing.description : "";

        dbManager.addLocalSubscription(new LocalSubscription(
                id,
                name,
                avatar,
                subs,
                now,
                true,
                lastFetched,
                excluded,
                desc,
                now
        ));
    }

    /**
     * Soft-unsubscribes so watch history and exclusion preferences stay intact.
     */
    public void unsubscribe(String channelId) {
        if (dbManager == null || !isValidChannelId(channelId)) return;
        dbManager.deactivateLocalSubscription(channelId.trim());
    }

    public void setExcludedFromRecommendations(String channelId, String channelName, boolean excluded) {
        if (dbManager == null || !isValidChannelId(channelId)) return;
        dbManager.setChannelExcludedFromRecs(channelId.trim(), channelName, excluded);
    }

    public boolean isSubscribed(String channelId) {
        if (dbManager == null || !isValidChannelId(channelId)) return false;
        return dbManager.isLocallySubscribed(channelId.trim());
    }

    public List<LocalSubscription> getActiveSubscriptions() {
        return dbManager.getLocalSubscriptions();
    }

    public List<LocalSubscription> getExcludedChannels() {
        return dbManager.getExcludedChannels();
    }

    public static Set<String> parseValidChannelIds(String rawIds) {
        Set<String> result = new HashSet<String>();
        if (rawIds == null || rawIds.trim().length() == 0) {
            return result;
        }
        String[] parts = rawIds.split("[;,]+");
        for (int i = 0; i < parts.length; i++) {
            String candidate = parts[i].trim();
            if (isValidChannelId(candidate)) {
                result.add(candidate);
            }
        }
        return result;
    }

    public static boolean isValidChannelId(String channelId) {
        if (channelId == null) return false;
        String trimmed = channelId.trim();
        if (trimmed.length() < 3 || trimmed.length() > 128) return false;
        for (int i = 0; i < trimmed.length(); i++) {
            char c = trimmed.charAt(i);
            if (Character.isWhitespace(c) || c == ';' || c == ',') {
                return false;
            }
        }
        return true;
    }
}
