/*
 * ORCA — Independent Android Video Client
 * Copyright © 2026 Malek Hassan Ashour. All Rights Reserved.
 * SPDX-License-Identifier: GPL-3.0-only
 */
package io.github.gohoski.orca;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import io.github.gohoski.orca.data.ShortVideoItem;
import io.github.gohoski.orca.data.VideoInfo;
import io.github.gohoski.orca.db.OrcaDatabaseManager;
import io.github.gohoski.orca.discovery.RecommendationRanker;
import io.github.gohoski.orca.discovery.ShortsDetector;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * Pure JVM tests for strict ORCA Shorts classification and deterministic local behavioral ranking.
 */
public class ShortsAndRankingTest {

    private VideoInfo makeVideo(String id, String title, String channel, String channelId, String duration) {
        return new VideoInfo(id, title, "https://img/" + id, channel, "", channelId, duration, 1000L, new Date(1000L));
    }

    @Test
    public void shortsDetector_requiresStrictEvidenceAndRejectsOver180Seconds() {
        VideoInfo shortClip = makeVideo("s1", "Quick Clip", "Creator", "ch1", "0:45");

        // 1. Explicit flag accepted
        ShortVideoItem flagged = ShortsDetector.verifyCandidate(
                shortClip, true, "https://youtube.com/watch?v=s1", false, "EG", "Invidious");
        assertNotNull(flagged);
        assertEquals(ShortVideoItem.REASON_EXPLICIT_FLAG, flagged.detectionReason);
        assertEquals(45, flagged.durationSeconds);

        // 2. Explicit /shorts/ URL accepted
        ShortVideoItem byUrl = ShortsDetector.verifyCandidate(
                shortClip, false, "https://www.youtube.com/shorts/s1", false, "EG", "Invidious");
        assertNotNull(byUrl);
        assertEquals(ShortVideoItem.REASON_SHORTS_URL, byUrl.detectionReason);

        // 3. Targeted Shorts query with 1..180s accepted
        ShortVideoItem byQuery = ShortsDetector.verifyCandidate(
                shortClip, false, "/watch?v=s1", true, "EG", "Piped");
        assertNotNull(byQuery);
        assertEquals(ShortVideoItem.REASON_VERIFIED_QUERY, byQuery.detectionReason);

        // 4. Arbitrary trending short video (<60s) WITHOUT flag, /shorts/ URL, or targeted query MUST BE REJECTED
        assertNull(ShortsDetector.verifyCandidate(
                shortClip, false, "https://youtube.com/watch?v=s1", false, "EG", "Invidious"));

        // 5. Duration > 180s MUST BE REJECTED even with /shorts/ URL or targeted query
        VideoInfo tooLong = makeVideo("s2", "Long Clip", "Creator", "ch1", "3:01");
        assertNull(ShortsDetector.verifyCandidate(
                tooLong, true, "https://www.youtube.com/shorts/s2", true, "EG", "Invidious"));
    }

    @Test
    public void shortsDetector_deduplicatePreservesFirstOrder() {
        ShortVideoItem a1 = new ShortVideoItem(makeVideo("idA", "A1", "C", "c1", "0:20"), 20, true,
                ShortVideoItem.REASON_EXPLICIT_FLAG, "EG", "Invidious");
        ShortVideoItem b1 = new ShortVideoItem(makeVideo("idB", "B1", "C", "c1", "0:25"), 25, true,
                ShortVideoItem.REASON_EXPLICIT_FLAG, "EG", "Invidious");
        ShortVideoItem a2 = new ShortVideoItem(makeVideo("idA", "A2", "C", "c1", "0:20"), 20, false,
                ShortVideoItem.REASON_SHORTS_URL, "GLOBAL", "Piped");

        List<ShortVideoItem> deduped = ShortsDetector.deduplicate(Arrays.asList(a1, b1, a2));
        assertEquals(2, deduped.size());
        assertEquals("idA", deduped.get(0).video.id);
        assertEquals("idB", deduped.get(1).video.id);
        assertEquals("A1", deduped.get(0).video.title);
    }

    @Test
    public void recommendationRanker_emptyProfilePreservesOriginalOrder() {
        List<VideoInfo> input = Arrays.asList(
                makeVideo("v1", "First", "ChA", "ca", "5:00"),
                makeVideo("v2", "Second", "ChB", "cb", "6:00"),
                makeVideo("v3", "Third", "ChC", "cc", "7:00")
        );

        RecommendationRanker.UserBehaviorProfile emptyProfile = RecommendationRanker.buildProfile(
                Collections.<OrcaDatabaseManager.WatchHistoryEntry>emptyList(),
                Collections.<OrcaDatabaseManager.InteractionEntry>emptyList(),
                Collections.<String>emptyList(),
                Collections.<String>emptySet()
        );
        assertTrue(emptyProfile.isEmpty());

        List<VideoInfo> ranked = RecommendationRanker.rankVideos(input, "trending", emptyProfile);
        assertEquals(3, ranked.size());
        assertEquals("v1", ranked.get(0).id);
        assertEquals("v2", ranked.get(1).id);
        assertEquals("v3", ranked.get(2).id);
    }

    @Test
    public void recommendationRanker_boostsPositiveSignalsAndPenalizesDislikes() {
        VideoInfo neutral = makeVideo("v1", "General News", "NewsHub", "c_news", "4:00");
        VideoInfo disliked = makeVideo("v2", "Disliked Clip", "SpamChan", "c_spam", "4:00");
        VideoInfo preferred = makeVideo("v3", "Cairo Architecture Documentary", "FavChan", "c_fav", "12:00");

        List<OrcaDatabaseManager.WatchHistoryEntry> history = new ArrayList<OrcaDatabaseManager.WatchHistoryEntry>();
        history.add(new OrcaDatabaseManager.WatchHistoryEntry("past_fav", "Old Doc", "FavChan", "trending", 1000L, 400L, 92f));

        List<OrcaDatabaseManager.InteractionEntry> interactions = new ArrayList<OrcaDatabaseManager.InteractionEntry>();
        interactions.add(new OrcaDatabaseManager.InteractionEntry("v2", OrcaDatabaseManager.INTERACTION_DISLIKE, "SpamChan", "trending", 2000L));
        interactions.add(new OrcaDatabaseManager.InteractionEntry("past_fav", OrcaDatabaseManager.INTERACTION_LIKE, "FavChan", "trending", 2000L));

        Set<String> subs = new HashSet<String>();
        subs.add("c_fav");

        RecommendationRanker.UserBehaviorProfile profile = RecommendationRanker.buildProfile(
                history,
                interactions,
                Arrays.asList("cairo architecture"),
                subs
        );

        List<VideoInfo> ranked = RecommendationRanker.rankVideos(
                Arrays.asList(neutral, disliked, preferred),
                "trending",
                profile
        );

        assertEquals(3, ranked.size());
        assertEquals("v3", ranked.get(0).id);
        assertEquals("v1", ranked.get(1).id);
        assertEquals("v2", ranked.get(2).id);
    }
}
