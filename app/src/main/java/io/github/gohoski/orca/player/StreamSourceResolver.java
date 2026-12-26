/*
 * ORCA — Android Video Client
 * Copyright © 2026 Malek Hassan Ashour. Licensed under GPL-3.0-only.
 * SPDX-License-Identifier: GPL-3.0-only
 */
package io.github.gohoski.orca.player;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import io.github.gohoski.orca.api.ContentUnavailableException;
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
     * Validates that the returned stream URL is well-formed and playable before returning.
     */
    public static PlaybackSource resolveFromInstance(
            VideoStream instance,
            String videoId,
            String quality,
            int timeoutMs) throws IOException {
        if (instance == null) {
            throw new IOException("No stream instance provided");
        }
        PlaybackSource source;
        if (instance instanceof SourceProvider) {
            source = ((SourceProvider) instance).resolveSource(videoId, quality, timeoutMs);
        } else {
            String url = instance.getVideoUrl(videoId, quality, timeoutMs);
            source = PlaybackSource.fromSingleUrl(url, instance.getHost(), false);
        }
        if (source == null || !PlaybackSource.isValidPlayableUrl(source.url)) {
            throw new IOException("INVALID_STREAM_URL: Invalid stream URL from " + instance.getHost());
        }
        return source;
    }

    /**
     * Attempts to resolve a {@link PlaybackSource} from a primary pool at the requested quality,
     * then falls back to the secondary pool at {@code 360} without repeating hosts.
     */
    public static PlaybackSource resolveFromCandidates(
            List<VideoStream> primaryPool,
            List<VideoStream> fallbackPool,
            String videoId,
            String quality,
            int timeoutMs,
            VideoStream[] successOut,
            Manager.InstanceAttemptListener listener) throws IOException {
        String requestedQuality = (quality != null && quality.length() > 0) ? quality : "360";
        Set<String> attemptedHosts = new HashSet<String>();
        IOException lastError = null;
        boolean sawInvalidUrl = false;

        IOException[] errHolder = new IOException[1];
        boolean[] invalidHolder = new boolean[1];
        PlaybackSource fromPrimary = tryPoolWithErrors(
                primaryPool, videoId, requestedQuality, timeoutMs,
                attemptedHosts, successOut, listener, errHolder, invalidHolder);
        if (fromPrimary != null) {
            return fromPrimary;
        }
        if (errHolder[0] != null) lastError = errHolder[0];
        if (invalidHolder[0]) sawInvalidUrl = true;

        if (fallbackPool != null && !fallbackPool.isEmpty()) {
            String fallbackQuality = "360";
            PlaybackSource fromFallback = tryPoolWithErrors(
                    fallbackPool, videoId, fallbackQuality, timeoutMs,
                    attemptedHosts, successOut, listener, errHolder, invalidHolder);
            if (fromFallback != null) {
                return fromFallback;
            }
            if (errHolder[0] != null) lastError = errHolder[0];
            if (invalidHolder[0]) sawInvalidUrl = true;
        }

        if (lastError != null) {
            throw lastError;
        }
        if (sawInvalidUrl) {
            throw new IOException("INVALID_STREAM_URL: No valid playable stream URL returned");
        }
        return null;
    }

    private static PlaybackSource tryPoolWithErrors(
            List<VideoStream> pool,
            String videoId,
            String quality,
            int timeoutMs,
            Set<String> attemptedHosts,
            VideoStream[] successOut,
            Manager.InstanceAttemptListener listener,
            IOException[] lastErrorOut,
            boolean[] invalidUrlOut) throws IOException {
        if (pool == null) return null;
        for (int i = 0; i < pool.size(); i++) {
            VideoStream candidate = pool.get(i);
            if (candidate == null) continue;
            String hostKey = candidate.getHost();
            if (hostKey != null && hostKey.length() > 0 && !attemptedHosts.add(hostKey)) {
                continue;
            }
            if (listener != null) {
                listener.onInstanceAttempt(candidate);
            }
            try {
                PlaybackSource source = resolveFromInstance(candidate, videoId, quality, timeoutMs);
                if (source != null && PlaybackSource.isValidPlayableUrl(source.url)) {
                    if (successOut != null && successOut.length > 0) {
                        successOut[0] = candidate;
                    }
                    return source;
                }
                invalidUrlOut[0] = true;
            } catch (ContentUnavailableException cue) {
                throw cue;
            } catch (FileNotFoundException fnf) {
                throw fnf;
            } catch (IOException e) {
                if (e.getMessage() != null && e.getMessage().startsWith("INVALID_STREAM_URL:")) {
                    invalidUrlOut[0] = true;
                }
                lastErrorOut[0] = e;
            } catch (Exception e) {
                lastErrorOut[0] = new IOException(e.getMessage(), e);
            }
        }
        return null;
    }

    /**
     * Attempts to resolve a {@link PlaybackSource} across ORCA's active video instances,
     * falling back from HQ instances to standard instances at 360p while preserving headers.
     */
    public static PlaybackSource resolveWithFallback(
            String videoId,
            String quality,
            int timeoutMs,
            VideoStream[] successOut,
            Manager.InstanceAttemptListener listener) throws IOException {
        Manager manager = Manager.getInstance();
        String requestedQuality = (quality != null && quality.length() > 0) ? quality : "360";
        List<VideoStream> primaryPool = "360".equals(requestedQuality)
                ? manager.getVideoInstances()
                : manager.getHqInstances();
        List<VideoStream> fallbackPool = "360".equals(requestedQuality)
                ? null
                : manager.getVideoInstances();

        PlaybackSource resolved = resolveFromCandidates(
                primaryPool, fallbackPool, videoId, requestedQuality, timeoutMs, successOut, listener);
        if (resolved != null) {
            return resolved;
        }
        // Final fallback via existing Manager path (handles conversion/other pools).
        String url = manager.getVideoUrl(videoId, requestedQuality, timeoutMs, successOut, listener);
        if (!PlaybackSource.isValidPlayableUrl(url)) {
            throw new IOException("INVALID_STREAM_URL: Invalid fallback URL from Manager");
        }
        String host = (successOut != null && successOut.length > 0 && successOut[0] != null)
                ? successOut[0].getHost() : "";
        return PlaybackSource.fromSingleUrl(url, host, false);
    }
}
