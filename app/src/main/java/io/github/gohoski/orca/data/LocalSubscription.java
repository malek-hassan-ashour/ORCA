/*
 * ORCA — Android Video Client
 * Copyright © 2026 Malek Hassan Ashour. Licensed under GPL-3.0-only.
 * SPDX-License-Identifier: GPL-3.0-only
 */
package io.github.gohoski.orca.data;

/**
 * Represents a locally persisted channel subscription stored in SQLite.
 * Works offline without requiring any remote account or backend sign-in.
 */
public class LocalSubscription {
    public final String channelId;
    public final String channelName;
    public final String avatarUrl;
    public final int subscriberCount;
    public final long subscribedAt;
    public final boolean isActive;
    public final long lastFetchedAt;
    public final boolean excludedFromRecs;
    public final String description;
    public final long lastUpdatedAt;

    public LocalSubscription(
            String channelId,
            String channelName,
            String avatarUrl,
            int subscriberCount,
            long subscribedAt) {
        this(channelId, channelName, avatarUrl, subscriberCount, subscribedAt,
                true, 0L, false, "", subscribedAt);
    }

    public LocalSubscription(
            String channelId,
            String channelName,
            String avatarUrl,
            int subscriberCount,
            long subscribedAt,
            boolean isActive,
            long lastFetchedAt,
            boolean excludedFromRecs,
            String description,
            long lastUpdatedAt) {
        this.channelId = channelId != null ? channelId : "";
        this.channelName = channelName != null ? channelName : "";
        this.avatarUrl = avatarUrl != null ? avatarUrl : "";
        this.subscriberCount = subscriberCount;
        this.subscribedAt = subscribedAt;
        this.isActive = isActive;
        this.lastFetchedAt = lastFetchedAt;
        this.excludedFromRecs = excludedFromRecs;
        this.description = description != null ? description : "";
        this.lastUpdatedAt = lastUpdatedAt;
    }

    public ChannelInfo toChannelInfo() {
        return new ChannelInfo(channelId, channelName, avatarUrl);
    }
}
