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
        assertTrue(loaded.getInvidiousInstances().isEmpty());
        assertTrue(loaded.getPipedInstances().isEmpty());
        assertEquals(1, loaded.getTypeTypeInstances().size());
        assertTrue(loaded.getTypeTypeInstances().contains("https://watch.typetype.video"));
        assertEquals(Config.DEFAULT_INSTANCES_VERSION, loaded.getInstancesVersion());
        assertFalse(loaded.isUpdateInstancesFromUrl());
        assertEquals(Config.DEFAULT_INSTANCES_UPDATE_URL, loaded.getInstancesUpdateUrl());
    }

    @Test
    public void ensureInstancesConfigured_upgradesLegacyV1SingleServerWithoutWipingCustomLegacy() {
        SharedPreferences prefs = context.getSharedPreferences("orca_config", Context.MODE_PRIVATE);
        prefs.edit()
                .putString("ytapilegacy", "http://custom.v1.example")
                .putString("invidious", "")
                .putString("piped", "")
                .putLong("instances_version", 1L)
                .putBoolean("convert_videos", false)
                .commit();

        ConfigManager.init(context);
        ConfigManager.getInstance().ensureInstancesConfigured();

        Config loaded = ConfigManager.getInstance().getConfig();
        assertTrue(loaded.getTypeTypeInstances().contains("https://watch.typetype.video"));
        assertTrue(loaded.getInvidiousInstances().isEmpty());
        assertTrue(loaded.getPipedInstances().isEmpty());
        assertEquals(1, loaded.getYtApiLegacyInstances().size());
        assertEquals("http://custom.v1.example", loaded.getYtApiLegacyInstances().get(0));
        assertTrue(loaded.getInstancesVersion() >= Config.DEFAULT_INSTANCES_VERSION);
    }

    @Test
    public void resetInstancesToDefaults_restoresBundledPoolsAndPreservesUserPrefs() {
        SharedPreferences prefs = context.getSharedPreferences("orca_config", Context.MODE_PRIVATE);
        prefs.edit()
                .putString("app_language", "ar")
                .putString("preferred_quality", "720")
                .putString("invidious", "https://broken.example")
                .putString("piped", "")
                .putString("ytapilegacy", "")
                .putBoolean("convert_videos", false)
                .commit();

        ConfigManager.init(context);
        ConfigManager.getInstance().resetInstancesToDefaults();

        Config loaded = ConfigManager.getInstance().getConfig();
        assertEquals("ar", loaded.getLanguage());
        assertEquals("720", loaded.getPreferredQuality());
        assertFalse(loaded.getInvidiousInstances().contains("https://broken.example"));
        assertTrue(loaded.getInvidiousInstances().isEmpty());
        assertTrue(loaded.getPipedInstances().isEmpty());
        assertTrue(loaded.getTypeTypeInstances().contains("https://watch.typetype.video"));
        assertEquals(Config.DEFAULT_INSTANCES_VERSION, loaded.getInstancesVersion());
    }

    @Test
    public void ensureInstancesConfigured_seedsTypeTypeIntoExistingConfigWithoutWipingUserServers() {
        SharedPreferences prefs = context.getSharedPreferences("orca_config", Context.MODE_PRIVATE);
        prefs.edit()
                .putString("invidious", "https://my.own.invidious.example")
                .putString("piped", "https://my.own.piped.example")
                .putLong("instances_version", 2L)
                .putBoolean("convert_videos", false)
                .commit();

        ConfigManager.init(context);
        ConfigManager.getInstance().ensureInstancesConfigured();

        Config loaded = ConfigManager.getInstance().getConfig();
        assertTrue(loaded.getTypeTypeInstances().contains("https://watch.typetype.video"));
        assertEquals(Config.DEFAULT_INSTANCES_VERSION, loaded.getInstancesVersion());
        assertEquals(1, loaded.getInvidiousInstances().size());
        assertEquals("https://my.own.invidious.example", loaded.getInvidiousInstances().get(0));
        assertEquals(1, loaded.getPipedInstances().size());
        assertEquals("https://my.own.piped.example", loaded.getPipedInstances().get(0));
    }

    @Test
    public void ensureInstancesConfigured_stripsDeadLegacyHostsFromExistingConfig() {
        SharedPreferences prefs = context.getSharedPreferences("orca_config", Context.MODE_PRIVATE);
        prefs.edit()
                .putString("invidious", "https://inv.nadeko.net;https://my.own.invidious.example")
                .putString("piped", "https://pipedapi.kavin.rocks;https://api.piped.private.coffee")
                .putString("typetype", "https://watch.typetype.video")
                .putLong("instances_version", 3L)
                .putBoolean("convert_videos", false)
                .commit();

        ConfigManager.init(context);
        ConfigManager.getInstance().ensureInstancesConfigured();

        Config loaded = ConfigManager.getInstance().getConfig();
        assertEquals(1, loaded.getInvidiousInstances().size());
        assertEquals("https://my.own.invidious.example", loaded.getInvidiousInstances().get(0));
        assertTrue(loaded.getPipedInstances().isEmpty());
        assertEquals(1, loaded.getTypeTypeInstances().size());
        assertEquals("https://watch.typetype.video", loaded.getTypeTypeInstances().get(0));
        assertEquals(Config.DEFAULT_INSTANCES_VERSION, loaded.getInstancesVersion());
    }
}
