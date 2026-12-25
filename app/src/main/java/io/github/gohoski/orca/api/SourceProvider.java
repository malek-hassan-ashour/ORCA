/*
 * ORCA — Android Video Client
 * Copyright © 2026 Malek Hassan Ashour. Licensed under GPL-3.0-only.
 * SPDX-License-Identifier: GPL-3.0-only
 */
package io.github.gohoski.orca.api;

import java.io.IOException;

import io.github.gohoski.orca.player.PlaybackSource;

/**
 * Optional capability interface for providers capable of returning rich
 * {@link PlaybackSource} descriptors (real quality options, HLS/DASH manifests).
 * Preserves {@link VideoStream#getVideoUrl(String, String, int)} untouched.
 */
public interface SourceProvider {
    PlaybackSource resolveSource(String id, String quality, int timeout) throws IOException;
}
