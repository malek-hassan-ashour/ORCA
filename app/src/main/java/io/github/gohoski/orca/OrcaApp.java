/*
 * ORCA — Android Video Client (based on notPipe)
 * Copyright © 2026 Malek Hassan Ashour. Licensed under GPL-3.0-only.
 * SPDX-License-Identifier: GPL-3.0-only
 *
 * Adapted from original notPipe application bootstrap (WTFPL v2).
 */
package io.github.gohoski.orca;

import android.app.Application;
import android.content.Context;
import android.content.res.Configuration;
import android.os.Build;

import io.github.gohoski.orca.api.Manager;
import io.github.gohoski.orca.auth.AuthManager;
import io.github.gohoski.orca.config.ConfigManager;
import io.github.gohoski.orca.db.OrcaDatabaseManager;
import io.github.gohoski.orca.intelligence.SubscriptionManager;
import io.github.gohoski.orca.ui.OrcaTypography;
import io.github.gohoski.orca.util.LocaleHelper;

/**
 * Application entry point for ORCA.
 * Copyright © 2026 Malek Hassan Ashour. Licensed under GPL-3.0-only.
 * Based on original notPipe architecture.
 */
public class OrcaApp extends Application {
    public static final int SDK = Build.VERSION.SDK_INT;
    private static Context appContext;

    @Override
    protected void attachBaseContext(Context base) {
        super.attachBaseContext(LocaleHelper.wrapContext(base));
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        LocaleHelper.wrapContext(this);
    }

    @Override
    public void onCreate() {
        super.onCreate();
        appContext = this;
        OrcaTypography.register(this);
        ConfigManager.init(this);
        ConfigManager.getInstance().ensureInstancesConfigured();
        OrcaDatabaseManager.init(this);
        OrcaDatabaseManager.getInstance().reconcileInterruptedDownloadsAsync();
        SubscriptionManager.migrateLegacySubscriptionsAsync(this);
        AuthManager.init(this);
        Manager.init();
    }

    public static Context getAppContext() {
        return appContext;
    }
}
