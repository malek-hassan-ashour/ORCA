/*
 * ORCA — Android Video Client (based on notPipe)
 * Copyright © 2026 Malek Hassan Ashour. Licensed under GPL-3.0-only.
 * SPDX-License-Identifier: GPL-3.0-only
 */
package io.github.gohoski.orca.discovery;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import io.github.gohoski.orca.data.ShortVideoItem;
import io.github.gohoski.orca.data.VideoInfo;

/**
 * Strict ORCA Shorts verification rules.
 * Never marks arbitrary trending videos as Shorts solely because duration &lt; 60s.
 * Requires an explicit isShort flag, an explicit /shorts/ URL, or a targeted Shorts
 * query verified with duration between 1 and 180 seconds.
 */
public final class ShortsDetector {
    public static final int MAX_SHORT_SECONDS = 180;

    private ShortsDetector() {}

    /**
     * Evaluates a VideoInfo candidate against strict Shorts classification priority.
     *
     * @return ShortVideoItem if verified, or null if ambiguous / too long / unverified.
     */
    public static ShortVideoItem verifyCandidate(
            VideoInfo video,
            boolean explicitShortFlag,
            String sourceUrl,
            boolean fromTargetedShortsQuery,
            String countryCode,
            String sourceName) {
        if (video == null || video.id == null || video.id.trim().length() == 0) {
            return null;
        }
        int durationSec = parseDurationSeconds(video.duration);
        boolean hasShortsUrl = isShortsUrl(sourceUrl);

        if (durationSec > MAX_SHORT_SECONDS) {
            return null;
        }

        if (explicitShortFlag) {
            return new ShortVideoItem(
                    video,
                    durationSec,
                    true,
                    ShortVideoItem.REASON_EXPLICIT_FLAG,
                    countryCode,
                    sourceName
            );
        }

        if (hasShortsUrl) {
            return new ShortVideoItem(
                    video,
                    durationSec,
                    true,
                    ShortVideoItem.REASON_SHORTS_URL,
                    countryCode,
                    sourceName
            );
        }

        if (fromTargetedShortsQuery && durationSec > 0 && durationSec <= MAX_SHORT_SECONDS) {
            return new ShortVideoItem(
                    video,
                    durationSec,
                    false,
                    ShortVideoItem.REASON_VERIFIED_QUERY,
                    countryCode,
                    sourceName
            );
        }

        return null;
    }

    public static boolean isShortsUrl(String url) {
        if (url == null) return false;
        String lower = url.toLowerCase(java.util.Locale.US);
        return lower.contains("/shorts/");
    }

    public static List<ShortVideoItem> deduplicate(List<ShortVideoItem> items) {
        List<ShortVideoItem> result = new ArrayList<ShortVideoItem>();
        if (items == null) return result;
        Set<String> seen = new LinkedHashSet<String>();
        for (int i = 0; i < items.size(); i++) {
            ShortVideoItem item = items.get(i);
            if (item == null || item.video == null || item.video.id == null) continue;
            if (seen.add(item.video.id)) {
                result.add(item);
            }
        }
        return result;
    }

    public static int parseDurationSeconds(String duration) {
        if (duration == null) return -1;
        String trimmed = duration.trim();
        if (trimmed.length() == 0) return -1;
        String[] parts = trimmed.split(":");
        if (parts.length == 0) return -1;
        int total = 0;
        try {
            for (int i = 0; i < parts.length; i++) {
                String part = parts[i].trim();
                if (part.length() == 0) return -1;
                int value = Integer.parseInt(part);
                if (value < 0) return -1;
                int factor = 1;
                for (int j = i + 1; j < parts.length; j++) {
                    factor *= 60;
                }
                total += value * factor;
            }
            return total;
        } catch (NumberFormatException e) {
            return -1;
        }
    }
}
