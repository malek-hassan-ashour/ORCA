/*
 * ORCA — Android Video Client
 * Copyright © 2026 Malek Hassan Ashour. Licensed under GPL-3.0-only.
 * SPDX-License-Identifier: GPL-3.0-only
 */
package io.github.gohoski.orca.ui;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import io.github.gohoski.orca.R;
import io.github.gohoski.orca.util.LocaleHelper;

/**
 * Applies the ORCA Design System typography across Android 7–17.
 * Uses bundled Inter for English/LTR and IBM Plex Sans Arabic for Arabic/RTL.
 */
public final class OrcaTypography {
    private static final int TAG_TYPOGRAPHY_APPLIED = R.id.orca_typography_tag;

    private static Typeface cachedInter;
    private static Typeface cachedArabic;
    private static boolean callbacksRegistered;

    private OrcaTypography() {
    }

    /**
     * Registers lifecycle callbacks so every Activity automatically receives the
     * locale-matched font family on its view hierarchy.
     */
    public static void register(Application app) {
        if (app == null || callbacksRegistered) return;
        callbacksRegistered = true;
        app.registerActivityLifecycleCallbacks(new Application.ActivityLifecycleCallbacks() {
            @Override
            public void onActivityCreated(Activity activity, Bundle savedInstanceState) {
            }

            @Override
            public void onActivityStarted(Activity activity) {
                if (activity != null && activity.getWindow() != null) {
                    apply(activity.getWindow().getDecorView(), activity);
                }
            }

            @Override
            public void onActivityResumed(Activity activity) {
                if (activity != null && activity.getWindow() != null) {
                    apply(activity.getWindow().getDecorView(), activity);
                }
            }

            @Override
            public void onActivityPaused(Activity activity) {
            }

            @Override
            public void onActivityStopped(Activity activity) {
            }

            @Override
            public void onActivitySaveInstanceState(Activity activity, Bundle outState) {
            }

            @Override
            public void onActivityDestroyed(Activity activity) {
            }
        });
    }

    /**
     * Returns the base Typeface for the given locale direction (Inter or IBM Plex Sans Arabic).
     * Falls back cleanly to Typeface.SANS_SERIF on API 24–25 where getFont() is unavailable.
     */
    public static Typeface getBaseTypeface(Context context) {
        if (context == null) return Typeface.SANS_SERIF;
        boolean arabic = LocaleHelper.isRtl(context);
        return getBaseTypeface(context, arabic);
    }

    /**
     * Returns the base Typeface explicitly for Arabic or English.
     */
    public static Typeface getBaseTypeface(Context context, boolean arabic) {
        if (context == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            return Typeface.SANS_SERIF;
        }
        try {
            if (arabic) {
                if (cachedArabic == null) {
                    cachedArabic = context.getResources().getFont(R.font.ibm_plex_sans_arabic);
                }
                return cachedArabic != null ? cachedArabic : Typeface.SANS_SERIF;
            } else {
                if (cachedInter == null) {
                    cachedInter = context.getResources().getFont(R.font.inter);
                }
                return cachedInter != null ? cachedInter : Typeface.SANS_SERIF;
            }
        } catch (Throwable ignored) {
            return Typeface.SANS_SERIF;
        }
    }

    /**
     * Recursively applies the ORCA font family to TextViews inside {@code root},
     * preserving bold/italic styles. Skips already-tagged subtrees for performance.
     */
    public static void apply(View root, Context context) {
        if (root == null || context == null) return;
        boolean arabic = LocaleHelper.isRtl(context);
        Typeface base = getBaseTypeface(context, arabic);
        applyRecursive(root, base, arabic ? "ar" : "en");
    }

    /**
     * Clears cached font references (useful in tests when swapping resources).
     */
    public static void clearCache() {
        cachedInter = null;
        cachedArabic = null;
    }

    private static void applyRecursive(View view, Typeface base, String localeKey) {
        if (view instanceof TextView) {
            Object existing = view.getTag(TAG_TYPOGRAPHY_APPLIED);
            if (!localeKey.equals(existing)) {
                TextView tv = (TextView) view;
                int style = tv.getTypeface() != null ? tv.getTypeface().getStyle() : Typeface.NORMAL;
                tv.setTypeface(base, style);
                tv.setTag(TAG_TYPOGRAPHY_APPLIED, localeKey);
            }
        } else if (view instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) view;
            int count = vg.getChildCount();
            for (int i = 0; i < count; i++) {
                applyRecursive(vg.getChildAt(i), base, localeKey);
            }
        }
    }
}
