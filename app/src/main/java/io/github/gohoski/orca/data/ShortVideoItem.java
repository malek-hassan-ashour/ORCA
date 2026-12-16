/*
 * ORCA — Android Video Client (based on notPipe)
 * Copyright © 2026 Malek Hassan Ashour. Licensed under GPL-3.0-only.
 * SPDX-License-Identifier: GPL-3.0-only
 */
package io.github.gohoski.orca.data;

/**
 * Verified vertical short video candidate for ORCA Shorts.
 */
public class ShortVideoItem {
    public static final String REASON_EXPLICIT_FLAG = "explicit_flag";
    public static final String REASON_SHORTS_URL = "shorts_url";
    public static final String REASON_VERIFIED_QUERY = "verified_query";

    public final VideoInfo video;
    public final int durationSeconds;
    public final boolean explicitShortFlag;
    public final String detectionReason;
    public final String countryCode;
    public final String source;

    public ShortVideoItem(
            VideoInfo video,
            int durationSeconds,
            boolean explicitShortFlag,
            String detectionReason,
            String countryCode,
            String source) {
        this.video = video;
        this.durationSeconds = durationSeconds;
        this.explicitShortFlag = explicitShortFlag;
        this.detectionReason = detectionReason;
        this.countryCode = countryCode;
        this.source = source;
    }
}
