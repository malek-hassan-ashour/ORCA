/*
 * ORCA — Android Video Client (based on notPipe)
 * Copyright © 2026 Malek Hassan Ashour. Licensed under GPL-3.0-only.
 * SPDX-License-Identifier: GPL-3.0-only
 */
package io.github.gohoski.orca.util;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * ISO 3166-1 Alpha-2 country validation and localized display name utilities.
 */
public final class CountryUtils {
    private static volatile Set<String> isoCountriesCache;

    public static class CountryItem {
        public final String code;
        public final String localizedName;
        public final String englishName;

        public CountryItem(String code, String localizedName, String englishName) {
            this.code = code;
            this.localizedName = localizedName;
            this.englishName = englishName;
        }

        @Override
        public String toString() {
            return localizedName + " (" + code + ")";
        }
    }

    private CountryUtils() {}

    private static Set<String> getIsoSet() {
        if (isoCountriesCache == null) {
            Set<String> set = new HashSet<String>();
            String[] codes = Locale.getISOCountries();
            if (codes != null) {
                for (int i = 0; i < codes.length; i++) {
                    if (codes[i] != null && codes[i].length() == 2) {
                        set.add(codes[i].toUpperCase(Locale.US));
                    }
                }
            }
            isoCountriesCache = set;
        }
        return isoCountriesCache;
    }

    public static boolean isValidIso2(String code) {
        if (code == null) return false;
        String trimmed = code.trim().toUpperCase(Locale.US);
        if (trimmed.length() != 2) return false;
        char c0 = trimmed.charAt(0);
        char c1 = trimmed.charAt(1);
        if (c0 < 'A' || c0 > 'Z' || c1 < 'A' || c1 > 'Z') return false;
        return getIsoSet().contains(trimmed);
    }

    public static String normalizeIso2(String code, String fallback) {
        if (isValidIso2(code)) {
            return code.trim().toUpperCase(Locale.US);
        }
        return fallback;
    }

    public static String getLocalizedCountryName(String code) {
        if (!isValidIso2(code)) {
            return new Locale("", "US").getDisplayCountry(Locale.getDefault());
        }
        String normalized = code.trim().toUpperCase(Locale.US);
        String display = new Locale("", normalized).getDisplayCountry(Locale.getDefault());
        return (display != null && display.trim().length() > 0) ? display : normalized;
    }

    public static List<CountryItem> getAllCountriesSorted() {
        String[] codes = Locale.getISOCountries();
        List<CountryItem> list = new ArrayList<CountryItem>();
        Locale currentLocale = Locale.getDefault();
        if (codes != null) {
            for (int i = 0; i < codes.length; i++) {
                String code = codes[i];
                if (code == null || code.length() != 2) continue;
                String upper = code.toUpperCase(Locale.US);
                Locale l = new Locale("", upper);
                String localized = l.getDisplayCountry(currentLocale);
                String english = l.getDisplayCountry(Locale.US);
                if (localized == null || localized.trim().length() == 0) localized = upper;
                if (english == null || english.trim().length() == 0) english = upper;
                list.add(new CountryItem(upper, localized, english));
            }
        }
        Collections.sort(list, new Comparator<CountryItem>() {
            @Override
            public int compare(CountryItem a, CountryItem b) {
                return a.localizedName.compareToIgnoreCase(b.localizedName);
            }
        });
        return list;
    }
}
