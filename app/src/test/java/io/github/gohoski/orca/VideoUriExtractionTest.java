package io.github.gohoski.orca;

import android.net.Uri;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

/**
 * Verifies VideoActivity extracts clean video IDs from watch, youtu.be, shorts, live, and embed URIs.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class VideoUriExtractionTest {

    @Test
    public void extractsVideoIdsAcrossSupportedUriFormats() {
        assertEquals("dQw4w9WgXcQ", VideoActivity.extractVideoIdFromUri(
                Uri.parse("https://www.youtube.com/watch?v=dQw4w9WgXcQ&t=10s")));
        assertEquals("shortId1234", VideoActivity.extractVideoIdFromUri(
                Uri.parse("https://youtube.com/shorts/shortId1234?feature=share")));
        assertEquals("liveId56789", VideoActivity.extractVideoIdFromUri(
                Uri.parse("https://m.youtube.com/live/liveId56789")));
        assertEquals("embedId0001", VideoActivity.extractVideoIdFromUri(
                Uri.parse("https://www.youtube-nocookie.com/embed/embedId0001")));
        assertEquals("youtuBeId99", VideoActivity.extractVideoIdFromUri(
                Uri.parse("https://youtu.be/youtuBeId99")));
        assertNull(VideoActivity.extractVideoIdFromUri(null));
        assertNull(VideoActivity.extractVideoIdFromUri(Uri.parse("https://www.youtube.com/watch")));
    }
}
