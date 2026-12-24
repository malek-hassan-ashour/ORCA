/*
 * ORCA — Android Video Client
 * Copyright © 2026 Malek Hassan Ashour. Licensed under GPL-3.0-only.
 * SPDX-License-Identifier: GPL-3.0-only
 */
package io.github.gohoski.orca.discovery;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import io.github.gohoski.orca.data.VideoInfo;

/**
 * Pure Java deduplicating accumulator for continuous video feeds and channel lists.
 * Tracks seen video IDs, preserves existing list order on append, and detects
 * when an upstream provider stops returning new unique items.
 */
public class FeedPaginator {
    private final List<VideoInfo> items = new ArrayList<VideoInfo>();
    private final Set<String> seenIds = new HashSet<String>();
    private int currentPage = 0;
    private String nextPageToken = "";
    private boolean hasMore = true;
    private boolean loading = false;

    public List<VideoInfo> getItems() {
        return items;
    }

    public int getCurrentPage() {
        return currentPage;
    }

    public String getNextPageToken() {
        return nextPageToken;
    }

    public boolean hasMore() {
        return hasMore;
    }

    public boolean isLoading() {
        return loading;
    }

    public void setLoading(boolean loading) {
        this.loading = loading;
    }

    public void setNextPageToken(String token) {
        this.nextPageToken = token != null ? token : "";
    }

    public void setHasMore(boolean hasMore) {
        this.hasMore = hasMore;
    }

    public void reset() {
        items.clear();
        seenIds.clear();
        currentPage = 0;
        nextPageToken = "";
        hasMore = true;
        loading = false;
    }

    /**
     * Appends unique non-null videos (deduplicated by video ID).
     *
     * @return number of newly added unique videos
     */
    public int appendPage(List<VideoInfo> incoming, int pageNumber, String newNextToken, boolean providerHasMore) {
        int added = 0;
        if (incoming != null) {
            for (int i = 0; i < incoming.size(); i++) {
                VideoInfo v = incoming.get(i);
                if (v == null || v.id == null || v.id.trim().length() == 0) continue;
                String key = v.id.trim();
                if (seenIds.add(key)) {
                    items.add(v);
                    added++;
                }
            }
        }
        if (pageNumber > currentPage) {
            currentPage = pageNumber;
        }
        this.nextPageToken = newNextToken != null ? newNextToken : "";
        this.hasMore = providerHasMore && added > 0;
        this.loading = false;
        return added;
    }

    /**
     * Checks whether scrolling near the bottom should trigger loading the next page.
     */
    public boolean shouldLoadMore(int firstVisible, int visibleCount, int totalCount, int threshold) {
        if (loading || !hasMore || totalCount <= 0) return false;
        return (firstVisible + visibleCount) >= (totalCount - Math.max(1, threshold));
    }
}
