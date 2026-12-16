/*
 * ORCA — Android Video Client (based on notPipe)
 * Copyright © 2026 Malek Hassan Ashour. Licensed under GPL-3.0-only.
 * SPDX-License-Identifier: GPL-3.0-only
 */
package io.github.gohoski.orca.data;

/**
 * Persisted state for ORCA Regional Discovery preferences.
 */
public class RegionalPreferences {
    public static final String SOURCE_AUTO_IP = "ip_geolocation";
    public static final String SOURCE_MANUAL = "manual";
    public static final String SOURCE_DEFAULT = "default";
    public static final String DEFAULT_COUNTRY_CODE = "US";
    public static final String DEFAULT_COUNTRY_NAME = "United States";

    public final String userCountry;
    public final String countryName;
    public final String detectionSource;
    public final boolean autoDetect;
    public final boolean regionalEnabled;
    public final boolean globalEnabled;
    public final long lastUpdated;

    public RegionalPreferences(
            String userCountry,
            String countryName,
            String detectionSource,
            boolean autoDetect,
            boolean regionalEnabled,
            boolean globalEnabled,
            long lastUpdated) {
        this.userCountry = (userCountry != null && userCountry.length() == 2)
                ? userCountry.toUpperCase(java.util.Locale.US)
                : DEFAULT_COUNTRY_CODE;
        this.countryName = (countryName != null && countryName.trim().length() > 0)
                ? countryName
                : DEFAULT_COUNTRY_NAME;
        this.detectionSource = (detectionSource != null && detectionSource.trim().length() > 0)
                ? detectionSource
                : SOURCE_DEFAULT;
        this.autoDetect = autoDetect;
        this.regionalEnabled = regionalEnabled;
        this.globalEnabled = globalEnabled;
        this.lastUpdated = lastUpdated;
    }

    public static RegionalPreferences createDefault() {
        return new RegionalPreferences(
                DEFAULT_COUNTRY_CODE,
                DEFAULT_COUNTRY_NAME,
                SOURCE_DEFAULT,
                true,
                true,
                true,
                0L
        );
    }

    public boolean isManualOverride() {
        return SOURCE_MANUAL.equals(detectionSource);
    }
}
