/*
 * ORCA — Android Video Client
 * Copyright © 2026 Malek Hassan Ashour. Licensed under GPL-3.0-only.
 */
package io.github.gohoski.orca;

import org.junit.Test;

import java.util.Date;

import io.github.gohoski.orca.auth.AuthManager;
import io.github.gohoski.orca.config.Config;
import io.github.gohoski.orca.util.LocaleHelper;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * Local JVM unit tests verifying core ORCA engine utilities, configuration defaults,
 * URL parsing, HTML decoding, and storage filename sanitization.
 * Copyright © 2026 Malek Hassan Ashour. Licensed under GPL-3.0-only.
 */
public class ExampleUnitTest {

    @Test
    public void formatDuration_handlesMinutesAndHours() {
        assertEquals("", Utils.formatDuration(0));
        assertEquals("0:45", Utils.formatDuration(45));
        assertEquals("1:30", Utils.formatDuration(90));
        assertEquals("1:01:03", Utils.formatDuration(3663));
    }

    @Test
    public void parseUrl_combinesRelativeAndAbsolutePaths() {
        assertEquals("http://example.com/videoplayback?id=abc",
                Utils.parseUrl("http://example.com", "/videoplayback?id=abc"));
        assertEquals("http://example.com/abc",
                Utils.parseUrl("http://example.com", "//yt3.ggpht.com/abc"));
        assertEquals("http://example.com/abc",
                Utils.parseUrl("http://example.com", "https://other.host/abc"));
        assertEquals("", Utils.parseUrl("http://example.com", null));
    }

    @Test
    public void parseTextCount_parsesSuffixesAccurately() {
        assertEquals(0L, Utils.parseTextCount(null));
        assertEquals(500L, Utils.parseTextCount("500"));
        assertEquals(1290L, Utils.parseTextCount("1.29K"));
        assertEquals(2440000L, Utils.parseTextCount("2.44M"));
        assertEquals(1000000000L, Utils.parseTextCount("1B"));
    }

    @Test
    public void cleanHtml_stripsTagsAndDecodesEntities() {
        assertEquals("Hello\nWorld & Friends", Utils.cleanHtml("Hello<br>World &amp; Friends"));
        assertEquals("Line 1 <tag>", Utils.decodeHtmlEntities("Line 1 &lt;tag&gt;"));
        assertEquals("It's \"ORCA\"", Utils.decodeHtmlEntities("It&#39;s &quot;ORCA&quot;"));
    }

    @Test
    public void parseRelativeDate_parsesValidRelativeStrings() {
        Date d = Utils.parseRelativeDate("3 days ago");
        assertNotNull(d);
        assertNull(Utils.parseRelativeDate("invalid date"));
    }

    @Test
    public void authManager_normalizesAndValidatesUrls() {
        assertEquals("https://instance.example", AuthManager.normalizeUrl("  https://instance.example/// "));
        assertEquals("http://localhost:3000", AuthManager.normalizeUrl("http://localhost:3000/"));
        assertNull(AuthManager.normalizeUrl(null));

        assertTrue(AuthManager.isValidInstanceUrl("https://instance.example"));
        assertTrue(AuthManager.isValidInstanceUrl("HTTPS://INSTANCE.EXAMPLE/path"));
        assertTrue(AuthManager.isValidInstanceUrl("http://127.0.0.1:3000"));
        assertFalse(AuthManager.isValidInstanceUrl("http://"));
        assertFalse(AuthManager.isValidInstanceUrl("https://"));
        assertFalse(AuthManager.isValidInstanceUrl("https://bad host.example"));
        assertFalse(AuthManager.isValidInstanceUrl("https://bad\nhost.example"));
        assertFalse(AuthManager.isValidInstanceUrl("javascript:alert(1)"));
        assertFalse(AuthManager.isValidInstanceUrl("ftp://invalid"));
        assertFalse(AuthManager.isValidInstanceUrl(""));
        assertFalse(AuthManager.isValidInstanceUrl(null));
    }

    @Test
    public void videoStorage_sanitizesFileNamesAndDetectsLocalUris() {
        assertEquals("abc_123-X.mp4", VideoStorage.getFileName("abc/123-X"));
        assertEquals("video.mp4", VideoStorage.getFileName(""));
        assertTrue(VideoStorage.isLocal("content://com.malekhassan.orca.videos/test"));
        assertTrue(VideoStorage.isLocal("file:///tmp/test.mp4"));
        assertFalse(VideoStorage.isLocal("https://example.com/v.mp4"));
    }

    @Test
    public void videoContentProvider_authorityUsesOrcaPackage() {
        assertEquals("com.malekhassan.orca.videos", VideoContentProvider.AUTHORITY);
    }

    @Test
    public void configDefaults_preserveRemoteInstancesFeed() {
        Config config = new Config(new Config() {{ applyDefaults(); }});
        assertFalse(config.isUpdateInstancesFromUrl());
        assertEquals(Config.DEFAULT_INSTANCES_UPDATE_URL, config.getInstancesUpdateUrl());
        assertEquals(Config.DEFAULT_INSTANCES_VERSION, config.getInstancesVersion());
        assertTrue(config.isStreamPlayback());
        assertFalse(config.getInvidiousInstances().isEmpty());
        assertFalse(config.getPipedInstances().isEmpty());
        assertFalse(config.getYtApiLegacyInstances().isEmpty());
        assertEquals(Config.LANG_SYSTEM, config.getLanguage());
        assertTrue(config.isShortsEnabled());
        assertTrue(config.isShortsAutoplay());
        assertTrue(config.isShortsPreloadNext());
        assertFalse(config.isShortsDataSaver());
    }

    @Test
    public void localeHelper_normalizesSupportedLanguages() {
        assertEquals(Config.LANG_ARABIC, LocaleHelper.normalizeLanguage("ar"));
        assertEquals(Config.LANG_ARABIC, LocaleHelper.normalizeLanguage("AR"));
        assertEquals(Config.LANG_ENGLISH, LocaleHelper.normalizeLanguage("en"));
        assertEquals(Config.LANG_SYSTEM, LocaleHelper.normalizeLanguage("system"));
        assertEquals(Config.LANG_SYSTEM, LocaleHelper.normalizeLanguage(null));
        assertEquals(Config.LANG_SYSTEM, LocaleHelper.normalizeLanguage("unknown"));
    }
}