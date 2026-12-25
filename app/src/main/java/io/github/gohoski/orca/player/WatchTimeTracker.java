/*
 * ORCA — Android Video Client
 * Copyright © 2026 Malek Hassan Ashour. Licensed under GPL-3.0-only.
 * SPDX-License-Identifier: GPL-3.0-only
 */
package io.github.gohoski.orca.player;

/**
 * Tracks real, active video playback time while strictly excluding buffering and paused intervals.
 * Prevents duplicate VIDEO_OPENED, VIDEO_COMPLETED, and VIDEO_SKIPPED Intelligence events.
 */
public final class WatchTimeTracker {
    private boolean activelyPlaying = false;
    private long lastTickMs = 0L;
    private long activeWatchedMs = 0L;
    private boolean openedFired = false;
    private boolean completedFired = false;
    private boolean skippedFired = false;
    private int lastMilestoneBucket = 0;

    public void reset() {
        activelyPlaying = false;
        lastTickMs = 0L;
        activeWatchedMs = 0L;
        openedFired = false;
        completedFired = false;
        skippedFired = false;
        lastMilestoneBucket = 0;
    }

    /**
     * Updates active playing state using a monotonic timestamp (e.g. SystemClock.elapsedRealtime()).
     * Buffering, paused, idle, and ended states must pass {@code false}.
     *
     * @return true only on the very first transition into active playback for this session.
     */
    public boolean updatePlayingState(boolean isActivelyPlaying, long nowMs) {
        if (activelyPlaying && lastTickMs > 0L && nowMs > lastTickMs) {
            activeWatchedMs += (nowMs - lastTickMs);
        }
        activelyPlaying = isActivelyPlaying;
        lastTickMs = isActivelyPlaying ? nowMs : 0L;
        if (isActivelyPlaying && !openedFired) {
            openedFired = true;
            return true;
        }
        return false;
    }

    /**
     * Advances accrued active watch time without changing play/pause state.
     */
    public long getActiveWatchedMs(long nowMs) {
        if (activelyPlaying && lastTickMs > 0L && nowMs > lastTickMs) {
            activeWatchedMs += (nowMs - lastTickMs);
            lastTickMs = nowMs;
        }
        return activeWatchedMs;
    }

    public long getActiveWatchedSec(long nowMs) {
        return Math.max(0L, getActiveWatchedMs(nowMs) / 1000L);
    }

    public boolean isOpenedFired() {
        return openedFired;
    }

    /**
     * Returns the newly reached progress milestone bucket (30 or 80), or 0 if no new milestone.
     * Prevents repeated milestone dispatches inside the same session.
     */
    public int consumeMilestoneBucket(long positionMs, long durationMs) {
        if (durationMs <= 0L || positionMs <= 0L) return 0;
        float pct = Math.min(100f, (positionMs * 100f) / durationMs);
        int bucket = 0;
        if (pct >= 80f) {
            bucket = 80;
        } else if (pct >= 30f) {
            bucket = 30;
        }
        if (bucket > lastMilestoneBucket) {
            lastMilestoneBucket = bucket;
            return bucket;
        }
        return 0;
    }

    public boolean consumeCompleted() {
        if (completedFired) return false;
        completedFired = true;
        return true;
    }

    public boolean consumeSkipped(long positionMs, long durationMs, long nowMs) {
        if (skippedFired || completedFired || !openedFired) return false;
        if (durationMs <= 0L) return false;
        long watchedSec = getActiveWatchedSec(nowMs);
        float pct = Math.min(100f, (Math.max(0L, positionMs) * 100f) / durationMs);
        if (watchedSec < 30L && pct < 30f) {
            skippedFired = true;
            return true;
        }
        return false;
    }
}
