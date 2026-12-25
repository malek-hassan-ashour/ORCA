/*
 * ORCA — Android Video Client
 * Copyright © 2026 Malek Hassan Ashour. Licensed under GPL-3.0-only.
 * SPDX-License-Identifier: GPL-3.0-only
 */
package io.github.gohoski.orca.player;

import androidx.media3.common.util.UnstableApi;
import androidx.media3.ui.AspectRatioFrameLayout;

import io.github.gohoski.orca.R;

/**
 * Resize modes supported by ORCA's internal Media3 player overlay.
 */
public enum PlaybackResizeMode {
    FIT(0, R.string.player_resize_fit),
    FILL(1, R.string.player_resize_fill),
    ZOOM(2, R.string.player_resize_zoom);

    public final int id;
    public final int labelResId;

    PlaybackResizeMode(int id, int labelResId) {
        this.id = id;
        this.labelResId = labelResId;
    }

    @UnstableApi
    public int toMedia3ResizeMode() {
        switch (this) {
            case FILL:
                return AspectRatioFrameLayout.RESIZE_MODE_FILL;
            case ZOOM:
                return AspectRatioFrameLayout.RESIZE_MODE_ZOOM;
            case FIT:
            default:
                return AspectRatioFrameLayout.RESIZE_MODE_FIT;
        }
    }

    public PlaybackResizeMode next() {
        switch (this) {
            case FIT:
                return FILL;
            case FILL:
                return ZOOM;
            case ZOOM:
            default:
                return FIT;
        }
    }

    public static PlaybackResizeMode fromId(int id) {
        for (PlaybackResizeMode mode : values()) {
            if (mode.id == id) return mode;
        }
        return FIT;
    }
}
