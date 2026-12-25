/*
 * ORCA — Android Video Client
 * Copyright © 2026 Malek Hassan Ashour. Licensed under GPL-3.0-only.
 * SPDX-License-Identifier: GPL-3.0-only
 */
package io.github.gohoski.orca.player;

import java.io.IOException;
import java.util.List;

import io.github.gohoski.orca.api.Manager;
import io.github.gohoski.orca.api.SourceProvider;
import io.github.gohoski.orca.api.VideoStream;

/**
 * Resolves a rich {@link PlaybackSource} from existing ORCA video providers without replacing
 * the repository's extraction architecture or breaking legacy {@link VideoStream#getVideoUrl} callers.
 */
public final class StreamSourceResolver {
    private StreamSourceResolver() {
    }

    /**
     * Resolves a single specific provider instance into a {@link PlaybackSource}.
     */
    public static PlaybackSource resolveFromInstance(
            VideoStream instance,
            String videoId,
            String quality,
            int timeoutMs) throws IOException {
        if (instance == null) {
            throw new IOException("No stream instance provided");
        }
        if (instance instanceof SourceProvider) {
            return ((SourceProvider) instance).resolveSource(videoId, quality, timeoutMs);
        }
        String url = instance.getVideoUrl(videoId, quality, timeoutMs);
        return PlaybackSource.fromSingleUrl(url, instance.getHost(), false);
    }

    /**
     * Attempts to resolve a {@link PlaybackSource} across ORCA's active video instances,
     * keeping the existing Manager failover semantics intact.
     */
    public static PlaybackSource resolveWithFallback(
            String videoId,
            String quality,
            int timeoutMs,
            VideoStream[] successOut,
            Manager.InstanceAttemptListener listener) throws IOException {
        Manager manager = Manager.getInstance();
        List<VideoStream> candidates = "360".equals(quality)
                ? manager.getVideoInstances()
                : manager.getHqInstances();
        IOException lastError = null;
        for (int i = 0; i < candidates.size(); i++) {
            VideoStream candidate = candidates.get(i);
            if (candidate == null) continue;
            if (listener != null) {
                listener.onInstanceAttempt(candidate);
            }
            try {
                PlaybackSource source = resolveFromInstance(candidate, videoId, quality, timeoutMs);
                if (source != null && source.url.length() > 0) {
                    if (successOut != null && successOut.length > 0) {
                        successOut[0] = candidate;
                    }
                    return source;
                }
            } catch (java.io.FileNotFoundException fnf) {
                throw fnf;
            } catch (IOException e) {
                lastError = e;
            } catch (Exception e) {
                lastError = new IOException(e.getMessage(), e);
            }
        }
        if (lastError != null) {
            throw lastError;
        }
        // Final fallback via existing Manager path (handles conversion/other pools).
        String url = manager.getVideoUrl(videoId, quality, timeoutMs, successOut, listener);
        String host = (successOut != null && successOut.length > 0 && successOut[0] != null)
                ? successOut[0].getHost() : "";
        return PlaybackSource.fromSingleUrl(url, host, false);
    }
}
