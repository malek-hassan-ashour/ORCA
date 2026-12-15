package io.github.gohoski.orca;

import android.app.Application;
import android.content.Context;
import android.os.Build;

import io.github.gohoski.orca.api.Manager;
import io.github.gohoski.orca.auth.AuthManager;
import io.github.gohoski.orca.config.ConfigManager;

/**
 * Application entry point for ORCA.
 * Copyright © 2026 Malek Hassan Ashour. All Rights Reserved.
 * Based on original notPipe architecture.
 */
public class OrcaApp extends Application {
    public static final int SDK = Build.VERSION.SDK_INT;
    private static Context appContext;

    @Override
    public void onCreate() {
        super.onCreate();
        appContext = this;
        ConfigManager.init(this);
        ConfigManager.getInstance().ensureInstancesConfigured();
        AuthManager.init(this);
        Manager.init();
    }

    public static Context getAppContext() {
        return appContext;
    }
}
