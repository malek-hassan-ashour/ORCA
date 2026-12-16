/*
 * ORCA — Android Video Client (based on notPipe)
 * Copyright © 2026 Malek Hassan Ashour. Licensed under GPL-3.0-only.
 * SPDX-License-Identifier: GPL-3.0-only
 */
package io.github.gohoski.orca.region;

import android.content.Context;

import java.io.IOException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

import cc.nnproject.json.JSON;
import cc.nnproject.json.JSONObject;
import io.github.gohoski.orca.Utils;
import io.github.gohoski.orca.data.RegionalPreferences;
import io.github.gohoski.orca.db.OrcaDatabaseManager;
import io.github.gohoski.orca.http.HttpClient;
import io.github.gohoski.orca.http.HttpRequest;
import io.github.gohoski.orca.util.CountryUtils;

/**
 * Privacy-preserving country detector using HTTPS IP geolocation only.
 * Never requests GPS/location permissions and never overwrites manual selections.
 */
public class RegionDetector {
    private static final String GEO_PRIMARY_BASE = "https://ipwho.is";
    private static final String GEO_PRIMARY_PATH = "/";
    private static final String GEO_FALLBACK_BASE = "https://ipapi.co";
    private static final String GEO_FALLBACK_PATH = "/json/";
    private static final int GEO_TIMEOUT_MS = 8000;

    private static final AtomicBoolean detectionInFlight = new AtomicBoolean(false);
    private static final ExecutorService executor = Executors.newSingleThreadExecutor();

    public interface DetectionCallback {
        void onResult(RegionalPreferences preferences, boolean detectedFromNetwork);
    }

    public static RegionalPreferences getActivePreferences() {
        if (!OrcaDatabaseManager.isInitialized()) {
            return RegionalPreferences.createDefault();
        }
        return OrcaDatabaseManager.getInstance().getRegionalPreferences();
    }

    /**
     * Runs first-launch IP geolocation when auto_detect is enabled and no manual
     * country selection has been saved.
     */
    public static void detectOnStartupIfNeeded(final Context context, final DetectionCallback callback) {
        final OrcaDatabaseManager db = OrcaDatabaseManager.getInstance();
        final RegionalPreferences current = db.getRegionalPreferences();
        final boolean hasRecord = db.hasRegionalPreferencesRecord();

        if (!current.autoDetect || current.isManualOverride()) {
            if (callback != null) callback.onResult(current, false);
            return;
        }
        if (hasRecord && RegionalPreferences.SOURCE_AUTO_IP.equals(current.detectionSource)
                && CountryUtils.isValidIso2(current.userCountry)) {
            if (callback != null) callback.onResult(current, false);
            return;
        }
        if (!detectionInFlight.compareAndSet(false, true)) {
            if (callback != null) callback.onResult(current, false);
            return;
        }

        executor.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    RegionalPreferences updated = performNetworkDetection(context, db, false);
                    if (callback != null) {
                        callback.onResult(updated, RegionalPreferences.SOURCE_AUTO_IP.equals(updated.detectionSource));
                    }
                } finally {
                    detectionInFlight.set(false);
                }
            }
        });
    }

    /**
     * Explicit user-triggered retry from Settings (updates country even if previously
     * defaulted, and clears manual override only when explicitly requested).
     */
    public static void retryDetection(final Context context, final DetectionCallback callback) {
        final OrcaDatabaseManager db = OrcaDatabaseManager.getInstance();
        executor.execute(new Runnable() {
            @Override
            public void run() {
                RegionalPreferences updated = performNetworkDetection(context, db, true);
                if (callback != null) {
                    callback.onResult(updated, RegionalPreferences.SOURCE_AUTO_IP.equals(updated.detectionSource));
                }
            }
        });
    }

    /**
     * Saves a manual country override without letting startup auto-detection replace it later.
     */
    public static RegionalPreferences setManualCountry(String isoCode) {
        String normalized = CountryUtils.normalizeIso2(isoCode, RegionalPreferences.DEFAULT_COUNTRY_CODE);
        String name = CountryUtils.getLocalizedCountryName(normalized);
        OrcaDatabaseManager db = OrcaDatabaseManager.getInstance();
        RegionalPreferences existing = db.getRegionalPreferences();
        RegionalPreferences updated = new RegionalPreferences(
                normalized,
                name,
                RegionalPreferences.SOURCE_MANUAL,
                existing.autoDetect,
                existing.regionalEnabled,
                existing.globalEnabled,
                System.currentTimeMillis()
        );
        db.saveRegionalPreferences(updated);
        return updated;
    }

    public static RegionalPreferences updateToggles(boolean autoDetect, boolean regionalEnabled, boolean globalEnabled) {
        OrcaDatabaseManager db = OrcaDatabaseManager.getInstance();
        RegionalPreferences existing = db.getRegionalPreferences();
        RegionalPreferences updated = new RegionalPreferences(
                existing.userCountry,
                existing.countryName,
                existing.detectionSource,
                autoDetect,
                regionalEnabled,
                globalEnabled,
                System.currentTimeMillis()
        );
        db.saveRegionalPreferences(updated);
        return updated;
    }

    private static RegionalPreferences performNetworkDetection(
            Context context,
            OrcaDatabaseManager db,
            boolean forceOverride) {
        RegionalPreferences current = db.getRegionalPreferences();
        if (!forceOverride && (current.isManualOverride() || !current.autoDetect)) {
            return current;
        }
        if (context != null && !Utils.hasConnection(context)) {
            ensureFallbackSaved(db, current);
            return db.getRegionalPreferences();
        }

        String detectedCode = fetchIsoCodeSafe(GEO_PRIMARY_BASE, GEO_PRIMARY_PATH);
        if (detectedCode == null) {
            detectedCode = fetchIsoCodeSafe(GEO_FALLBACK_BASE, GEO_FALLBACK_PATH);
        }

        if (CountryUtils.isValidIso2(detectedCode)) {
            String normalized = detectedCode.toUpperCase(java.util.Locale.US);
            RegionalPreferences detected = new RegionalPreferences(
                    normalized,
                    CountryUtils.getLocalizedCountryName(normalized),
                    RegionalPreferences.SOURCE_AUTO_IP,
                    forceOverride || current.autoDetect,
                    current.regionalEnabled,
                    current.globalEnabled,
                    System.currentTimeMillis()
            );
            db.saveRegionalPreferences(detected);
            return detected;
        }

        ensureFallbackSaved(db, current);
        return db.getRegionalPreferences();
    }

    private static void ensureFallbackSaved(OrcaDatabaseManager db, RegionalPreferences current) {
        if (!db.hasRegionalPreferencesRecord()) {
            RegionalPreferences fallback = new RegionalPreferences(
                    RegionalPreferences.DEFAULT_COUNTRY_CODE,
                    CountryUtils.getLocalizedCountryName(RegionalPreferences.DEFAULT_COUNTRY_CODE),
                    RegionalPreferences.SOURCE_DEFAULT,
                    current.autoDetect,
                    current.regionalEnabled,
                    current.globalEnabled,
                    System.currentTimeMillis()
            );
            db.saveRegionalPreferences(fallback);
        }
    }

    private static String fetchIsoCodeSafe(String baseUrl, String endpoint) {
        try {
            HttpRequest req = new HttpRequest(baseUrl, endpoint);
            String body = HttpClient.executeToString(req, GEO_TIMEOUT_MS);
            return parseCountryCodeFromGeoJson(body);
        } catch (IOException e) {
            return null;
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * Parses ISO 3166-1 Alpha-2 country code from ipwho.is, ipapi.co, or compatible JSON payloads.
     */
    public static String parseCountryCodeFromGeoJson(String jsonBody) {
        if (jsonBody == null || jsonBody.trim().length() == 0) return null;
        try {
            JSONObject obj = JSON.getObject(jsonBody);
            if (obj.has("success") && !obj.getBoolean("success", true)) {
                return null;
            }
            String code = obj.getString("country_code", "");
            if (!CountryUtils.isValidIso2(code)) {
                code = obj.getString("countryCode", "");
            }
            if (!CountryUtils.isValidIso2(code)) {
                code = obj.getString("country", "");
            }
            return CountryUtils.isValidIso2(code) ? code.trim().toUpperCase(java.util.Locale.US) : null;
        } catch (Exception e) {
            return null;
        }
    }
}
