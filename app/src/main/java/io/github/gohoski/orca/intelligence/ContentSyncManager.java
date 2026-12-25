/*
 * ORCA — Android Video Client
 * Copyright © 2026 Malek Hassan Ashour. Licensed under GPL-3.0-only.
 * SPDX-License-Identifier: GPL-3.0-only
 */
package io.github.gohoski.orca.intelligence;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import io.github.gohoski.orca.api.Manager;
import io.github.gohoski.orca.api.Metadata;
import io.github.gohoski.orca.data.LocalSubscription;
import io.github.gohoski.orca.data.VideoInfo;
import io.github.gohoski.orca.db.OrcaDatabaseManager;

/**
 * Bounded-concurrency local subscription feed synchronizer.
 * Uses per-channel cooldown, deduplicates by videoId, keeps cached videos on failure,
 * and never downloads media files or runs background daemons.
 */
public class ContentSyncManager {
    public static final int MAX_CONCURRENT_WORKERS = 2;
    public static final long DEFAULT_COOLDOWN_MS = 15L * 60L * 1000L; // 15 minutes
    public static final int DEFAULT_FEED_LIMIT = 80;

    public enum SyncStatus {
        SUCCESS,
        PARTIAL,
        OFFLINE,
        EMPTY,
        NO_SUBSCRIPTIONS,
        CANCELLED
    }

    public interface ChannelFetcher {
        List<VideoInfo> fetchLatestVideos(String channelId) throws IOException;
    }

    public static class SyncResult {
        public final SyncStatus status;
        public final int channelsAttempted;
        public final int channelsSucceeded;
        public final int channelsFailed;
        public final int videosFetched;
        public final List<VideoInfo> videos;

        public SyncResult(
                SyncStatus status,
                int channelsAttempted,
                int channelsSucceeded,
                int channelsFailed,
                int videosFetched,
                List<VideoInfo> videos) {
            this.status = status;
            this.channelsAttempted = channelsAttempted;
            this.channelsSucceeded = channelsSucceeded;
            this.channelsFailed = channelsFailed;
            this.videosFetched = videosFetched;
            this.videos = videos != null ? videos : new ArrayList<VideoInfo>();
        }
    }

    private final OrcaDatabaseManager dbManager;
    private final ChannelFetcher fetcher;
    private final long cooldownMs;

    public ContentSyncManager(OrcaDatabaseManager dbManager) {
        this(dbManager, new DefaultChannelFetcher(), DEFAULT_COOLDOWN_MS);
    }

    public ContentSyncManager(OrcaDatabaseManager dbManager, ChannelFetcher fetcher, long cooldownMs) {
        this.dbManager = dbManager;
        this.fetcher = fetcher != null ? fetcher : new DefaultChannelFetcher();
        this.cooldownMs = Math.max(0L, cooldownMs);
    }

    public List<VideoInfo> getCachedFeed(int limit) {
        if (dbManager == null) {
            return new ArrayList<VideoInfo>();
        }
        return dedupeAndSortVideos(dbManager.getSubscriptionFeedVideos(Math.max(1, limit)));
    }

    /**
     * Synchronizes active subscriptions using bounded concurrency and cooldown gating.
     */
    public SyncResult syncActiveSubscriptions(boolean force, AtomicBoolean cancelledFlag) {
        if (dbManager == null) {
            return new SyncResult(SyncStatus.OFFLINE, 0, 0, 0, 0, new ArrayList<VideoInfo>());
        }
        List<LocalSubscription> subs = dbManager.getLocalSubscriptions();
        if (subs.isEmpty()) {
            return new SyncResult(SyncStatus.NO_SUBSCRIPTIONS, 0, 0, 0, 0, new ArrayList<VideoInfo>());
        }

        long now = System.currentTimeMillis();
        final List<LocalSubscription> toFetch = new ArrayList<LocalSubscription>();
        for (int i = 0; i < subs.size(); i++) {
            LocalSubscription sub = subs.get(i);
            if (force || isDueForSync(sub.channelId, now)) {
                toFetch.add(sub);
            }
        }

        if (toFetch.isEmpty()) {
            List<VideoInfo> cached = getCachedFeed(DEFAULT_FEED_LIMIT);
            SyncStatus status = cached.isEmpty() ? SyncStatus.EMPTY : SyncStatus.SUCCESS;
            return new SyncResult(status, 0, 0, 0, 0, cached);
        }

        if (cancelledFlag != null && cancelledFlag.get()) {
            return new SyncResult(SyncStatus.CANCELLED, 0, 0, 0, 0, getCachedFeed(DEFAULT_FEED_LIMIT));
        }

        final AtomicInteger succeeded = new AtomicInteger(0);
        final AtomicInteger failed = new AtomicInteger(0);
        final AtomicInteger fetchedCount = new AtomicInteger(0);

        int workerCount = Math.min(MAX_CONCURRENT_WORKERS, Math.max(1, toFetch.size()));
        ExecutorService executor = Executors.newFixedThreadPool(workerCount);
        try {
            List<Callable<Void>> tasks = new ArrayList<Callable<Void>>();
            for (int i = 0; i < toFetch.size(); i++) {
                final LocalSubscription sub = toFetch.get(i);
                tasks.add(new Callable<Void>() {
                    @Override
                    public Void call() {
                        if (cancelledFlag != null && cancelledFlag.get()) {
                            return null;
                        }
                        syncSingleChannel(sub, cancelledFlag, succeeded, failed, fetchedCount);
                        return null;
                    }
                });
            }
            List<Future<Void>> futures = executor.invokeAll(tasks);
            for (int i = 0; i < futures.size(); i++) {
                try {
                    futures.get(i).get();
                } catch (Exception ignored) {
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return new SyncResult(SyncStatus.CANCELLED, toFetch.size(),
                    succeeded.get(), failed.get(), fetchedCount.get(), getCachedFeed(DEFAULT_FEED_LIMIT));
        } finally {
            executor.shutdownNow();
        }

        if (cancelledFlag != null && cancelledFlag.get()) {
            return new SyncResult(SyncStatus.CANCELLED, toFetch.size(),
                    succeeded.get(), failed.get(), fetchedCount.get(), getCachedFeed(DEFAULT_FEED_LIMIT));
        }

        List<VideoInfo> merged = getCachedFeed(DEFAULT_FEED_LIMIT);
        SyncStatus status;
        if (succeeded.get() > 0 && failed.get() == 0) {
            status = merged.isEmpty() ? SyncStatus.EMPTY : SyncStatus.SUCCESS;
        } else if (succeeded.get() > 0 && failed.get() > 0) {
            status = SyncStatus.PARTIAL;
        } else if (failed.get() > 0) {
            status = merged.isEmpty() ? SyncStatus.OFFLINE : SyncStatus.PARTIAL;
        } else {
            status = merged.isEmpty() ? SyncStatus.EMPTY : SyncStatus.SUCCESS;
        }

        return new SyncResult(status, toFetch.size(), succeeded.get(), failed.get(), fetchedCount.get(), merged);
    }

    private void syncSingleChannel(
            LocalSubscription sub,
            AtomicBoolean cancelledFlag,
            AtomicInteger succeeded,
            AtomicInteger failed,
            AtomicInteger fetchedCount) {
        long attemptAt = System.currentTimeMillis();
        OrcaDatabaseManager.ChannelSyncState prev = dbManager.getChannelSyncState(sub.channelId);
        long prevSuccess = prev != null ? prev.lastSuccessAt : 0L;

        try {
            List<VideoInfo> videos = fetcher.fetchLatestVideos(sub.channelId);
            if (cancelledFlag != null && cancelledFlag.get()) {
                return;
            }
            if (videos != null && !videos.isEmpty()) {
                List<VideoInfo> unique = dedupeAndSortVideos(videos);
                long fetchedAt = System.currentTimeMillis();
                dbManager.upsertSubscriptionFeedVideos(sub.channelId, sub.channelName, unique, fetchedAt);

                String enrichedName = sub.channelName;
                for (int i = 0; i < unique.size(); i++) {
                    VideoInfo v = unique.get(i);
                    if (v.channel != null && v.channel.trim().length() > 0
                            && (enrichedName.length() == 0 || enrichedName.equals(sub.channelId))) {
                        enrichedName = v.channel.trim();
                        break;
                    }
                }
                dbManager.updateLocalSubscriptionMetadata(sub.channelId, enrichedName, null, -1, null, fetchedAt);
                dbManager.upsertChannelSyncState(new OrcaDatabaseManager.ChannelSyncState(
                        sub.channelId, attemptAt, fetchedAt, "success", "", ""));
                fetchedCount.addAndGet(unique.size());
                succeeded.incrementAndGet();
            } else {
                long doneAt = System.currentTimeMillis();
                dbManager.upsertChannelSyncState(new OrcaDatabaseManager.ChannelSyncState(
                        sub.channelId, attemptAt, doneAt, "empty", "", ""));
                succeeded.incrementAndGet();
            }
        } catch (IOException e) {
            dbManager.upsertChannelSyncState(new OrcaDatabaseManager.ChannelSyncState(
                    sub.channelId, attemptAt, prevSuccess, "error", "",
                    e.getMessage() != null ? e.getMessage() : "network_error"));
            failed.incrementAndGet();
        } catch (RuntimeException e) {
            dbManager.upsertChannelSyncState(new OrcaDatabaseManager.ChannelSyncState(
                    sub.channelId, attemptAt, prevSuccess, "error", "",
                    e.getMessage() != null ? e.getMessage() : "unexpected_error"));
            failed.incrementAndGet();
        }
    }

    private boolean isDueForSync(String channelId, long nowMs) {
        OrcaDatabaseManager.ChannelSyncState state = dbManager.getChannelSyncState(channelId);
        if (state == null) {
            return true;
        }
        return (nowMs - state.lastAttemptAt) >= cooldownMs;
    }

    public static List<VideoInfo> dedupeAndSortVideos(List<VideoInfo> input) {
        if (input == null || input.isEmpty()) {
            return new ArrayList<VideoInfo>();
        }
        Set<String> seen = new HashSet<String>();
        List<VideoInfo> result = new ArrayList<VideoInfo>();
        for (int i = 0; i < input.size(); i++) {
            VideoInfo v = input.get(i);
            if (v == null || v.id == null || v.id.trim().length() == 0) {
                continue;
            }
            if (seen.add(v.id.trim())) {
                result.add(v);
            }
        }
        Collections.sort(result, new Comparator<VideoInfo>() {
            @Override
            public int compare(VideoInfo a, VideoInfo b) {
                long ta = a.publishedAt != null ? a.publishedAt.getTime() : 0L;
                long tb = b.publishedAt != null ? b.publishedAt.getTime() : 0L;
                return Long.compare(tb, ta);
            }
        });
        return result;
    }

    private static class DefaultChannelFetcher implements ChannelFetcher {
        @Override
        public List<VideoInfo> fetchLatestVideos(String channelId) throws IOException {
            Metadata meta;
            try {
                meta = Manager.getInstance().getMetadata();
            } catch (IllegalStateException e) {
                throw new IOException("API Manager not initialized", e);
            }
            if (meta == null) {
                throw new IOException("No metadata source available");
            }
            return meta.getChannelVideos(channelId, 0);
        }
    }
}
