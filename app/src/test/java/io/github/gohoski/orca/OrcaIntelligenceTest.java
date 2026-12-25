/*
 * ORCA — Android Video Client
 * Copyright © 2026 Malek Hassan Ashour. Licensed under GPL-3.0-only.
 * SPDX-License-Identifier: GPL-3.0-only
 */
package io.github.gohoski.orca;

import android.content.Context;
import android.content.SharedPreferences;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

import io.github.gohoski.orca.data.VideoInfo;
import io.github.gohoski.orca.db.OrcaDatabaseManager;
import io.github.gohoski.orca.intelligence.BehaviorAnalyzer;
import io.github.gohoski.orca.intelligence.ContentSyncManager;
import io.github.gohoski.orca.intelligence.FeedComposer;
import io.github.gohoski.orca.intelligence.IntelligenceEngine;
import io.github.gohoski.orca.intelligence.InterestProfiler;
import io.github.gohoski.orca.intelligence.SubscriptionManager;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Comprehensive unit & Robolectric tests for ORCA v1.3.0 Intelligence Update.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {36})
public class OrcaIntelligenceTest {
    private Context context;
    private OrcaDatabaseManager dbManager;
    private String testDbName;

    @Before
    public void setUp() {
        context = RuntimeEnvironment.getApplication();
        testDbName = "test_orca_intel_" + System.nanoTime() + ".db";
        dbManager = new OrcaDatabaseManager(context, testDbName);
    }

    @After
    public void tearDown() {
        if (dbManager != null) {
            dbManager.getHelper().close();
        }
        if (context != null && testDbName != null) {
            context.deleteDatabase(testDbName);
        }
    }

    @Test
    public void legacyMigration_isOneTimeIdempotentAndDoesNotDeleteOrcaSubs() {
        SharedPreferences legacy = context.getSharedPreferences(
                SubscriptionManager.LEGACY_SUBS_PREFS, Context.MODE_PRIVATE);
        legacy.edit()
                .putString("subs_account", "user@example")
                .putString(SubscriptionManager.LEGACY_SUBS_IDS_KEY, "UC_A;UC_B;UC_A;;bad id")
                .commit();

        SubscriptionManager mgr = new SubscriptionManager(dbManager);
        int first = mgr.migrateLegacySubscriptions(context);
        assertEquals(2, first);
        assertTrue(mgr.isSubscribed("UC_A"));
        assertTrue(mgr.isSubscribed("UC_B"));

        // Running again is a no-op
        int second = mgr.migrateLegacySubscriptions(context);
        assertEquals(0, second);

        // Legacy prefs remain untouched
        assertEquals("user@example", legacy.getString("subs_account", null));
        assertEquals("UC_A;UC_B;UC_A;;bad id",
                legacy.getString(SubscriptionManager.LEGACY_SUBS_IDS_KEY, null));
    }

    @Test
    public void softUnsubscribe_keepsWatchHistoryAndExclusionFlag() {
        SubscriptionManager mgr = new SubscriptionManager(dbManager);
        mgr.subscribe("UC_TECH", "Tech Daily", "https://img/t.png", 50000);
        mgr.setExcludedFromRecommendations("UC_TECH", "Tech Daily", true);
        dbManager.savePlaybackPosition("vid_tech_1", "Review", "Tech Daily", "tech", 60000L, 120000L);

        mgr.unsubscribe("UC_TECH");
        assertFalse(mgr.isSubscribed("UC_TECH"));
        assertEquals(60000L, dbManager.getSavedPlaybackPositionMs("vid_tech_1"));
        assertTrue(dbManager.getExcludedChannelIds().contains("UC_TECH"));
    }

    @Test
    public void behaviorAnalyzer_throttlesDedupesAndRespectsToggle() {
        AtomicBoolean enabled = new AtomicBoolean(true);
        InterestProfiler profiler = new InterestProfiler(dbManager);
        BehaviorAnalyzer analyzer = new BehaviorAnalyzer(dbManager, profiler, enabled::get);

        // Below 30% ignored
        assertFalse(analyzer.recordWatchMilestone("v1", "UC1", "Science Lab",
                "Quantum Physics Basics", "science", 10L, 12f, "player", "s1"));
        // 30% recorded once, duplicate ignored
        assertTrue(analyzer.recordWatchMilestone("v1", "UC1", "Science Lab",
                "Quantum Physics Basics", "science", 60L, 35f, "player", "s1"));
        assertFalse(analyzer.recordWatchMilestone("v1", "UC1", "Science Lab",
                "Quantum Physics Basics", "science", 70L, 42f, "player", "s1"));
        // 80% recorded once
        assertTrue(analyzer.recordWatchMilestone("v1", "UC1", "Science Lab",
                "Quantum Physics Basics", "science", 160L, 84f, "player", "s1"));
        // Completed recorded once per session
        assertTrue(analyzer.recordWatchMilestone("v1", "UC1", "Science Lab",
                "Quantum Physics Basics", "science", 200L, 98f, "player", "s1"));
        assertFalse(analyzer.recordWatchMilestone("v1", "UC1", "Science Lab",
                "Quantum Physics Basics", "science", 200L, 100f, "player", "s1"));

        // Disabled privacy toggle blocks further tracking
        enabled.set(false);
        assertFalse(analyzer.recordVideoInteraction(BehaviorAnalyzer.EVENT_VIDEO_LIKED,
                "v2", "UC2", "Art Studio", "Drawing", "art", "player"));
        assertEquals(3, dbManager.countBehaviorEvents());
        assertTrue(dbManager.countInterestEntries() > 0);
    }

    @Test
    public void interestProfiler_extractsArabicAndEnglishDecaysAndResets() {
        Map<String, String> arTopics = InterestProfiler.extractTopics("تعلم البرمجة بلغة جافا للمبتدئين في مصر", null);
        assertFalse(arTopics.isEmpty());
        assertTrue(arTopics.containsKey("تعلم"));

        InterestProfiler profiler = new InterestProfiler(dbManager);
        long t0 = 1_700_000_000_000L;
        profiler.applySignal("UC_COOK", "Kitchen", "Best Pasta Recipe", "cooking", 5.0, t0);

        double fresh = profiler.computeVideoInfoAffinityScore(
                video("v1", "Italian Pasta Recipe", "Other", "UC_OTHER", 1000L, t0),
                profiler.getDecayedAffinityMap(t0));
        double decayed = profiler.computeVideoInfoAffinityScore(
                video("v1", "Italian Pasta Recipe", "Other", "UC_OTHER", 1000L, t0),
                profiler.getDecayedAffinityMap(t0 + 42L * 24L * 60L * 60L * 1000L)); // 2 half-lives
        assertTrue(fresh > decayed);

        profiler.reset();
        assertEquals(0, dbManager.countInterestEntries());
    }

    @Test
    public void intelligenceEngine_ranksFiltersExcludedDemotesAndEnforcesDiversity() {
        long now = 1_700_000_000_000L;
        Set<String> subs = new HashSet<String>(Collections.singletonList("UC_SUB"));
        Set<String> excluded = new HashSet<String>(Collections.singletonList("UC_EXCL"));
        Set<String> watched = new HashSet<String>(Collections.singletonList("v_watched"));
        Set<String> disliked = new HashSet<String>(Collections.singletonList("v_disliked"));
        Map<String, Double> affinities = new HashMap<String, Double>();
        affinities.put(InterestProfiler.PREFIX_TOPIC + "astronomy", 10.0);

        IntelligenceEngine.RankingContext ctx = new IntelligenceEngine.RankingContext(
                subs, excluded, watched, disliked, affinities, now);

        List<VideoInfo> candidates = Arrays.asList(
                video("v_excl", "Astronomy Secret", "Blocked", "UC_EXCL", 1_000_000L, now),
                video("v_sub_1", "Astronomy Live 1", "SubCh", "UC_SUB", 50_000L, now - 1000L),
                video("v_sub_2", "Astronomy Live 2", "SubCh", "UC_SUB", 49_000L, now - 2000L),
                video("v_sub_3", "Astronomy Live 3", "SubCh", "UC_SUB", 48_000L, now - 3000L),
                video("v_other", "Astronomy Deep Dive", "OtherCh", "UC_OTHER", 100_000L, now - 4000L),
                video("v_watched", "Astronomy Recap", "OtherCh", "UC_OTHER2", 100_000L, now - 5000L),
                video("v_disliked", "Astronomy Myth", "OtherCh", "UC_OTHER3", 100_000L, now - 6000L)
        );

        List<VideoInfo> ranked = new IntelligenceEngine(dbManager).rank(candidates, ctx);
        // Excluded removed
        for (VideoInfo v : ranked) {
            assertFalse("v_excl".equals(v.id));
        }
        // No more than 2 consecutive from UC_SUB
        int streak = 0;
        String prevCh = "";
        for (VideoInfo v : ranked) {
            if (v.channelId.equals(prevCh)) streak++;
            else { prevCh = v.channelId; streak = 1; }
            assertTrue("Consecutive channel streak exceeded: " + streak, streak <= IntelligenceEngine.MAX_CONSECUTIVE_PER_CHANNEL);
        }
        // Disliked video sits at the very bottom
        assertEquals("v_disliked", ranked.get(ranked.size() - 1).id);
    }

    @Test
    public void intelligenceEngine_coldStartReturnsDiverseFreshResults() {
        long now = 1_700_000_000_000L;
        IntelligenceEngine.RankingContext cold = new IntelligenceEngine.RankingContext(
                Collections.<String>emptySet(),
                Collections.<String>emptySet(),
                Collections.<String>emptySet(),
                Collections.<String>emptySet(),
                Collections.<String, Double>emptyMap(),
                now);
        assertTrue(cold.isColdStart());
        List<VideoInfo> ranked = new IntelligenceEngine(dbManager).rank(Arrays.asList(
                video("old", "Old Video", "Ch1", "UC1", 500L, now - 60L * 24 * 3600 * 1000L),
                video("new", "New Video", "Ch2", "UC2", 50000L, now - 3600 * 1000L)
        ), cold);
        assertEquals(2, ranked.size());
        assertEquals("new", ranked.get(0).id);
    }

    @Test
    public void feedComposer_omitsEmptySectionsAndAvoidsDuplicates() {
        long now = 1_700_000_000_000L;
        List<VideoInfo> discovery = new ArrayList<VideoInfo>();
        for (int i = 0; i < 25; i++) {
            discovery.add(video("d_" + i, "Space Mission " + i, "Ch" + (i % 5), "UC" + (i % 5), 10000L, now - i * 10000L));
        }
        List<VideoInfo> subs = Arrays.asList(
                video("s_1", "Sub Update 1", "Fav", "UC_FAV", 20000L, now),
                video("s_2", "Sub Update 2", "Fav", "UC_FAV", 18000L, now - 5000L)
        );

        IntelligenceEngine.RankingContext ctx = new IntelligenceEngine.RankingContext(
                new HashSet<String>(Collections.singletonList("UC_FAV")),
                null, null, null, Collections.<String, Double>emptyMap(), now);
        List<OrcaDatabaseManager.InterestProfileEntry> topTopics = Collections.singletonList(
                new OrcaDatabaseManager.InterestProfileEntry("topic:space", "Space", 8.0, 0.8, 3, now));

        List<FeedComposer.FeedSection> sections = new FeedComposer(dbManager)
                .compose(discovery, subs, ctx, topTopics, Collections.<OrcaDatabaseManager.WatchHistoryEntry>emptyList());

        assertFalse(sections.isEmpty());
        Set<String> seen = new HashSet<String>();
        for (FeedComposer.FeedSection s : sections) {
            assertFalse(s.videos.isEmpty());
            assertTrue(s.type != FeedComposer.SectionType.RECENT_ACTIVITY); // omitted when empty
            for (VideoInfo v : s.videos) {
                assertTrue("Duplicate videoId across sections: " + v.id, seen.add(v.id));
            }
        }
    }

    @Test
    public void contentSyncManager_handlesPartialFailureCooldownAndKeepsCache() {
        long now = System.currentTimeMillis();
        SubscriptionManager subMgr = new SubscriptionManager(dbManager);
        subMgr.subscribe("UC_OK", "OK Channel", "", 1000);
        subMgr.subscribe("UC_FAIL", "Fail Channel", "", 1000);

        ContentSyncManager.ChannelFetcher partialFetcher = new ContentSyncManager.ChannelFetcher() {
            @Override
            public List<VideoInfo> fetchLatestVideos(String channelId) throws IOException {
                if ("UC_FAIL".equals(channelId)) {
                    throw new IOException("timeout");
                }
                return Arrays.asList(
                        video("ok_1", "Latest 1", "OK Channel", "UC_OK", 100L, now),
                        video("ok_1", "Latest 1 Dup", "OK Channel", "UC_OK", 100L, now),
                        video("ok_2", "Latest 2", "OK Channel", "UC_OK", 200L, now - 5000L)
                );
            }
        };

        ContentSyncManager sync = new ContentSyncManager(dbManager, partialFetcher, 60_000L);
        ContentSyncManager.SyncResult first = sync.syncActiveSubscriptions(false, null);
        assertEquals(ContentSyncManager.SyncStatus.PARTIAL, first.status);
        assertEquals(1, first.channelsSucceeded);
        assertEquals(1, first.channelsFailed);
        assertEquals(2, first.videos.size()); // deduped

        // Cooldown prevents re-fetching when force = false
        ContentSyncManager.SyncResult cooled = sync.syncActiveSubscriptions(false, null);
        assertEquals(0, cooled.channelsAttempted);
        assertEquals(2, cooled.videos.size());

        // Offline force sync preserves previously cached videos
        ContentSyncManager offlineSync = new ContentSyncManager(dbManager,
                id -> { throw new IOException("offline"); }, 0L);
        ContentSyncManager.SyncResult offline = offlineSync.syncActiveSubscriptions(true, null);
        assertEquals(ContentSyncManager.SyncStatus.PARTIAL, offline.status);
        assertEquals(2, offline.videos.size());
    }

    private static VideoInfo video(String id, String title, String channel, String channelId, long views, long publishedMs) {
        return new VideoInfo(id, title, "", channel, "", channelId, "5:00", views, new Date(publishedMs));
    }
}
