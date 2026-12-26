package io.github.gohoski.orca.player;

import androidx.media3.common.PlaybackException;

import org.junit.Test;

import java.io.IOException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import io.github.gohoski.orca.api.ContentUnavailableException;
import io.github.gohoski.orca.api.Manager;
import io.github.gohoski.orca.api.SourceProvider;
import io.github.gohoski.orca.api.VideoStream;
import io.github.gohoski.orca.player.PlaybackErrorMapper.Category;
import io.github.gohoski.orca.player.PlaybackErrorMapper.FailureStage;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * Regression tests covering the playback initialization pipeline:
 * URL validation, HQ-to-standard failover, header preservation, and structured failure stages.
 */
public class PlaybackInitializationRegressionTest {

    @Test
    public void validatesPlayableUrlsStrictly() {
        assertTrue(PlaybackSource.isValidPlayableUrl("https://cdn.example.com/video.mp4?itag=18"));
        assertTrue(PlaybackSource.isValidPlayableUrl("http://192.168.1.5:8080/stream.m3u8"));
        assertTrue(PlaybackSource.isValidPlayableUrl("file:///storage/emulated/0/Download/video.mp4"));
        assertTrue(PlaybackSource.isValidPlayableUrl("content://media/external/video/media/42"));
        assertTrue(PlaybackSource.isValidPlayableUrl("/data/user/0/com.malekhassan.orca/cache/v.mp4"));

        assertFalse(PlaybackSource.isValidPlayableUrl(null));
        assertFalse(PlaybackSource.isValidPlayableUrl(""));
        assertFalse(PlaybackSource.isValidPlayableUrl("   "));
        assertFalse(PlaybackSource.isValidPlayableUrl("null"));
        assertFalse(PlaybackSource.isValidPlayableUrl("javascript:alert(1)"));
        assertFalse(PlaybackSource.isValidPlayableUrl("relative/path.mp4"));
        assertFalse(PlaybackSource.isValidPlayableUrl("https://"));
        assertFalse(PlaybackSource.isValidPlayableUrl("https://example.com/with space.mp4"));
    }

    @Test
    public void resolverFallsBackFromHqPoolToStandardPoolAt360AndPreservesHeaders() throws Exception {
        final List<String> calls = new ArrayList<String>();
        final Map<String, String> requiredHeaders = new LinkedHashMap<String, String>();
        requiredHeaders.put("Referer", "https://stream.example.com/");
        requiredHeaders.put("Cookie", "session=abc");

        VideoStream failingHq = new FakeSourceProvider("hq.example.com") {
            @Override
            public PlaybackSource resolveSource(String videoId, String quality, int timeoutMs) throws IOException {
                calls.add("hq:" + quality);
                throw new IOException("HQ format unavailable");
            }
        };

        VideoStream workingStandard = new FakeSourceProvider("std.example.com") {
            @Override
            public PlaybackSource resolveSource(String videoId, String quality, int timeoutMs) {
                calls.add("std:" + quality);
                return new PlaybackSource(
                        "https://cdn.std.example.com/play.m3u8",
                        PlaybackSource.MIME_HLS,
                        requiredHeaders,
                        getHost(),
                        false,
                        false,
                        Collections.<PlaybackSource.QualityOption>emptyList());
            }
        };

        VideoStream[] winner = new VideoStream[1];
        PlaybackSource result = StreamSourceResolver.resolveFromCandidates(
                Arrays.asList(failingHq),
                Arrays.asList(workingStandard),
                "abc12345678",
                "720",
                5000,
                winner,
                new Manager.InstanceAttemptListener() {
                    @Override
                    public void onInstanceAttempt(VideoStream instance) {
                    }
                });

        assertNotNull(result);
        assertEquals("https://cdn.std.example.com/play.m3u8", result.url);
        assertEquals(requiredHeaders, result.headers);
        assertEquals(workingStandard, winner[0]);
        assertEquals(Arrays.asList("hq:720", "std:360"), calls);
    }

    @Test
    public void resolverSkipsInvalidUrlsAndUsesNextCandidate() throws Exception {
        VideoStream badUrlProvider = new FakeSourceProvider("bad.example.com") {
            @Override
            public PlaybackSource resolveSource(String videoId, String quality, int timeoutMs) {
                return PlaybackSource.fromSingleUrl("null", getHost(), false);
            }
        };
        VideoStream goodProvider = new FakeSourceProvider("good.example.com") {
            @Override
            public PlaybackSource resolveSource(String videoId, String quality, int timeoutMs) {
                return PlaybackSource.fromSingleUrl("https://good.example.com/v.mp4", getHost(), false);
            }
        };

        PlaybackSource result = StreamSourceResolver.resolveFromCandidates(
                Arrays.asList(badUrlProvider, goodProvider),
                null,
                "abc12345678",
                "360",
                5000,
                new VideoStream[1],
                null);

        assertNotNull(result);
        assertEquals("https://good.example.com/v.mp4", result.url);
    }

    @Test
    public void resolverDeduplicatesHostsAcrossPrimaryAndFallbackPools() throws Exception {
        final List<String> attempts = new ArrayList<String>();
        VideoStream sameHostHq = new FakeSourceProvider("dup.example.com") {
            @Override
            public PlaybackSource resolveSource(String videoId, String quality, int timeoutMs) throws IOException {
                attempts.add("primary");
                throw new IOException("fail");
            }
        };
        VideoStream sameHostStd = new FakeSourceProvider("dup.example.com") {
            @Override
            public PlaybackSource resolveSource(String videoId, String quality, int timeoutMs) {
                attempts.add("fallback-dup");
                return PlaybackSource.fromSingleUrl("https://dup.example.com/v.mp4", getHost(), false);
            }
        };
        VideoStream otherHostStd = new FakeSourceProvider("other.example.com") {
            @Override
            public PlaybackSource resolveSource(String videoId, String quality, int timeoutMs) {
                attempts.add("fallback-other");
                return PlaybackSource.fromSingleUrl("https://other.example.com/v.mp4", getHost(), false);
            }
        };

        PlaybackSource result = StreamSourceResolver.resolveFromCandidates(
                Arrays.asList(sameHostHq),
                Arrays.asList(sameHostStd, otherHostStd),
                "abc12345678",
                "1080",
                5000,
                new VideoStream[1],
                null);

        assertNotNull(result);
        assertEquals(Arrays.asList("primary", "fallback-other"), attempts);
    }

    @Test
    public void resolverRethrowsContentUnavailableImmediately() {
        VideoStream unavailable = new FakeSourceProvider("a.example.com") {
            @Override
            public PlaybackSource resolveSource(String videoId, String quality, int timeoutMs) throws IOException {
                throw new ContentUnavailableException("age restricted");
            }
        };
        VideoStream second = new FakeSourceProvider("b.example.com") {
            @Override
            public PlaybackSource resolveSource(String videoId, String quality, int timeoutMs) {
                fail("Should not continue to second candidate after ContentUnavailableException");
                return null;
            }
        };

        try {
            StreamSourceResolver.resolveFromCandidates(
                    Arrays.asList(unavailable, second),
                    null,
                    "abc12345678",
                    "360",
                    5000,
                    new VideoStream[1],
                    null);
            fail("Expected ContentUnavailableException");
        } catch (ContentUnavailableException expected) {
            assertEquals("age restricted", expected.getMessage());
        } catch (IOException unexpected) {
            fail("Unexpected IOException: " + unexpected);
        }
    }

    @Test
    public void errorMapperCoversAllSixFailureStagesAndExtractionClassification() {
        // Ensure all 6 required FailureStage values exist.
        assertEquals(6, FailureStage.values().length);
        assertEquals(FailureStage.DETAILS_LOADING_FAILED, FailureStage.valueOf("DETAILS_LOADING_FAILED"));
        assertEquals(FailureStage.STREAM_EXTRACTION_FAILED, FailureStage.valueOf("STREAM_EXTRACTION_FAILED"));
        assertEquals(FailureStage.INVALID_STREAM_URL, FailureStage.valueOf("INVALID_STREAM_URL"));
        assertEquals(FailureStage.UNSUPPORTED_FORMAT, FailureStage.valueOf("UNSUPPORTED_FORMAT"));
        assertEquals(FailureStage.NETWORK_ERROR, FailureStage.valueOf("NETWORK_ERROR"));
        assertEquals(FailureStage.PLAYER_INITIALIZATION_FAILED, FailureStage.valueOf("PLAYER_INITIALIZATION_FAILED"));

        assertEquals(FailureStage.NETWORK_ERROR,
                PlaybackErrorMapper.stageFor(Category.NETWORK, PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT));
        assertEquals(FailureStage.UNSUPPORTED_FORMAT,
                PlaybackErrorMapper.stageFor(Category.UNSUPPORTED_FORMAT, PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED));
        assertEquals(FailureStage.STREAM_EXTRACTION_FAILED,
                PlaybackErrorMapper.stageFor(Category.EXPIRED_OR_FORBIDDEN, PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS));
        assertEquals(FailureStage.INVALID_STREAM_URL,
                PlaybackErrorMapper.stageFor(Category.UNKNOWN, PlaybackException.ERROR_CODE_IO_INVALID_HTTP_CONTENT_TYPE));
        assertEquals(FailureStage.PLAYER_INITIALIZATION_FAILED,
                PlaybackErrorMapper.stageFor(Category.AUDIO_ERROR, PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED));

        assertTrue(PlaybackErrorMapper.isNetworkThrowable(new SocketTimeoutException("read timed out")));
        assertTrue(PlaybackErrorMapper.isNetworkThrowable(new IOException("wrapped", new UnknownHostException("x"))));
        assertFalse(PlaybackErrorMapper.isNetworkThrowable(new IOException("No format streams")));

        assertEquals(FailureStage.INVALID_STREAM_URL,
                PlaybackErrorMapper.classifyExtractionFailure(new IOException("anything"), true));
        assertEquals(FailureStage.NETWORK_ERROR,
                PlaybackErrorMapper.classifyExtractionFailure(new SocketTimeoutException("timeout"), false));
        assertEquals(FailureStage.STREAM_EXTRACTION_FAILED,
                PlaybackErrorMapper.classifyExtractionFailure(new IOException("No format streams"), false));
    }

    private abstract static class FakeSourceProvider implements VideoStream, SourceProvider {
        private final String host;

        FakeSourceProvider(String host) {
            this.host = host;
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
        public String getVideoUrl(String id, String quality, int timeout) throws IOException {
            PlaybackSource src = resolveSource(id, quality, timeout);
            return src != null ? src.url : null;
        }
    }
}
