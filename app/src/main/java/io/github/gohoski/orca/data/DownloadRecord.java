/*
 * ORCA — Android Video Client
 * Copyright © 2026 Malek Hassan Ashour. Licensed under GPL-3.0-only.
 * SPDX-License-Identifier: GPL-3.0-only
 */
package io.github.gohoski.orca.data;

/**
 * Persistent record for a background video download managed by ORCA DownloadService.
 */
public class DownloadRecord {
    public static final String STATE_QUEUED = "QUEUED";
    public static final String STATE_DOWNLOADING = "DOWNLOADING";
    public static final String STATE_PAUSED = "PAUSED";
    public static final String STATE_COMPLETED = "COMPLETED";
    public static final String STATE_FAILED = "FAILED";
    public static final String STATE_CANCELLED = "CANCELLED";

    public static final String STORAGE_INTERNAL_APP = "internal_app";
    public static final String STORAGE_SHARED_MEDIASTORE = "shared_mediastore";

    public final String downloadId;
    public final String videoId;
    public final String title;
    public final String thumbnail;
    public final String duration;
    public final String quality;
    public final String sourceHost;
    public final String sourceUrl;
    public final String filePath;
    public final String mediaStoreUri;
    public final String storageKind;
    public final String state;
    public final long bytesDownloaded;
    public final long totalBytes;
    public final String errorMessage;
    public final long createdAt;
    public final long updatedAt;

    public DownloadRecord(
            String downloadId,
            String videoId,
            String title,
            String thumbnail,
            String duration,
            String quality,
            String sourceHost,
            String sourceUrl,
            String filePath,
            String mediaStoreUri,
            String storageKind,
            String state,
            long bytesDownloaded,
            long totalBytes,
            String errorMessage,
            long createdAt,
            long updatedAt) {
        this.downloadId = downloadId != null ? downloadId : "";
        this.videoId = videoId != null ? videoId : "";
        this.title = title != null ? title : "";
        this.thumbnail = thumbnail != null ? thumbnail : "";
        this.duration = duration != null ? duration : "";
        this.quality = quality != null ? quality : "";
        this.sourceHost = sourceHost != null ? sourceHost : "";
        this.sourceUrl = sourceUrl != null ? sourceUrl : "";
        this.filePath = filePath != null ? filePath : "";
        this.mediaStoreUri = mediaStoreUri != null ? mediaStoreUri : "";
        this.storageKind = storageKind != null && storageKind.length() > 0
                ? storageKind : STORAGE_INTERNAL_APP;
        this.state = isValidState(state) ? state : STATE_QUEUED;
        this.bytesDownloaded = Math.max(0L, bytesDownloaded);
        this.totalBytes = totalBytes;
        this.errorMessage = errorMessage != null ? errorMessage : "";
        this.createdAt = createdAt;
        this.updatedAt = updatedAt;
    }

    public static boolean isValidState(String state) {
        return STATE_QUEUED.equals(state)
                || STATE_DOWNLOADING.equals(state)
                || STATE_PAUSED.equals(state)
                || STATE_COMPLETED.equals(state)
                || STATE_FAILED.equals(state)
                || STATE_CANCELLED.equals(state);
    }

    public boolean isInProgressSection() {
        return STATE_DOWNLOADING.equals(state)
                || STATE_QUEUED.equals(state)
                || STATE_PAUSED.equals(state);
    }

    public boolean isFailedOrWaitingSection() {
        return STATE_FAILED.equals(state) || STATE_CANCELLED.equals(state);
    }

    public boolean isCompleted() {
        return STATE_COMPLETED.equals(state);
    }

    public boolean isSharedStorage() {
        return STORAGE_SHARED_MEDIASTORE.equals(storageKind);
    }

    public int getProgressPercent() {
        if (STATE_COMPLETED.equals(state)) return 100;
        if (totalBytes <= 0L) return -1;
        long pct = (bytesDownloaded * 100L) / totalBytes;
        return (int) Math.max(0L, Math.min(100L, pct));
    }

    public boolean canPause() {
        return STATE_DOWNLOADING.equals(state) || STATE_QUEUED.equals(state);
    }

    public boolean canResume() {
        return STATE_PAUSED.equals(state);
    }

    public boolean canRetry() {
        return STATE_FAILED.equals(state) || STATE_CANCELLED.equals(state);
    }

    public boolean canCancel() {
        return STATE_QUEUED.equals(state) || STATE_DOWNLOADING.equals(state) || STATE_PAUSED.equals(state);
    }

    public DownloadRecord withState(String newState, String newError, long now) {
        return new DownloadRecord(
                downloadId, videoId, title, thumbnail, duration, quality,
                sourceHost, sourceUrl, filePath, mediaStoreUri, storageKind,
                newState, bytesDownloaded, totalBytes, newError, createdAt, now);
    }
}
