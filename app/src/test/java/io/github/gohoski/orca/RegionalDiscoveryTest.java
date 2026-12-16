/*
 * ORCA — Independent Android Video Client
 * Copyright © 2026 Malek Hassan Ashour. All Rights Reserved.
 * SPDX-License-Identifier: GPL-3.0-only
 */
package io.github.gohoski.orca;

import org.junit.Test;

import java.util.List;

import io.github.gohoski.orca.region.RegionDetector;
import io.github.gohoski.orca.util.CountryUtils;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * Pure JVM tests for ISO 3166-1 Alpha-2 validation, normalization,
 * and HTTPS IP geolocation JSON payload parsing.
 */
public class RegionalDiscoveryTest {

    @Test
    public void countryUtils_validatesAndNormalizesIso2Codes() {
        assertTrue(CountryUtils.isValidIso2("EG"));
        assertTrue(CountryUtils.isValidIso2("sa"));
        assertTrue(CountryUtils.isValidIso2(" US "));
        assertTrue(CountryUtils.isValidIso2("AE"));

        assertFalse(CountryUtils.isValidIso2(null));
        assertFalse(CountryUtils.isValidIso2(""));
        assertFalse(CountryUtils.isValidIso2("USA"));
        assertFalse(CountryUtils.isValidIso2("12"));
        assertFalse(CountryUtils.isValidIso2("XX"));

        assertEquals("EG", CountryUtils.normalizeIso2("eg", "US"));
        assertEquals("US", CountryUtils.normalizeIso2("INVALID", "US"));

        List<CountryUtils.CountryItem> sorted = CountryUtils.getAllCountriesSorted();
        assertFalse(sorted.isEmpty());
        for (int i = 1; i < sorted.size(); i++) {
            assertTrue(sorted.get(i - 1).localizedName.compareToIgnoreCase(sorted.get(i).localizedName) <= 0);
        }
    }

    @Test
    public void regionDetector_parsesValidAndRejectsInvalidGeoJson() {
        assertEquals("EG", RegionDetector.parseCountryCodeFromGeoJson(
                "{\"ip\":\"1.2.3.4\",\"success\":true,\"country_code\":\"EG\"}"));
        assertEquals("SA", RegionDetector.parseCountryCodeFromGeoJson(
                "{\"country_code\":\"sa\",\"country_name\":\"Saudi Arabia\"}"));
        assertEquals("AE", RegionDetector.parseCountryCodeFromGeoJson(
                "{\"country\":\"ae\"}"));

        // Failed ipwho.is lookup must return null even if country_code exists
        assertNull(RegionDetector.parseCountryCodeFromGeoJson(
                "{\"success\":false,\"country_code\":\"EG\",\"message\":\"rate limit\"}"));
        assertNull(RegionDetector.parseCountryCodeFromGeoJson("{\"country_code\":\"XX\"}"));
        assertNull(RegionDetector.parseCountryCodeFromGeoJson("not-json"));
        assertNull(RegionDetector.parseCountryCodeFromGeoJson(""));
        assertNull(RegionDetector.parseCountryCodeFromGeoJson(null));
    }
}
