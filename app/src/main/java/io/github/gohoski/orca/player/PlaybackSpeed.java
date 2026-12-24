/*
 * ORCA — Android Video Client
 * Copyright © 2026 Malek Hassan Ashour. Licensed under GPL-3.0-only.
 * SPDX-License-Identifier: GPL-3.0-only
 */
package io.github.gohoski.orca.player;

import java.util.Locale;

/**
 * Defines supported playback speed presets and validation helpers for ORCA's video player.
 */
public final class PlaybackSpeed {
    public static final float DEFAULT_SPEED = 1.0f;
    public static final float[] SUPPORTED_SPEEDS = new float[] {
            0.25f, 0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f, 2.5f, 3.0f
    };

    private PlaybackSpeed() {
    }

    /**
     * Clamps any requested speed to the valid [0.25, 3.0] range, defaulting to 1.0 on NaN/Infinity.
     */
    public static float clamp(float speed) {
        if (Float.isNaN(speed) || Float.isInfinite(speed)) {
            return DEFAULT_SPEED;
        }
        return Math.max(SUPPORTED_SPEEDS[0], Math.min(SUPPORTED_SPEEDS[SUPPORTED_SPEEDS.length - 1], speed));
    }

    /**
     * Returns true when the speed value matches one of ORCA's exact presets.
     */
    public static boolean isPreset(float speed) {
        return indexOf(speed) >= 0;
    }

    /**
     * Returns the index of the closest preset speed in {@link #SUPPORTED_SPEEDS}.
     */
    public static int indexOf(float speed) {
        float clamped = clamp(speed);
        for (int i = 0; i < SUPPORTED_SPEEDS.length; i++) {
            if (Math.abs(SUPPORTED_SPEEDS[i] - clamped) < 0.001f) {
                return i;
            }
        }
        return -1;
    }

    public static int closestPresetIndex(float speed) {
        float clamped = clamp(speed);
        int bestIdx = 3; // 1.0x default
        float bestDiff = Float.MAX_VALUE;
        for (int i = 0; i < SUPPORTED_SPEEDS.length; i++) {
            float diff = Math.abs(SUPPORTED_SPEEDS[i] - clamped);
            if (diff < bestDiff) {
                bestDiff = diff;
                bestIdx = i;
            }
        }
        return bestIdx;
    }

    /**
     * Formats speed as a compact human label such as "1.0x", "0.75x", or "2.5x".
     */
    public static String formatLabel(float speed) {
        float clamped = clamp(speed);
        if (Math.abs(clamped - Math.round(clamped)) < 0.001f) {
            return String.format(Locale.US, "%.1fx", clamped);
        }
        if (Math.abs((clamped * 10f) - Math.round(clamped * 10f)) < 0.001f) {
            return String.format(Locale.US, "%.1fx", clamped);
        }
        return String.format(Locale.US, "%.2fx", clamped);
    }

    public static String[] getDisplayLabels() {
        String[] labels = new String[SUPPORTED_SPEEDS.length];
        for (int i = 0; i < SUPPORTED_SPEEDS.length; i++) {
            labels[i] = formatLabel(SUPPORTED_SPEEDS[i]);
        }
        return labels;
    }
}
