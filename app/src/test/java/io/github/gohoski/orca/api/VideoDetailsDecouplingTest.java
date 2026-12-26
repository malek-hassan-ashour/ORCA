package io.github.gohoski.orca.api;

import org.junit.Test;

import cc.nnproject.json.JSON;
import cc.nnproject.json.JSONObject;
import io.github.gohoski.orca.data.Video;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * Verifies that metadata loading is decoupled from stream extraction across
 * Invidious and Piped parsers so missing muxed streams never trigger DETAILS_LOADING_FAILED.
 */
public class VideoDetailsDecouplingTest {

    @Test
    public void invidiousParsesMetadataWhenFormatStreamsEmptyAndNoManifest() throws Exception {
        JSONObject json = JSON.getObject("{"
                + "\"title\":\"Test Documentary\","
                + "\"author\":\"Nature Channel\","
                + "\"authorId\":\"UC12345\","
                + "\"lengthSeconds\":245,"
                + "\"viewCount\":98765,"
                + "\"formatStreams\":[]"
                + "}");

        Video video = Invidious.parseVideoDetails("https://inv.example.com", "dQw4w9WgXcQ", json);
        assertNotNull(video);
        assertEquals("dQw4w9WgXcQ", video.id);
        assertEquals("Test Documentary", video.title);
        assertEquals("Nature Channel", video.channel);
        assertEquals(245, video.length);
        assertEquals(98765L, video.views);
        assertNull(video.videoUrl);
        assertNotNull(video.related);
        assertTrue(video.related.isEmpty());
    }

    @Test
    public void invidiousFallsBackToHlsManifestWhenFormatStreamsMissing() throws Exception {
        JSONObject json = JSON.getObject("{"
                + "\"title\":\"Live Broadcast\","
                + "\"author\":\"News Live\","
                + "\"authorId\":\"UCLIVE\","
                + "\"hlsUrl\":\"/api/manifest/hls_variant/playlist.m3u8\""
                + "}");

        Video video = Invidious.parseVideoDetails("https://inv.example.com", "live1234567", json);
        assertNotNull(video);
        assertEquals("https://inv.example.com/api/manifest/hls_variant/playlist.m3u8", video.videoUrl);
    }

    @Test
    public void pipedParsesMetadataWithEmptyStreamsAndShortUploaderUrl() throws Exception {
        JSONObject json = JSON.getObject("{"
                + "\"title\":\"Piped Video\","
                + "\"uploader\":\"Creator\","
                + "\"uploaderUrl\":\"/c\","
                + "\"duration\":120,"
                + "\"views\":4200,"
                + "\"videoStreams\":[],"
                + "\"hls\":\"null\""
                + "}");

        Video video = Piped.parseVideoDetails(
                "https://pipedapi.example.com",
                "https://pipedproxy.example.com",
                "vid12345678",
                json);
        assertNotNull(video);
        assertEquals("vid12345678", video.id);
        assertEquals("Piped Video", video.title);
        assertEquals("Creator", video.channel);
        assertEquals(120, video.length);
        assertEquals(4200L, video.views);
        assertNull(video.videoUrl);
    }

    @Test
    public void pipedFallsBackToHlsManifestWhenVideoStreamsEmpty() throws Exception {
        JSONObject json = JSON.getObject("{"
                + "\"title\":\"Adaptive Stream\","
                + "\"uploader\":\"Studio\","
                + "\"uploaderUrl\":\"/channel/UC99999999\","
                + "\"videoStreams\":[],"
                + "\"hls\":\"https://cdn.example.com/live/master.m3u8\""
                + "}");

        Video video = Piped.parseVideoDetails(
                "https://piped.example.com",
                "https://piped.example.com",
                "hls12345678",
                json);
        assertNotNull(video);
        assertEquals("https://cdn.example.com/live/master.m3u8", video.videoUrl);
    }
}
