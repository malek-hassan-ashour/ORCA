/*
 * ORCA — Android Video Client (based on notPipe)
 * Copyright © 2026 Malek Hassan Ashour. Licensed under GPL-3.0-only.
 * SPDX-License-Identifier: GPL-3.0-only
 */
package io.github.gohoski.orca.util;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.os.Build;
import android.view.View;

import java.util.Locale;

import io.github.gohoski.orca.config.Config;

/**
 * Manages per-app locale selection and RTL layout direction for ORCA across Android 7-17.
 * Supports System Default, English, and full Arabic (RTL).
 */
public final class LocaleHelper {
    private static final String PREFS_NAME = "orca_config";
    private static final String KEY_LANGUAGE = "app_language";

    private LocaleHelper() {
    }

    /**
     * Returns the persisted language code ("system", "en", or "ar").
     */
    public static String getSelectedLanguage(Context context) {
        if (context == null) return Config.LANG_SYSTEM;
        SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        String lang = prefs.getString(KEY_LANGUAGE, Config.LANG_SYSTEM);
        return normalizeLanguage(lang);
    }

    /**
     * Normalizes supported language codes.
     */
    public static String normalizeLanguage(String lang) {
        if (Config.LANG_ARABIC.equalsIgnoreCase(lang)) {
            return Config.LANG_ARABIC;
        }
        if (Config.LANG_ENGLISH.equalsIgnoreCase(lang)) {
            return Config.LANG_ENGLISH;
        }
        return Config.LANG_SYSTEM;
    }

    /**
     * Resolves the effective Locale for the given context.
     */
    public static Locale resolveLocale(Context context) {
        String lang = getSelectedLanguage(context);
        if (Config.LANG_ARABIC.equals(lang)) {
            return new Locale("ar");
        }
        if (Config.LANG_ENGLISH.equals(lang)) {
            return new Locale("en");
        }
        Configuration sysConfig = Resources.getSystem().getConfiguration();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            if (!sysConfig.getLocales().isEmpty()) {
                return sysConfig.getLocales().get(0);
            }
        }
        return sysConfig.locale != null ? sysConfig.locale : Locale.getDefault();
    }

    /**
     * Returns true when the effective locale uses a right-to-left script (such as Arabic).
     */
    public static boolean isRtl(Context context) {
        Locale locale = resolveLocale(context);
        if (locale == null) return false;
        return "ar".equalsIgnoreCase(locale.getLanguage());
    }

    /**
     * Wraps a Context with the configured app Locale and layout direction.
     * Intended to be called from attachBaseContext() in Application and Activities.
     */
    public static Context wrapContext(Context base) {
        if (base == null) return null;
        String lang = getSelectedLanguage(base);
        if (Config.LANG_SYSTEM.equals(lang)) {
            return base;
        }

        Locale locale = new Locale(lang);
        Locale.setDefault(locale);

        Resources res = base.getResources();
        Configuration config = new Configuration(res.getConfiguration());
        config.setLocale(locale);
        config.setLayoutDirection(locale);
        return base.createConfigurationContext(config);
    }

    /**
     * Applies explicit RTL/LTR layout direction on the Activity's decor view when a
     * specific language override is active, ensuring immediate RTL mirroring for Arabic.
     */
    public static void applyWindowLayoutDirection(Activity activity) {
        if (activity == null || activity.getWindow() == null) return;
        View decor = activity.getWindow().getDecorView();
        if (decor == null) return;

        String lang = getSelectedLanguage(activity);
        if (Config.LANG_ARABIC.equals(lang)) {
            decor.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        } else if (Config.LANG_ENGLISH.equals(lang)) {
            decor.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        } else {
            decor.setLayoutDirection(View.LAYOUT_DIRECTION_LOCALE);
        }
    }
}
