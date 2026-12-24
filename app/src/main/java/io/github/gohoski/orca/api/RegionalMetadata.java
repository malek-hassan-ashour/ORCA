/*
 * ORCA — Android Video Client (based on notPipe)
 * Copyright © 2026 Malek Hassan Ashour. Licensed under GPL-3.0-only.
 * SPDX-License-Identifier: GPL-3.0-only
 */
package io.github.gohoski.orca.api;

import java.io.IOException;
import java.util.List;

import io.github.gohoski.orca.data.ShortVideoItem;
import io.github.gohoski.orca.data.VideoInfo;

/**
 * Capability interface for API backends that natively support region-scoped
 * trending feeds, sorted search discovery, or Shorts candidate extraction
 * (Invidious and Piped).
 */
public interface RegionalMetadata {
    String SORT_TRENDING = "trending";
    String SORT_NEWEST = "newest";
    String SORT_MOST_VIEWED = "most_viewed";

    String CATEGORY_TRENDING = "trending";
    String CATEGORY_MUSIC = "music";
    String CATEGORY_GAMING = "gaming";
    String CATEGORY_MOVIES = "movies";

    String getName();

    String getHost();

    List<VideoInfo> getRegionalTrending(String regionCode, String category) throws IOException;

    List<VideoInfo> searchSorted(String query, String sortBy, String regionCode) throws IOException;

    default List<VideoInfo> searchSortedPage(String query, String sortBy, String regionCode, int page) throws IOException {
        if (page > 1) {
            return new java.util.ArrayList<VideoInfo>();
        }
        return searchSorted(query, sortBy, regionCode);
    }

    List<ShortVideoItem> getShortsCandidates(String regionCode, int page) throws IOException;
}
