/*
 * ORCA — Android Video Client
 * Copyright © 2026 Malek Hassan Ashour. Licensed under GPL-3.0-only.
 * SPDX-License-Identifier: GPL-3.0-only
 */
package io.github.gohoski.orca.player;

import androidx.media3.common.PlaybackException;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * Pure JVM unit tests covering ORCA v1.3.0 internal Media3 player logic:
 * MIME detection, secret-safe header handling, speeds, resize modes,
 * error mapping, quality deduplication, and non-buffering watch-time tracking.
 */
public class OrcaInternalPlayerLogicTest {

    @Test
    public void mimeDetection_supportsProgressiveHlsDashAndContentType() {
        assertEquals(PlaybackSource.MIME_HLS,
                PlaybackSource.detectMimeType("https://cdn.example.org/live/master.m3u8?token=abc", null));
        assertEquals(PlaybackSource.MIME_DASH,
                PlaybackSource.detectMimeType("https://cdn.example.org/manifest/stream.mpd", null));
        assertEquals(PlaybackSource.MIME_WEBM,
                PlaybackSource.detectMimeType("https://cdn.example.org/video/clip.webm", null));
        assertEquals(PlaybackSource.MIME_MP4,
                PlaybackSource.detectMimeType("https://cdn.example.org/video/clip.mp4", null));
        assertEquals(PlaybackSource.MIME_HLS,
                PlaybackSource.detectMimeType("https://cdn.example.org/stream", "application/vnd.apple.mpegurl"));
        assertEquals(PlaybackSource.MIME_DASH,
                PlaybackSource.detectMimeType("https://cdn.example.org/stream", "application/dash+xml"));
        assertNull(PlaybackSource.detectMimeType("https://cdn.example.org/videoplayback?id=123", null));
    }

    @Test
    public void playbackSource_redactsSensitiveHeadersInDebugOutput() {
        Map<String, String> headers = new LinkedHashMap<String, String>();
        headers.put("Referer", "https://example.org/\r\nInjected: bad");
        headers.put("Cookie", "SESSION=super_secret_cookie_value");
        headers.put("Authorization", "Bearer top_secret_jwt_token");
        headers.put("X-Access-Token", "secret_token_value");

        PlaybackSource source = new PlaybackSource(
                "https://video.example.org/play.m3u8?sig=very_secret_sig",
                null,
                headers,
                "video.example.org",
                false,
                false,
                Collections.<PlaybackSource.QualityOption>emptyList());

        assertTrue(source.isAdaptive());
        assertEquals("https://example.org/  Injected: bad", source.headers.get("Referer"));
        String debug = source.toSafeDebugString();
        assertFalse(debug.contains("super_secret_cookie_value"));
        assertFalse(debug.contains("top_secret_jwt_token"));
        assertFalse(debug.contains("secret_token_value"));
        assertFalse(debug.contains("very_secret_sig"));
        assertTrue(debug.contains("<redacted>"));
    }

    @Test
    public void playbackSource_detectsLocalPathsAndParsesHeights() {
        assertTrue(PlaybackSource.isLocalUri("file:///storage/emulated/0/video.mp4"));
        assertTrue(PlaybackSource.isLocalUri("content://com.malekhassan.orca.provider/video.mp4"));
        assertTrue(PlaybackSource.isLocalUri("/data/user/0/com.malekhassan.orca/files/v.mp4"));
        assertFalse(PlaybackSource.isLocalUri("https://example.org/v.mp4"));

        assertEquals(1080, PlaybackSource.parseHeightFromLabel("1080p60"));
        assertEquals(720, PlaybackSource.parseHeightFromLabel("720p"));
        assertEquals(360, PlaybackSource.parseHeightFromLabel("360"));
        assertEquals(0, PlaybackSource.parseHeightFromLabel("Audio only"));
    }

    @Test
    public void playbackSpeed_supportsRequiredPresetsAndClampsSafely() {
        float[] expected = new float[] {0.25f, 0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f, 2.5f, 3.0f};
        assertEquals(expected.length, PlaybackSpeed.SUPPORTED_SPEEDS.length);
        for (int i = 0; i < expected.length; i++) {
            assertEquals(expected[i], PlaybackSpeed.SUPPORTED_SPEEDS[i], 0.001f);
        }
        assertEquals(1.0f, PlaybackSpeed.clamp(Float.NaN), 0.001f);
        assertEquals(1.0f, PlaybackSpeed.clamp(Float.POSITIVE_INFINITY), 0.001f);
        assertEquals(0.25f, PlaybackSpeed.clamp(0.05f), 0.001f);
        assertEquals(3.0f, PlaybackSpeed.clamp(9.0f), 0.001f);
    }

    @Test
    public void resizeMode_cyclesCleanlyAndRoundTripsIds() {
        assertEquals(PlaybackResizeMode.FILL, PlaybackResizeMode.FIT.next());
        assertEquals(PlaybackResizeMode.ZOOM, PlaybackResizeMode.FILL.next());
        assertEquals(PlaybackResizeMode.FIT, PlaybackResizeMode.ZOOM.next());
        assertEquals(PlaybackResizeMode.FILL, PlaybackResizeMode.fromId(PlaybackResizeMode.FILL.id));
        assertEquals(PlaybackResizeMode.FIT, PlaybackResizeMode.fromId(999));
    }

    @Test
    public void errorMapper_classifiesHttpAudioFormatAndNetworkFailures() {
        PlaybackErrorMapper.MappedError forbidden =
                PlaybackErrorMapper.classify(PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS, 403, "");
        assertEquals(PlaybackErrorMapper.Category.EXPIRED_OR_FORBIDDEN, forbidden.category);
        assertTrue(forbidden.shouldRefreshSource);

        PlaybackErrorMapper.MappedError gone =
                PlaybackErrorMapper.classify(PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS, 410, "");
        assertEquals(PlaybackErrorMapper.Category.EXPIRED_OR_FORBIDDEN, gone.category);
        assertTrue(gone.shouldRefreshSource);

        PlaybackErrorMapper.MappedError notFound =
                PlaybackErrorMapper.classify(PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS, 404, "");
        assertEquals(PlaybackErrorMapper.Category.NOT_FOUND, notFound.category);

        PlaybackErrorMapper.MappedError server =
                PlaybackErrorMapper.classify(PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS, 503, "");
        assertEquals(PlaybackErrorMapper.Category.SERVER_ERROR, server.category);
        assertTrue(server.shouldRefreshSource);

        PlaybackErrorMapper.MappedError audio =
                PlaybackErrorMapper.classify(PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED, 0, "");
        assertEquals(PlaybackErrorMapper.Category.AUDIO_ERROR, audio.category);
        assertFalse(audio.shouldRefreshSource);

        PlaybackErrorMapper.MappedError unsupported =
                PlaybackErrorMapper.classify(PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED, 0, "");
        assertEquals(PlaybackErrorMapper.Category.UNSUPPORTED_FORMAT, unsupported.category);
        assertFalse(unsupported.recoverable);

        PlaybackErrorMapper.MappedError network =
                PlaybackErrorMapper.classify(PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT, 0, "timeout");
        assertEquals(PlaybackErrorMapper.Category.NETWORK, network.category);
        assertTrue(network.shouldRefreshSource);

        PlaybackErrorMapper.MappedError decodingFailed =
                PlaybackErrorMapper.classify(PlaybackException.ERROR_CODE_DECODING_FAILED, 0, "");
        assertEquals(PlaybackErrorMapper.Category.UNSUPPORTED_FORMAT, decodingFailed.category);
        assertTrue(decodingFailed.recoverable);
        assertTrue(PlaybackErrorMapper.isCodecOrDecoderError(PlaybackException.ERROR_CODE_DECODING_FAILED));
        assertTrue(PlaybackErrorMapper.isCodecOrDecoderError(PlaybackException.ERROR_CODE_DECODER_INIT_FAILED));

        PlaybackErrorMapper.MappedError malformedContainer =
                PlaybackErrorMapper.classify(PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED, 0, "");
        assertEquals(PlaybackErrorMapper.Category.UNSUPPORTED_FORMAT, malformedContainer.category);
        assertTrue(PlaybackErrorMapper.shouldRetryWithoutMime(PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED));
        assertTrue(PlaybackErrorMapper.shouldRetryWithoutMime(PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED));
        assertFalse(PlaybackErrorMapper.shouldRetryWithoutMime(PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT));

        PlaybackErrorMapper.MappedError missingFile =
                PlaybackErrorMapper.classify(PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND, 0, "");
        assertEquals(PlaybackErrorMapper.Category.NOT_FOUND, missingFile.category);
        assertFalse(missingFile.shouldRefreshSource);
    }

    @Test
    public void internalPlayer_autoSniffsProgressiveMimeTypesAndIsolatesHeaders() {
        assertNull(OrcaInternalPlayer.resolveMediaItemMimeType(PlaybackSource.MIME_MP4, true));
        assertNull(OrcaInternalPlayer.resolveMediaItemMimeType(PlaybackSource.MIME_WEBM, true));
        assertEquals("application/x-mpegURL", OrcaInternalPlayer.resolveMediaItemMimeType(PlaybackSource.MIME_HLS, true));
        assertEquals("application/dash+xml", OrcaInternalPlayer.resolveMediaItemMimeType(PlaybackSource.MIME_DASH, true));
        assertNull(OrcaInternalPlayer.resolveMediaItemMimeType(PlaybackSource.MIME_HLS, false));

        Map<String, String> empty = Collections.emptyMap();
        Map<String, String> refererA = Collections.singletonMap("Referer", "https://a.example.org/");
        Map<String, String> refererB = Collections.singletonMap("Referer", "https://b.example.org/");

        assertTrue(OrcaInternalPlayer.shouldRebuildPlayer(false, empty, empty, false, false));
        assertFalse(OrcaInternalPlayer.shouldRebuildPlayer(true, empty, empty, false, false));
        assertFalse(OrcaInternalPlayer.shouldRebuildPlayer(true, refererA, refererA, false, false));
        // Must rebuild when switching from custom headers back to empty headers (prevents stale header leak!).
        assertTrue(OrcaInternalPlayer.shouldRebuildPlayer(true, refererA, empty, false, false));
        assertTrue(OrcaInternalPlayer.shouldRebuildPlayer(true, refererA, refererB, false, false));
        assertTrue(OrcaInternalPlayer.shouldRebuildPlayer(true, empty, empty, false, true));
    }

    @Test
    public void watchTimeTracker_excludesBufferingAndDeduplicatesEvents() {
        WatchTimeTracker tracker = new WatchTimeTracker();

        // Buffering for 20s before first play must NOT count or fire VIDEO_OPENED.
        assertFalse(tracker.updatePlayingState(false, 1000L));
        assertFalse(tracker.isOpenedFired());
        assertEquals(0L, tracker.getActiveWatchedMs(21000L));

        // Actual active playback begins at 21s -> fires VIDEO_OPENED exactly once.
        assertTrue(tracker.updatePlayingState(true, 21000L));
        assertTrue(tracker.isOpenedFired());
        assertEquals(5000L, tracker.getActiveWatchedMs(26000L));

        // Rebuffer for 15s (26s -> 41s) -> MUST NOT inflate watch time.
        assertFalse(tracker.updatePlayingState(false, 26000L));
        assertEquals(5000L, tracker.getActiveWatchedMs(41000L));

        // Resume playing for 4s (41s -> 45s) -> VIDEO_OPENED must NOT fire again.
        assertFalse(tracker.updatePlayingState(true, 41000L));
        assertEquals(9000L, tracker.getActiveWatchedMs(45000L));

        // Milestones fire once per bucket.
        assertEquals(0, tracker.consumeMilestoneBucket(10000L, 100000L));
        assertEquals(30, tracker.consumeMilestoneBucket(35000L, 100000L));
        assertEquals(0, tracker.consumeMilestoneBucket(40000L, 100000L));
        assertEquals(80, tracker.consumeMilestoneBucket(82000L, 100000L));
        assertEquals(0, tracker.consumeMilestoneBucket(90000L, 100000L));

        // Skip only triggers when watchedSec < 30 && pct < 30 and not completed.
        assertFalse(tracker.consumeSkipped(40000L, 100000L, 45000L));
        assertTrue(tracker.consumeSkipped(12000L, 100000L, 45000L));
        assertFalse(tracker.consumeSkipped(12000L, 100000L, 45000L)); // No duplicate skip.

        assertTrue(tracker.consumeCompleted());
        assertFalse(tracker.consumeCompleted()); // No duplicate completion.
    }

    @Test
    public void trackSelectionHelper_dedupesSortsAndNeverInventsFakeQualities() {
        assertTrue(TrackSelectionHelper.dedupeAndSortQualities(Collections.<TrackSelectionHelper.QualityItem>emptyList(), "Auto").isEmpty());

        List<TrackSelectionHelper.QualityItem> raw = Arrays.asList(
                new TrackSelectionHelper.QualityItem("360p", 360, 0, 0, false, false, null),
                new TrackSelectionHelper.QualityItem("1080p", 1080, 0, 1, false, false, null),
                new TrackSelectionHelper.QualityItem("720p", 720, 0, 2, false, true, null),
                new TrackSelectionHelper.QualityItem("720p", 720, 0, 3, false, false, null)
        );
        List<TrackSelectionHelper.QualityItem> result = TrackSelectionHelper.dedupeAndSortQualities(raw, "Auto");
        assertEquals(4, result.size()); // Auto + 1080p + 720p + 360p
        assertTrue(result.get(0).isAuto);
        assertFalse(result.get(0).isSelected);
        assertEquals(1080, result.get(1).height);
        assertEquals(720, result.get(2).height);
        assertTrue(result.get(2).isSelected);
        assertEquals(360, result.get(3).height);
    }
}
