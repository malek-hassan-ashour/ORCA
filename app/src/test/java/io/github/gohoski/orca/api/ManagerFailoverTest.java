/*
 * ORCA — Android Video Client
 * Copyright © 2026 Malek Hassan Ashour. Licensed under GPL-3.0-only.
 */
package io.github.gohoski.orca.api;

import org.junit.Test;

import java.io.IOException;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Random;

import io.github.gohoski.orca.data.Channel;
import io.github.gohoski.orca.data.Comment;
import io.github.gohoski.orca.data.Video;
import io.github.gohoski.orca.data.VideoInfo;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * Pure JVM tests for Manager instance selection, fallback proxy behavior,
 * dead-instance pruning, and stream quality pool routing.
 */
public class ManagerFailoverTest {

    private static class FakeMetadata implements Metadata, VideoStream {
        private final String host;
        private final IOException errorToThrow;
        private final List<VideoInfo> searchResult;
        private final String streamUrl;
        int searchCalls = 0;
        int streamCalls = 0;

        FakeMetadata(String host, IOException errorToThrow, List<VideoInfo> searchResult, String streamUrl) {
            this.host = host;
            this.errorToThrow = errorToThrow;
            this.searchResult = searchResult;
            this.streamUrl = streamUrl;
        }

        @Override
        public String getName() {
            return "Fake";
        }

        @Override
        public String getHost() {
            return host;
        }

        @Override
        public List<VideoInfo> getPopularVideos() throws IOException {
            return searchResult;
        }

        @Override
        public List<VideoInfo> search(String q) throws IOException {
            searchCalls++;
            if (errorToThrow != null) throw errorToThrow;
            return searchResult;
        }

        @Override
        public List<String> searchSuggestions(String q) throws IOException {
            return Collections.emptyList();
        }

        @Override
        public Video getVideo(String id) throws IOException {
            return null;
        }

        @Override
        public List<VideoInfo> getRelated(String id) throws IOException {
            return Collections.emptyList();
        }

        @Override
        public List<Comment> getComments(String id) throws IOException {
            return Collections.emptyList();
        }

        @Override
        public String getThumbnail(String id) {
            return "";
        }

        @Override
        public Channel getChannel(String id) throws IOException {
            return null;
        }

        @Override
        public String getChannelIcon(String id) throws IOException {
            return "";
        }

        @Override
        public List<VideoInfo> getChannelVideos(String id, int sort) throws IOException {
            return Collections.emptyList();
        }

        @Override
        public String getVideoUrl(String id, String quality, int timeout) throws IOException {
            streamCalls++;
            if (errorToThrow != null) throw errorToThrow;
            return streamUrl;
        }
    }

    @Test
    public void getMetadata_failsOverToHealthyInstanceAndRetainsIt() throws Exception {
        FakeMetadata failing = new FakeMetadata("failing.example", new IOException("503"), null, null);
        List<VideoInfo> okList = Collections.singletonList(
                new VideoInfo("v1", "ORCA", "", "Channel", "", "ch1", "1:00", 100L, new Date(1000L)));
        FakeMetadata healthy = new FakeMetadata("healthy.example", null, okList, null);

        // Deterministic Random that picks index 0 ("failing") first, then falls back to "healthy"
        Random deterministic = new Random(0L) {
            @Override
            public int nextInt(int bound) {
                return 0;
            }
        };

        Manager manager = Manager.createForTest(
                Arrays.<Metadata>asList(failing, healthy),
                Collections.<VideoStream>emptyList(),
                Collections.<VideoStream>emptyList(),
                Collections.<Conversion>emptyList(),
                Collections.<ChannelApi>emptyList(),
                Collections.<RegionalMetadata>emptyList(),
                deterministic);

        Metadata proxy = manager.getMetadata();
        List<VideoInfo> result = proxy.search("orca");
        assertSame(okList, result);
        assertEquals(1, failing.searchCalls);
        assertEquals(1, healthy.searchCalls);
        assertSame(healthy, manager.getCurrentInstance(proxy));
    }

    @Test
    public void getMetadata_rethrowsContentUnavailableImmediatelyWithoutFallback() throws Exception {
        FakeMetadata unavailable = new FakeMetadata(
                "primary.example", new ContentUnavailableException("Video unavailable"), null, null);
        FakeMetadata secondary = new FakeMetadata(
                "secondary.example", null, Collections.<VideoInfo>emptyList(), null);

        Random deterministic = new Random(0L) {
            @Override
            public int nextInt(int bound) {
                return 0;
            }
        };

        Manager manager = Manager.createForTest(
                Arrays.<Metadata>asList(unavailable, secondary),
                Collections.<VideoStream>emptyList(),
                Collections.<VideoStream>emptyList(),
                Collections.<Conversion>emptyList(),
                Collections.<ChannelApi>emptyList(),
                Collections.<RegionalMetadata>emptyList(),
                deterministic);

        try {
            manager.getMetadata().search("missing");
            fail("Expected ContentUnavailableException to be rethrown");
        } catch (ContentUnavailableException expected) {
            assertEquals(1, unavailable.searchCalls);
            assertEquals(0, secondary.searchCalls);
        }
    }

    @Test
    public void getVideoUrl_removesDeadInstanceOnUnknownHostAndRoutesQualityPools() throws Exception {
        FakeMetadata dead360 = new FakeMetadata(
                "dead360.example", new UnknownHostException("dead360.example"), null, null);
        FakeMetadata alive360 = new FakeMetadata(
                "alive360.example", null, null, "https://alive360.example/360.mp4");
        FakeMetadata alive720 = new FakeMetadata(
                "alive720.example", null, null, "https://alive720.example/720.mp4");

        Manager manager = Manager.createForTest(
                Arrays.<Metadata>asList(dead360, alive360, alive720),
                Arrays.<VideoStream>asList(dead360, alive360),
                Arrays.<VideoStream>asList(alive720),
                Collections.<Conversion>emptyList(),
                Collections.<ChannelApi>emptyList(),
                Collections.<RegionalMetadata>emptyList(),
                new Random(42L));

        VideoStream[] winner360 = new VideoStream[1];
        final List<VideoStream> attempted = new ArrayList<VideoStream>();
        String url360 = manager.getVideoUrl("vid1", "360", 5000, winner360, new Manager.InstanceAttemptListener() {
            @Override
            public void onInstanceAttempt(VideoStream instance) {
                attempted.add(instance);
            }
        });

        assertEquals("https://alive360.example/360.mp4", url360);
        assertSame(alive360, winner360[0]);
        assertTrue(attempted.contains(alive360));
        // Dead instance must have been pruned from videoInstances
        for (VideoStream vs : manager.getVideoInstances()) {
            assertTrue(!"dead360.example".equals(vs.getHost()));
        }

        // 720p must route strictly to hqInstances
        VideoStream[] winner720 = new VideoStream[1];
        String url720 = manager.getVideoUrl("vid1", "720", 5000, winner720, null);
        assertEquals("https://alive720.example/720.mp4", url720);
        assertSame(alive720, winner720[0]);
        assertEquals(1, alive720.streamCalls);
    }

    @Test
    public void getPopularMetadata_returnsYtApiLegacyOnlyOrNullWhenAbsent() {
        FakeMetadata nonLegacy = new FakeMetadata("inv.example", null, Collections.<VideoInfo>emptyList(), null);
        Manager withoutLegacy = Manager.createForTest(
                Arrays.<Metadata>asList(nonLegacy),
                Collections.<VideoStream>emptyList(),
                Collections.<VideoStream>emptyList(),
                Collections.<Conversion>emptyList(),
                Collections.<ChannelApi>emptyList(),
                Collections.<RegionalMetadata>emptyList(),
                new Random(0L));
        assertNull(withoutLegacy.getPopularMetadata());

        YtApiLegacy legacy = new YtApiLegacy("http://45.132.96.44:2823");
        Manager withLegacy = Manager.createForTest(
                Arrays.<Metadata>asList(nonLegacy, legacy),
                Collections.<VideoStream>emptyList(),
                Collections.<VideoStream>emptyList(),
                Collections.<Conversion>emptyList(),
                Collections.<ChannelApi>emptyList(),
                Collections.<RegionalMetadata>emptyList(),
                new Random(0L));
        assertNotNull(withLegacy.getPopularMetadata());
    }

    @Test
    public void getVideoUrl_fallsBackToVideoInstancesWhenHqPoolEmptyOrFails() throws Exception {
        FakeMetadata deadHq = new FakeMetadata(
                "deadhq.example", new IOException("503"), null, null);
        FakeMetadata fallback360 = new FakeMetadata(
                "inv.example", null, null, "https://inv.example/360.mp4");

        // Case 1: HQ pool empty -> falls back to videoInstances
        Manager emptyHqManager = Manager.createForTest(
                Arrays.<Metadata>asList(fallback360),
                Arrays.<VideoStream>asList(fallback360),
                Collections.<VideoStream>emptyList(),
                Collections.<Conversion>emptyList(),
                Collections.<ChannelApi>emptyList(),
                Collections.<RegionalMetadata>emptyList(),
                new Random(0L));
        VideoStream[] winner1 = new VideoStream[1];
        assertEquals("https://inv.example/360.mp4",
                emptyHqManager.getVideoUrl("vid1", "720", 5000, winner1, null));
        assertSame(fallback360, winner1[0]);

        // Case 2: HQ pool fails -> falls back to videoInstances
        Manager failingHqManager = Manager.createForTest(
                Arrays.<Metadata>asList(deadHq, fallback360),
                Arrays.<VideoStream>asList(fallback360),
                Arrays.<VideoStream>asList(deadHq),
                Collections.<Conversion>emptyList(),
                Collections.<ChannelApi>emptyList(),
                Collections.<RegionalMetadata>emptyList(),
                new Random(0L));
        VideoStream[] winner2 = new VideoStream[1];
        assertEquals("https://inv.example/360.mp4",
                failingHqManager.getVideoUrl("vid1", "1080", 5000, winner2, null));
        assertEquals(1, deadHq.streamCalls);
        assertSame(fallback360, winner2[0]);
    }
}
