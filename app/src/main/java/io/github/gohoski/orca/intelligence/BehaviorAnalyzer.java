/*
 * ORCA — Android Video Client
 * Copyright © 2026 Malek Hassan Ashour. Licensed under GPL-3.0-only.
 * SPDX-License-Identifier: GPL-3.0-only
 */
package io.github.gohoski.orca.intelligence;

import java.util.UUID;

import io.github.gohoski.orca.config.ConfigManager;
import io.github.gohoski.orca.db.OrcaDatabaseManager;

/**
 * Throttled, deduplicated local behavior tracker for ORCA Intelligence v1.3.0.
 * Never writes every second, respects the user's behavior-analysis privacy toggle,
 * and feeds newly accepted signals directly into InterestProfiler.
 */
public class BehaviorAnalyzer {
    public static final String EVENT_VIDEO_OPENED = "VIDEO_OPENED";
    public static final String EVENT_WATCH_PROGRESS = "WATCH_PROGRESS";
    public static final String EVENT_VIDEO_COMPLETED = "VIDEO_COMPLETED";
    public static final String EVENT_VIDEO_SKIPPED = "VIDEO_SKIPPED";
    public static final String EVENT_VIDEO_LIKED = "VIDEO_LIKED";
    public static final String EVENT_VIDEO_DISLIKED = "VIDEO_DISLIKED";
    public static final String EVENT_VIDEO_SAVED = "VIDEO_SAVED";
    public static final String EVENT_CHANNEL_SUBSCRIBED = "CHANNEL_SUBSCRIBED";
    public static final String EVENT_CHANNEL_UNSUBSCRIBED = "CHANNEL_UNSUBSCRIBED";

    public static final String ENTITY_VIDEO = "video";
    public static final String ENTITY_CHANNEL = "channel";

    private static final int MAX_EVENT_ROWS = 2000;
    private static final int PRUNE_INTERVAL = 50;
    private static int writesSincePrune = 0;

    public interface EnabledProvider {
        boolean isAnalysisEnabled();
    }

    private final OrcaDatabaseManager dbManager;
    private final InterestProfiler profiler;
    private final EnabledProvider enabledProvider;

    public BehaviorAnalyzer(OrcaDatabaseManager dbManager) {
        this(dbManager, new InterestProfiler(dbManager), new ConfigEnabledProvider());
    }

    public BehaviorAnalyzer(
            OrcaDatabaseManager dbManager,
            InterestProfiler profiler,
            EnabledProvider enabledProvider) {
        this.dbManager = dbManager;
        this.profiler = profiler != null ? profiler : new InterestProfiler(dbManager);
        this.enabledProvider = enabledProvider != null ? enabledProvider : new ConfigEnabledProvider();
    }

    public static BehaviorAnalyzer getDefault() {
        if (!OrcaDatabaseManager.isInitialized()) {
            return null;
        }
        return new BehaviorAnalyzer(OrcaDatabaseManager.getInstance());
    }

    public void recordVideoOpenedAsync(
            final String videoId,
            final String channelId,
            final String channelName,
            final String title,
            final String category,
            final String source,
            final String sessionKey) {
        dispatchAsync(new Runnable() {
            @Override
            public void run() {
                recordVideoOpened(videoId, channelId, channelName, title, category, source, sessionKey);
            }
        });
    }

    public boolean recordVideoOpened(
            String videoId,
            String channelId,
            String channelName,
            String title,
            String category,
            String source,
            String sessionKey) {
        String dedupe = ENTITY_VIDEO + ":" + videoId + ":" + EVENT_VIDEO_OPENED + ":" + safe(sessionKey);
        return recordEventInternal(videoId, ENTITY_VIDEO, EVENT_VIDEO_OPENED,
                channelId, channelName, title, category, 0L, 0f, source, dedupe, 0.0);
    }

    public void recordWatchMilestoneAsync(
            final String videoId,
            final String channelId,
            final String channelName,
            final String title,
            final String category,
            final long watchDurationSec,
            final float completionPct,
            final String source,
            final String sessionKey) {
        dispatchAsync(new Runnable() {
            @Override
            public void run() {
                recordWatchMilestone(videoId, channelId, channelName, title, category,
                        watchDurationSec, completionPct, source, sessionKey);
            }
        });
    }

    /**
     * Records throttled watch progress milestones only (30%, 80%, 100%).
     * Intermediate progress values below 30% are ignored to avoid DB churn.
     */
    public boolean recordWatchMilestone(
            String videoId,
            String channelId,
            String channelName,
            String title,
            String category,
            long watchDurationSec,
            float completionPct,
            String source,
            String sessionKey) {
        if (completionPct >= 95f) {
            String dedupe = ENTITY_VIDEO + ":" + videoId + ":" + EVENT_VIDEO_COMPLETED + ":" + safe(sessionKey);
            return recordEventInternal(videoId, ENTITY_VIDEO, EVENT_VIDEO_COMPLETED,
                    channelId, channelName, title, category, watchDurationSec, 100f, source, dedupe, 4.0);
        }
        int bucket;
        double delta;
        if (completionPct >= 80f) {
            bucket = 80;
            delta = 5.0;
        } else if (completionPct >= 30f) {
            bucket = 30;
            delta = 2.0;
        } else {
            return false;
        }
        String dedupe = ENTITY_VIDEO + ":" + videoId + ":" + EVENT_WATCH_PROGRESS + ":" + bucket;
        return recordEventInternal(videoId, ENTITY_VIDEO, EVENT_WATCH_PROGRESS,
                channelId, channelName, title, category, watchDurationSec, completionPct, source, dedupe, delta);
    }

    public void recordVideoSkippedAsync(
            final String videoId,
            final String channelId,
            final String channelName,
            final String title,
            final String category,
            final long watchDurationSec,
            final float completionPct,
            final String source,
            final String sessionKey) {
        dispatchAsync(new Runnable() {
            @Override
            public void run() {
                recordVideoSkipped(videoId, channelId, channelName, title, category,
                        watchDurationSec, completionPct, source, sessionKey);
            }
        });
    }

    public boolean recordVideoSkipped(
            String videoId,
            String channelId,
            String channelName,
            String title,
            String category,
            long watchDurationSec,
            float completionPct,
            String source,
            String sessionKey) {
        if (completionPct >= 30f || watchDurationSec >= 30L) {
            return false;
        }
        int priorSkips = dbManager != null
                ? dbManager.countBehaviorEventsForEntity(videoId, EVENT_VIDEO_SKIPPED) : 0;
        double penalty = priorSkips >= 1 ? -2.0 : -1.0;
        String dedupe = ENTITY_VIDEO + ":" + videoId + ":" + EVENT_VIDEO_SKIPPED + ":" + safe(sessionKey);
        return recordEventInternal(videoId, ENTITY_VIDEO, EVENT_VIDEO_SKIPPED,
                channelId, channelName, title, category, watchDurationSec, completionPct, source, dedupe, penalty);
    }

    public void recordVideoInteractionAsync(
            final String eventType,
            final String videoId,
            final String channelId,
            final String channelName,
            final String title,
            final String category,
            final String source) {
        dispatchAsync(new Runnable() {
            @Override
            public void run() {
                recordVideoInteraction(eventType, videoId, channelId, channelName, title, category, source);
            }
        });
    }

    public boolean recordVideoInteraction(
            String eventType,
            String videoId,
            String channelId,
            String channelName,
            String title,
            String category,
            String source) {
        double delta;
        if (EVENT_VIDEO_LIKED.equals(eventType)) delta = 4.0;
        else if (EVENT_VIDEO_SAVED.equals(eventType)) delta = 3.0;
        else if (EVENT_VIDEO_DISLIKED.equals(eventType)) delta = -5.0;
        else delta = 0.0;

        String dedupe = ENTITY_VIDEO + ":" + videoId + ":" + eventType;
        return recordEventInternal(videoId, ENTITY_VIDEO, eventType,
                channelId, channelName, title, category, 0L, 0f, source, dedupe, delta);
    }

    public void recordChannelSubscriptionChangeAsync(
            final boolean subscribed,
            final String channelId,
            final String channelName,
            final String source) {
        dispatchAsync(new Runnable() {
            @Override
            public void run() {
                recordChannelSubscriptionChange(subscribed, channelId, channelName, source);
            }
        });
    }

    public boolean recordChannelSubscriptionChange(
            boolean subscribed,
            String channelId,
            String channelName,
            String source) {
        String eventType = subscribed ? EVENT_CHANNEL_SUBSCRIBED : EVENT_CHANNEL_UNSUBSCRIBED;
        double delta = subscribed ? 5.0 : -3.0;
        long hourBucket = System.currentTimeMillis() / (60L * 60L * 1000L);
        String dedupe = ENTITY_CHANNEL + ":" + channelId + ":" + eventType + ":" + hourBucket;
        return recordEventInternal(channelId, ENTITY_CHANNEL, eventType,
                channelId, channelName, "", "", 0L, 0f, source, dedupe, delta);
    }

    private boolean recordEventInternal(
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
            String dedupeKey,
            double interestDelta) {
        if (dbManager == null || entityId == null || entityId.trim().length() == 0) {
            return false;
        }
        if (!enabledProvider.isAnalysisEnabled()) {
            return false;
        }
        long now = System.currentTimeMillis();
        OrcaDatabaseManager.BehaviorEventRecord record = new OrcaDatabaseManager.BehaviorEventRecord(
                UUID.randomUUID().toString(),
                entityId.trim(),
                entityType,
                eventType,
                channelId,
                channelName,
                title,
                category,
                watchDurationSec,
                completionPct,
                source,
                now,
                dedupeKey
        );
        boolean inserted = dbManager.insertBehaviorEvent(record);
        if (inserted) {
            if (Math.abs(interestDelta) >= 0.001) {
                profiler.applySignal(channelId, channelName, title, category, interestDelta, now);
            }
            writesSincePrune++;
            if (writesSincePrune >= PRUNE_INTERVAL) {
                writesSincePrune = 0;
                dbManager.pruneOldBehaviorEvents(MAX_EVENT_ROWS);
            }
        }
        return inserted;
    }

    private void dispatchAsync(Runnable runnable) {
        if (dbManager != null) {
            dbManager.runAsync(runnable);
        }
    }

    private static String safe(String s) {
        return (s != null && s.trim().length() > 0) ? s.trim() : "default";
    }

    private static class ConfigEnabledProvider implements EnabledProvider {
        @Override
        public boolean isAnalysisEnabled() {
            try {
                return ConfigManager.getInstance().getConfig().isIntelligenceBehaviorAnalysisEnabled();
            } catch (Exception ignored) {
                return true;
            }
        }
    }
}
