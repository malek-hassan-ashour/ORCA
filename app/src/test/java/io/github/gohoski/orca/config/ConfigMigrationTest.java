/*
 * ORCA — Android Video Client
 * Copyright © 2026 Malek Hassan Ashour. Licensed under GPL-3.0-only.
 */
package io.github.gohoski.orca.config;

import android.content.Context;
import android.content.SharedPreferences;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Robolectric tests verifying ConfigManager preference migration, key preservation,
 * and bundled fallback snapshot loading from res/raw/default_instances.json.
 */
@RunWith(RobolectricTestRunner.class)
@org.robolectric.annotation.Config(sdk = {36})
public class ConfigMigrationTest {

    private Context context;

    @Before
    public void setUp() {
        context = RuntimeEnvironment.getApplication();
        ConfigManager.resetForTest();
        context.getSharedPreferences("orca_config", Context.MODE_PRIVATE).edit().clear().commit();
    }

    @After
    public void tearDown() {
        ConfigManager.resetForTest();
    }

    @Test
    public void loadConfig_migratesLegacyHttpUpdaterUrlAndPreservesExistingPrefs() {
        SharedPreferences prefs = context.getSharedPreferences("orca_config", Context.MODE_PRIVATE);
        prefs.edit()
                .putString("instances_update_url", Config.LEGACY_INSTANCES_UPDATE_URL)
                .putString("preferred_quality", "720")
                .putString("app_language", "ar")
                .putBoolean("convert_videos", false)
                .putString("ytapilegacy", "http://custom.legacy.example")
                .putLong("instances_version", 3L)
                .commit();

        ConfigManager.init(context);
        Config loaded = ConfigManager.getInstance().getConfig();

        assertEquals(Config.DEFAULT_INSTANCES_UPDATE_URL, loaded.getInstancesUpdateUrl());
        assertEquals("720", loaded.getPreferredQuality());
        assertEquals("ar", loaded.getLanguage());
        assertFalse(loaded.isConvertVideos());
        assertEquals(3L, loaded.getInstancesVersion());
        assertEquals(1, loaded.getYtApiLegacyInstances().size());
        assertEquals("http://custom.legacy.example", loaded.getYtApiLegacyInstances().get(0));
    }

    @Test
    public void loadConfig_preservesCustomHttpsUpdaterUrl() {
        SharedPreferences prefs = context.getSharedPreferences("orca_config", Context.MODE_PRIVATE);
        prefs.edit()
                .putString("instances_update_url", "https://mirror.example.org/orca-instances.json")
                .putBoolean("convert_videos", false)
                .commit();

        ConfigManager.init(context);
        Config loaded = ConfigManager.getInstance().getConfig();

        assertEquals("https://mirror.example.org/orca-instances.json", loaded.getInstancesUpdateUrl());
    }

    @Test
    public void ensureInstancesConfigured_loadsBundledDefaultInstancesSnapshot() {
        ConfigManager.init(context);
        ConfigManager.getInstance().ensureInstancesConfigured();

        Config loaded = ConfigManager.getInstance().getConfig();
        assertFalse(loaded.getInvidiousInstances().isEmpty());
        assertFalse(loaded.getInvidiousInstances().contains(Config.PLACEHOLDER_LEGACY_INSTANCE));
        assertTrue(loaded.getInstancesVersion() >= 2L);
        assertEquals(Config.DEFAULT_INSTANCES_UPDATE_URL, loaded.getInstancesUpdateUrl());
    }

    @Test
    public void ensureInstancesConfigured_reseedsInstallThatOnlyHasTheOldPlaceholder() {
        SharedPreferences prefs = context.getSharedPreferences("orca_config", Context.MODE_PRIVATE);
        prefs.edit()
                .putString("ytapilegacy", Config.PLACEHOLDER_LEGACY_INSTANCE)
                .putBoolean("convert_videos", false)
                .putLong("instances_version", 1L)
                .commit();

        ConfigManager.init(context);
        ConfigManager.getInstance().ensureInstancesConfigured();

        Config loaded = ConfigManager.getInstance().getConfig();
        assertFalse(loaded.getInvidiousInstances().isEmpty());
        assertFalse(loaded.getYtApiLegacyInstances().contains(Config.PLACEHOLDER_LEGACY_INSTANCE));
    }

    @Test
    public void ensureInstancesConfigured_leavesUserEditedInstancesAlone() {
        SharedPreferences prefs = context.getSharedPreferences("orca_config", Context.MODE_PRIVATE);
        prefs.edit()
                .putString("invidious", "https://my.own.invidious.example")
                .putBoolean("convert_videos", false)
                .commit();

        ConfigManager.init(context);
        ConfigManager.getInstance().ensureInstancesConfigured();

        Config loaded = ConfigManager.getInstance().getConfig();
        assertEquals(1, loaded.getInvidiousInstances().size());
        assertEquals("https://my.own.invidious.example", loaded.getInvidiousInstances().get(0));
    }
}
