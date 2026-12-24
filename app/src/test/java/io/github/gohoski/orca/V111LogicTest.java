/*
 * ORCA — Android Video Client
 * Copyright © 2026 Malek Hassan Ashour. Licensed under GPL-3.0-only.
 * SPDX-License-Identifier: GPL-3.0-only
 */
package io.github.gohoski.orca;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.List;

import io.github.gohoski.orca.data.DownloadRecord;
import io.github.gohoski.orca.data.VideoInfo;
import io.github.gohoski.orca.discovery.FeedPaginator;
import io.github.gohoski.orca.player.PlaybackSpeed;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Pure JVM unit tests for ORCA v1.1.1 logic:
 * PlaybackSpeed presets/clamping/formatting, FeedPaginator deduplication & end-of-feed,
 * and DownloadRecord state partitioning & action availability.
 */
public class V111LogicTest {

    private static VideoInfo video(String id) {
        return new VideoInfo(id, "Title " + id, "", "Chan", "", "UC" + id, "2:00", 100L, new Date(1000L));
    }

    @Test
    public void playbackSpeed_clampsFormatsAndFindsClosestPreset() {
        assertEquals(1.0f, PlaybackSpeed.clamp(Float.NaN), 0.0001f);
        assertEquals(1.0f, PlaybackSpeed.clamp(Float.POSITIVE_INFINITY), 0.0001f);
        assertEquals(0.25f, PlaybackSpeed.clamp(0.05f), 0.0001f);
        assertEquals(3.0f, PlaybackSpeed.clamp(10.0f), 0.0001f);

        assertEquals("0.25x", PlaybackSpeed.formatLabel(0.25f));
        assertEquals("1.0x", PlaybackSpeed.formatLabel(1.0f));
        assertEquals("1.5x", PlaybackSpeed.formatLabel(1.5f));
        assertEquals("2.5x", PlaybackSpeed.formatLabel(2.5f));
        assertEquals("3.0x", PlaybackSpeed.formatLabel(3.0f));

        assertTrue(PlaybackSpeed.isPreset(1.25f));
        assertFalse(PlaybackSpeed.isPreset(1.33f));
        assertEquals(3, PlaybackSpeed.closestPresetIndex(1.05f));
        assertEquals(PlaybackSpeed.SUPPORTED_SPEEDS.length, PlaybackSpeed.getDisplayLabels().length);
    }

    @Test
    public void feedPaginator_deduplicatesAndDetectsEndOfFeed() {
        FeedPaginator paginator = new FeedPaginator();
        assertTrue(paginator.hasMore());

        int added1 = paginator.appendPage(Arrays.asList(video("a"), video("b"), video("a")), 1, "tok2", true);
        assertEquals(2, added1);
        assertEquals(2, paginator.getItems().size());
        assertEquals(1, paginator.getCurrentPage());
        assertEquals("tok2", paginator.getNextPageToken());
        assertTrue(paginator.hasMore());

        assertTrue(paginator.shouldLoadMore(0, 2, 2, 3));
        paginator.setLoading(true);
        assertFalse(paginator.shouldLoadMore(0, 2, 2, 3));

        // Duplicate-only page ends feed honestly instead of looping
        int added2 = paginator.appendPage(Arrays.asList(video("a"), video("b")), 2, "tok3", true);
        assertEquals(0, added2);
        assertFalse(paginator.hasMore());
        assertFalse(paginator.isLoading());

        paginator.reset();
        assertEquals(0, paginator.getItems().size());
        assertEquals(0, paginator.getCurrentPage());
        assertTrue(paginator.hasMore());

        int addedEmpty = paginator.appendPage(Collections.<VideoInfo>emptyList(), 1, "", false);
        assertEquals(0, addedEmpty);
        assertFalse(paginator.hasMore());
    }

    @Test
    public void downloadRecord_sectionsActionsAndProgressAreConsistent() {
        DownloadRecord queued = makeRecord("1", DownloadRecord.STATE_QUEUED, 0L, -1L);
        assertTrue(queued.isInProgressSection());
        assertFalse(queued.isFailedOrWaitingSection());
        assertFalse(queued.isCompleted());
        assertTrue(queued.canPause());
        assertTrue(queued.canCancel());
        assertFalse(queued.canResume());
        assertFalse(queued.canRetry());
        assertEquals(-1, queued.getProgressPercent());

        DownloadRecord downloading = makeRecord("2", DownloadRecord.STATE_DOWNLOADING, 500L, 1000L);
        assertTrue(downloading.isInProgressSection());
        assertEquals(50, downloading.getProgressPercent());
        assertTrue(downloading.canPause());
        assertTrue(downloading.canCancel());

        DownloadRecord paused = makeRecord("3", DownloadRecord.STATE_PAUSED, 750L, 1000L);
        assertTrue(paused.isInProgressSection());
        assertEquals(75, paused.getProgressPercent());
        assertTrue(paused.canResume());
        assertTrue(paused.canCancel());
        assertFalse(paused.canPause());

        DownloadRecord failed = makeRecord("4", DownloadRecord.STATE_FAILED, 200L, 1000L);
        assertTrue(failed.isFailedOrWaitingSection());
        assertFalse(failed.isInProgressSection());
        assertTrue(failed.canRetry());
        assertFalse(failed.canCancel());

        DownloadRecord cancelled = makeRecord("5", DownloadRecord.STATE_CANCELLED, 0L, 1000L);
        assertTrue(cancelled.isFailedOrWaitingSection());
        assertTrue(cancelled.canRetry());

        DownloadRecord completed = makeRecord("6", DownloadRecord.STATE_COMPLETED, 1000L, 1000L);
        assertTrue(completed.isCompleted());
        assertFalse(completed.isInProgressSection());
        assertFalse(completed.isFailedOrWaitingSection());
        assertEquals(100, completed.getProgressPercent());
        assertFalse(completed.canPause());
        assertFalse(completed.canRetry());

        // Partitioning disjointness check
        List<DownloadRecord> all = Arrays.asList(queued, downloading, paused, failed, cancelled, completed);
        for (int i = 0; i < all.size(); i++) {
            DownloadRecord r = all.get(i);
            int buckets = (r.isInProgressSection() ? 1 : 0)
                    + (r.isFailedOrWaitingSection() ? 1 : 0)
                    + (r.isCompleted() ? 1 : 0);
            assertEquals(1, buckets);
        }
    }

    private static DownloadRecord makeRecord(String id, String state, long bytes, long total) {
        return new DownloadRecord(
                id, "vid" + id, "Title " + id, "", "1:00", "360",
                "host", "https://host/v.mp4", "", "",
                DownloadRecord.STORAGE_INTERNAL_APP, state, bytes, total, "", 1L, 1L);
    }
}
