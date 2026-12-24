/*
 * ORCA — Android Video Client
 * Copyright © 2026 Malek Hassan Ashour. Licensed under GPL-3.0-only.
 */
package io.github.gohoski.orca.api;

import org.junit.Test;

import java.io.IOException;

import cc.nnproject.json.JSON;
import cc.nnproject.json.JSONArray;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.fail;

/**
 * Pure JVM tests for Piped and Invidious stream selection and thumbnail routing.
 */
public class StreamSelectionTest {

    @Test
    public void pipedSelectBestMuxedStream_skipsVideoOnlyAndPrefersMp4() throws Exception {
        String json = "["
                + "{\"url\":\"https://proxy.example/video-only.webm\",\"format\":\"WEBM\",\"quality\":\"1080p\",\"videoOnly\":true},"
                + "{\"url\":\"https://proxy.example/muxed-360.mp4\",\"format\":\"MPEG_4\",\"quality\":\"360p\",\"videoOnly\":false},"
                + "{\"url\":\"https://proxy.example/muxed-720.mp4\",\"format\":\"MPEG_4\",\"quality\":\"720p\",\"videoOnly\":false},"
                + "{\"url\":\"https://proxy.example/video-only-720.mp4\",\"format\":\"MPEG_4\",\"quality\":\"720p\",\"videoOnly\":true}"
                + "]";
        JSONArray streams = JSON.getArray(json);

        assertEquals("https://proxy.example/muxed-360.mp4",
                Piped.selectBestMuxedStream(streams, "360"));
        assertEquals("https://proxy.example/muxed-720.mp4",
                Piped.selectBestMuxedStream(streams, "720"));
        assertEquals("https://proxy.example/muxed-360.mp4",
                Piped.selectBestMuxedStream(streams, "480"));
    }

    @Test
    public void pipedSelectBestMuxedStream_throwsOnEmptyArray() {
        try {
            Piped.selectBestMuxedStream(JSON.getArray("[]"), "360");
            fail("Expected IOException for empty Piped videoStreams");
        } catch (IOException expected) {
            // Expected
        }
    }

    @Test
    public void pipedGetThumbnail_usesDirectYtimgWhenNoSeparateProxyConfigured() {
        Piped noProxy = new Piped("https://pipedapi.kavin.rocks", "https://pipedapi.kavin.rocks");
        assertEquals("https://i.ytimg.com/vi/abc123/mqdefault.jpg", noProxy.getThumbnail("abc123"));

        Piped withProxy = new Piped("https://pipedapi.kavin.rocks", "https://pipedproxy.kavin.rocks");
        assertEquals("https://pipedproxy.kavin.rocks/vi/abc123/mqdefault.jpg?host=i.ytimg.com&rewrite=false",
                withProxy.getThumbnail("abc123"));
    }

    @Test
    public void invidiousSelectBestFormatStream_prefersMatchingMp4AndThrowsWhenEmpty() throws Exception {
        String json = "["
                + "{\"url\":\"/videoplayback?itag=43\",\"type\":\"video/webm\",\"qualityLabel\":\"360p\"},"
                + "{\"url\":\"/videoplayback?itag=18\",\"type\":\"video/mp4; codecs=avc1\",\"qualityLabel\":\"360p\"},"
                + "{\"url\":\"/videoplayback?itag=22\",\"type\":\"video/mp4; codecs=avc1\",\"qualityLabel\":\"720p\"}"
                + "]";
        JSONArray streams = JSON.getArray(json);

        assertEquals("/videoplayback?itag=18", Invidious.selectBestFormatStream(streams, "360"));
        assertEquals("/videoplayback?itag=22", Invidious.selectBestFormatStream(streams, "720"));

        try {
            Invidious.selectBestFormatStream(JSON.getArray("[]"), "360");
            fail("Expected IOException for empty Invidious formatStreams");
        } catch (IOException expected) {
            // Expected
        }
    }
}
