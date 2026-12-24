/*
 * ORCA — Android Video Client
 * Copyright © 2026 Malek Hassan Ashour. Licensed under GPL-3.0-only.
 */
package io.github.gohoski.orca.api;

import org.junit.Test;

import java.io.IOException;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

import cc.nnproject.json.JSON;
import cc.nnproject.json.JSONArray;
import io.github.gohoski.orca.data.Channel;
import io.github.gohoski.orca.data.Comment;
import io.github.gohoski.orca.data.ShortVideoItem;
import io.github.gohoski.orca.data.Video;
import io.github.gohoski.orca.data.VideoInfo;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * Pure JVM tests verifying Shorts discovery parsing, failover error propagation,
 * null-quality normalization, and excluded-host retry routing.
 */
public class ShortsDiscoveryFixesTest {

    private static class FakeShortsRegional implements RegionalMetadata {
        private final IOException error;
        private final List<ShortVideoItem> shorts;
        int calls = 0;

        FakeShortsRegional(IOException error, List<ShortVideoItem> shorts) {
            this.error = error;
            this.shorts = shorts;
        }

        @Override
        public String getName() {
            return "FakeRegional";
        }

        @Override
        public String getHost() {
            return "regional.example";
        }

        @Override
        public List<VideoInfo> getRegionalTrending(String regionCode, String category) {
            return Collections.emptyList();
        }

        @Override
        public List<VideoInfo> searchSorted(String query, String sortBy, String regionCode) {
            return Collections.emptyList();
        }

        @Override
        public List<ShortVideoItem> getShortsCandidates(String regionCode, int page) throws IOException {
            calls++;
            if (error != null) throw error;
            return shorts;
        }
    }

    private static class FakeStreamMetadata implements Metadata, VideoStream {
        private final String host;
        private final IOException error;
        private final String streamUrl;
        private final List<VideoInfo> secondQueryResults;
        int searchCalls = 0;
        int streamCalls = 0;
        String lastQuality = null;

        FakeStreamMetadata(String host, IOException error, String streamUrl, List<VideoInfo> secondQueryResults) {
            this.host = host;
            this.error = error;
            this.streamUrl = streamUrl;
            this.secondQueryResults = secondQueryResults;
        }

        @Override public String getName() { return "Fake"; }
        @Override public String getHost() { return host; }
        @Override public List<VideoInfo> getPopularVideos() { return Collections.emptyList(); }
        @Override
        public List<VideoInfo> search(String q) throws IOException {
            searchCalls++;
            if (error != null) throw error;
            if ("#youtubeshorts".equals(q) && secondQueryResults != null) {
                return secondQueryResults;
            }
            return Collections.emptyList();
        }
        @Override public List<String> searchSuggestions(String q) { return Collections.emptyList(); }
        @Override public Video getVideo(String id) { return null; }
        @Override public List<VideoInfo> getRelated(String id) { return Collections.emptyList(); }
        @Override public List<Comment> getComments(String id) { return Collections.emptyList(); }
        @Override public String getThumbnail(String id) { return ""; }
        @Override public Channel getChannel(String id) { return null; }
        @Override public String getChannelIcon(String id) { return ""; }
        @Override public List<VideoInfo> getChannelVideos(String id, int sort) { return Collections.emptyList(); }

        @Override
        public String getVideoUrl(String id, String quality, int timeout) throws IOException {
            streamCalls++;
            lastQuality = quality;
            if (error != null) throw error;
            return streamUrl;
        }
    }

    @Test
    public void invidiousParseShortsArray_recognizesShortVideoTypeAndMissingThumbnails() {
        Invidious invidious = new Invidious("https://inv.example");
        String json = "["
                + "{\"type\":\"shortVideo\",\"videoId\":\"sv1\",\"title\":\"Clip 1\",\"author\":\"A\",\"authorId\":\"c1\",\"lengthSeconds\":35},"
                + "{\"type\":\"video\",\"videoId\":\"v2\",\"title\":\"Long\",\"author\":\"B\",\"authorId\":\"c2\",\"lengthSeconds\":300},"
                + "{\"type\":\"channel\",\"authorId\":\"c3\",\"author\":\"NotAVideo\"}"
                + "]";
        JSONArray arr = JSON.getArray(json);
        List<ShortVideoItem> parsed = invidious.parseShortsArray(arr, false, "EG");

        assertEquals(1, parsed.size());
        assertEquals("sv1", parsed.get(0).video.id);
        assertEquals(ShortVideoItem.REASON_EXPLICIT_FLAG, parsed.get(0).detectionReason);
    }

    @Test
    public void pipedParseShortsArray_skipsChannelsAndTrimsShortsUrls() {
        assertEquals("abc123", Piped.extractVideoIdFromPipedUrl("/shorts/abc123?feature=share"));
        assertEquals("xyz789", Piped.extractVideoIdFromPipedUrl("https://youtube.com/shorts/xyz789/extra"));
        assertEquals("", Piped.extractVideoIdFromPipedUrl("/channel/UC1234567890"));
        assertEquals("", Piped.extractVideoIdFromPipedUrl("/playlist?list=PL123456"));

        Piped piped = new Piped("https://piped.example", "https://piped.example");
        String json = "["
                + "{\"type\":\"channel\",\"url\":\"/channel/UC1234567890\",\"name\":\"Chan\"},"
                + "{\"type\":\"playlist\",\"url\":\"/playlist?list=PL123\",\"name\":\"PL\"},"
                + "{\"type\":\"stream\",\"url\":\"/shorts/sh1?si=99\",\"title\":\"Short One\",\"uploaderName\":\"U\",\"uploaderUrl\":\"/channel/UC1\",\"duration\":42,\"views\":100}"
                + "]";
        List<ShortVideoItem> parsed = piped.parseShortsArray(JSON.getArray(json), false, "SA");
        assertEquals(1, parsed.size());
        assertEquals("sh1", parsed.get(0).video.id);
        assertEquals(ShortVideoItem.REASON_SHORTS_URL, parsed.get(0).detectionReason);
    }

    @Test
    public void managerFetchShortsCandidates_throwsWhenAllFailAndFallsBackToSecondQuery() throws Exception {
        FakeShortsRegional brokenRegional = new FakeShortsRegional(new IOException("timeout"), null);
        FakeStreamMetadata brokenMeta = new FakeStreamMetadata("broken.example", new IOException("503"), null, null);
        Manager failingManager = Manager.createForTest(
                Collections.<Metadata>singletonList(brokenMeta),
                Collections.<VideoStream>emptyList(),
                Collections.<VideoStream>emptyList(),
                Collections.<Conversion>emptyList(),
                Collections.<ChannelApi>emptyList(),
                Collections.<RegionalMetadata>singletonList(brokenRegional),
                new Random(0L));

        try {
            failingManager.fetchShortsCandidates("EG", 1);
            fail("Expected IOException when all Shorts sources fail");
        } catch (IOException expected) {
            assertEquals(1, brokenRegional.calls);
            assertTrue(brokenMeta.searchCalls >= 1);
        }

        VideoInfo shortClip = new VideoInfo(
                "qs1", "Short #youtubeshorts", "https://img/qs1", "Chan", "", "c1", "0:48", 500L, new Date(1000L));
        FakeStreamMetadata fallbackMeta = new FakeStreamMetadata(
                "fallback.example", null, null, Collections.singletonList(shortClip));
        Manager fallbackManager = Manager.createForTest(
                Collections.<Metadata>singletonList(fallbackMeta),
                Collections.<VideoStream>emptyList(),
                Collections.<VideoStream>emptyList(),
                Collections.<Conversion>emptyList(),
                Collections.<ChannelApi>emptyList(),
                Collections.<RegionalMetadata>singletonList(brokenRegional),
                new Random(0L));

        List<ShortVideoItem> loaded = fallbackManager.fetchShortsCandidates("EG", 1);
        assertEquals(1, loaded.size());
        assertEquals("qs1", loaded.get(0).video.id);
        assertEquals(2, fallbackMeta.searchCalls);
    }

    @Test
    public void managerGetVideoUrl_normalizesNullQualityAndRespectsExcludedHosts() throws Exception {
        FakeStreamMetadata badHost = new FakeStreamMetadata("bad.example", null, "https://bad.example/s.mp4", null);
        FakeStreamMetadata goodHost = new FakeStreamMetadata("good.example", null, "https://good.example/s.mp4", null);
        Manager manager = Manager.createForTest(
                Arrays.<Metadata>asList(badHost, goodHost),
                Arrays.<VideoStream>asList(badHost, goodHost),
                Collections.<VideoStream>emptyList(),
                Collections.<Conversion>emptyList(),
                Collections.<ChannelApi>emptyList(),
                Collections.<RegionalMetadata>emptyList(),
                new Random(1L));

        Set<String> excluded = new HashSet<String>();
        excluded.add("bad.example");
        VideoStream[] winner = new VideoStream[1];

        String url = manager.getVideoUrl("vid1", null, 5000, winner, null, excluded);
        assertEquals("https://good.example/s.mp4", url);
        assertNotNull(winner[0]);
        assertEquals("good.example", winner[0].getHost());
        assertEquals(0, badHost.streamCalls);
        assertEquals("360", goodHost.lastQuality);
    }
}
