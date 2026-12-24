/*
 * ORCA — Android Video Client
 * Copyright © 2026 Malek Hassan Ashour. Licensed under GPL-3.0-only.
 * SPDX-License-Identifier: GPL-3.0-only
 */
package io.github.gohoski.orca.data;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Generic paginated response wrapper carrying items, an optional continuation token,
 * and whether more pages may exist from the upstream provider.
 */
public class PagedResult<T> {
    public final List<T> items;
    public final String nextPageToken;
    public final boolean hasMore;
    public final String sourceLabel;

    public PagedResult(List<T> items, String nextPageToken, boolean hasMore) {
        this(items, nextPageToken, hasMore, "");
    }

    public PagedResult(List<T> items, String nextPageToken, boolean hasMore, String sourceLabel) {
        this.items = items != null
                ? new ArrayList<T>(items)
                : new ArrayList<T>();
        this.nextPageToken = nextPageToken != null ? nextPageToken : "";
        this.hasMore = hasMore;
        this.sourceLabel = sourceLabel != null ? sourceLabel : "";
    }

    public static <T> PagedResult<T> empty() {
        return new PagedResult<T>(Collections.<T>emptyList(), "", false, "");
    }
}
