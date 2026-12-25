/*
 * ORCA — Android Video Client
 * Copyright © 2026 Malek Hassan Ashour. Licensed under GPL-3.0-only.
 * SPDX-License-Identifier: GPL-3.0-only
 */
package io.github.gohoski.orca.player;

import androidx.media3.common.C;
import androidx.media3.common.Format;
import androidx.media3.common.Player;
import androidx.media3.common.TrackGroup;
import androidx.media3.common.TrackSelectionOverride;
import androidx.media3.common.TrackSelectionParameters;
import androidx.media3.common.Tracks;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Inspects real Media3 {@link Tracks} to expose selectable video qualities, audio tracks,
 * and subtitle tracks without ever fabricating fake options.
 */
public final class TrackSelectionHelper {
    public static final class QualityItem {
        public final String label;
        public final int height;
        public final int groupIndex;
        public final int trackIndex;
        public final boolean isAuto;
        public final boolean isSelected;
        public final PlaybackSource.QualityOption sourceOption;

        public QualityItem(
                String label,
                int height,
                int groupIndex,
                int trackIndex,
                boolean isAuto,
                boolean isSelected,
                PlaybackSource.QualityOption sourceOption) {
            this.label = label != null ? label : "";
            this.height = Math.max(0, height);
            this.groupIndex = groupIndex;
            this.trackIndex = trackIndex;
            this.isAuto = isAuto;
            this.isSelected = isSelected;
            this.sourceOption = sourceOption;
        }
    }

    public static final class TrackOption {
        public final String label;
        public final String language;
        public final int groupIndex;
        public final int trackIndex;
        public final boolean isOff;
        public final boolean isSelected;

        public TrackOption(
                String label,
                String language,
                int groupIndex,
                int trackIndex,
                boolean isOff,
                boolean isSelected) {
            this.label = label != null ? label : "";
            this.language = language != null ? language : "";
            this.groupIndex = groupIndex;
            this.trackIndex = trackIndex;
            this.isOff = isOff;
            this.isSelected = isSelected;
        }
    }

    private TrackSelectionHelper() {
    }

    /**
     * Pure deduplication and descending-height sorting helper for real video qualities.
     * Keeps the Auto entry first if requested.
     */
    public static List<QualityItem> dedupeAndSortQualities(List<QualityItem> rawItems, String autoLabel) {
        Map<Integer, QualityItem> byHeight = new LinkedHashMap<Integer, QualityItem>();
        if (rawItems != null) {
            for (int i = 0; i < rawItems.size(); i++) {
                QualityItem item = rawItems.get(i);
                if (item == null || item.isAuto || item.height <= 0) continue;
                QualityItem existing = byHeight.get(item.height);
                if (existing == null || (item.isSelected && !existing.isSelected)) {
                    byHeight.put(item.height, item);
                }
            }
        }
        List<QualityItem> sorted = new ArrayList<QualityItem>(byHeight.values());
        Collections.sort(sorted, new Comparator<QualityItem>() {
            @Override
            public int compare(QualityItem a, QualityItem b) {
                return Integer.compare(b.height, a.height);
            }
        });
        List<QualityItem> result = new ArrayList<QualityItem>();
        if (autoLabel != null && autoLabel.length() > 0 && !sorted.isEmpty()) {
            boolean anyExplicitSelected = false;
            for (int i = 0; i < sorted.size(); i++) {
                if (sorted.get(i).isSelected) {
                    anyExplicitSelected = true;
                    break;
                }
            }
            result.add(new QualityItem(autoLabel, 0, -1, -1, true, !anyExplicitSelected, null));
        }
        result.addAll(sorted);
        return result;
    }

    public static List<QualityItem> extractVideoQualities(Tracks tracks, String autoLabel) {
        if (tracks == null) return Collections.emptyList();
        List<QualityItem> raw = new ArrayList<QualityItem>();
        List<Tracks.Group> groups = tracks.getGroups();
        for (int g = 0; g < groups.size(); g++) {
            Tracks.Group group = groups.get(g);
            if (group.getType() != C.TRACK_TYPE_VIDEO) continue;
            for (int t = 0; t < group.length; t++) {
                if (!group.isTrackSupported(t)) continue;
                Format fmt = group.getTrackFormat(t);
                if (fmt.height <= 0) continue;
                String label = fmt.height + "p";
                raw.add(new QualityItem(
                        label,
                        fmt.height,
                        g,
                        t,
                        false,
                        group.isTrackSelected(t),
                        null));
            }
        }
        if (raw.isEmpty()) return Collections.emptyList();
        return dedupeAndSortQualities(raw, autoLabel);
    }

    public static List<TrackOption> extractAudioTracks(Tracks tracks) {
        if (tracks == null) return Collections.emptyList();
        List<TrackOption> out = new ArrayList<TrackOption>();
        List<Tracks.Group> groups = tracks.getGroups();
        int idx = 1;
        for (int g = 0; g < groups.size(); g++) {
            Tracks.Group group = groups.get(g);
            if (group.getType() != C.TRACK_TYPE_AUDIO) continue;
            for (int t = 0; t < group.length; t++) {
                if (!group.isTrackSupported(t)) continue;
                Format fmt = group.getTrackFormat(t);
                String label = buildTrackLabel(fmt, "Audio " + idx);
                out.add(new TrackOption(
                        label,
                        fmt.language != null ? fmt.language : "",
                        g,
                        t,
                        false,
                        group.isTrackSelected(t)));
                idx++;
            }
        }
        return out;
    }

    public static List<TrackOption> extractSubtitleTracks(Tracks tracks, String offLabel) {
        if (tracks == null) return Collections.emptyList();
        List<TrackOption> items = new ArrayList<TrackOption>();
        boolean anySelected = false;
        List<Tracks.Group> groups = tracks.getGroups();
        int idx = 1;
        for (int g = 0; g < groups.size(); g++) {
            Tracks.Group group = groups.get(g);
            if (group.getType() != C.TRACK_TYPE_TEXT) continue;
            for (int t = 0; t < group.length; t++) {
                if (!group.isTrackSupported(t)) continue;
                Format fmt = group.getTrackFormat(t);
                String label = buildTrackLabel(fmt, "Subtitle " + idx);
                boolean selected = group.isTrackSelected(t);
                if (selected) anySelected = true;
                items.add(new TrackOption(
                        label,
                        fmt.language != null ? fmt.language : "",
                        g,
                        t,
                        false,
                        selected));
                idx++;
            }
        }
        if (items.isEmpty()) return Collections.emptyList();
        List<TrackOption> result = new ArrayList<TrackOption>();
        result.add(new TrackOption(offLabel != null ? offLabel : "Off", "", -1, -1, true, !anySelected));
        result.addAll(items);
        return result;
    }

    public static void applyAutoVideo(Player player) {
        if (player == null) return;
        TrackSelectionParameters params = player.getTrackSelectionParameters()
                .buildUpon()
                .clearOverridesOfType(C.TRACK_TYPE_VIDEO)
                .setMaxVideoSize(Integer.MAX_VALUE, Integer.MAX_VALUE)
                .build();
        player.setTrackSelectionParameters(params);
    }

    public static void applyVideoTrack(Player player, Tracks tracks, QualityItem item) {
        if (player == null || tracks == null || item == null) return;
        if (item.isAuto) {
            applyAutoVideo(player);
            return;
        }
        List<Tracks.Group> groups = tracks.getGroups();
        if (item.groupIndex < 0 || item.groupIndex >= groups.size()) return;
        TrackGroup mediaGroup = groups.get(item.groupIndex).getMediaTrackGroup();
        TrackSelectionParameters params = player.getTrackSelectionParameters()
                .buildUpon()
                .clearOverridesOfType(C.TRACK_TYPE_VIDEO)
                .setOverrideForType(new TrackSelectionOverride(mediaGroup, item.trackIndex))
                .build();
        player.setTrackSelectionParameters(params);
    }

    public static void applyAudioTrack(Player player, Tracks tracks, TrackOption option) {
        if (player == null || tracks == null || option == null) return;
        List<Tracks.Group> groups = tracks.getGroups();
        if (option.groupIndex < 0 || option.groupIndex >= groups.size()) return;
        TrackGroup mediaGroup = groups.get(option.groupIndex).getMediaTrackGroup();
        TrackSelectionParameters params = player.getTrackSelectionParameters()
                .buildUpon()
                .clearOverridesOfType(C.TRACK_TYPE_AUDIO)
                .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, false)
                .setOverrideForType(new TrackSelectionOverride(mediaGroup, option.trackIndex))
                .build();
        player.setTrackSelectionParameters(params);
    }

    public static void applySubtitleTrack(Player player, Tracks tracks, TrackOption option) {
        if (player == null || option == null) return;
        if (option.isOff) {
            TrackSelectionParameters params = player.getTrackSelectionParameters()
                    .buildUpon()
                    .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                    .build();
            player.setTrackSelectionParameters(params);
            return;
        }
        if (tracks == null) return;
        List<Tracks.Group> groups = tracks.getGroups();
        if (option.groupIndex < 0 || option.groupIndex >= groups.size()) return;
        TrackGroup mediaGroup = groups.get(option.groupIndex).getMediaTrackGroup();
        TrackSelectionParameters params = player.getTrackSelectionParameters()
                .buildUpon()
                .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                .setOverrideForType(new TrackSelectionOverride(mediaGroup, option.trackIndex))
                .build();
        player.setTrackSelectionParameters(params);
    }

    private static String buildTrackLabel(Format fmt, String fallback) {
        if (fmt == null) return fallback;
        if (fmt.label != null && fmt.label.trim().length() > 0) {
            return fmt.label.trim();
        }
        if (fmt.language != null && fmt.language.trim().length() > 0 && !"und".equalsIgnoreCase(fmt.language.trim())) {
            try {
                Locale loc = Locale.forLanguageTag(fmt.language.trim());
                String display = loc.getDisplayLanguage(Locale.getDefault());
                if (display != null && display.length() > 0) {
                    return display;
                }
            } catch (Exception ignored) {}
            return fmt.language.trim().toUpperCase(Locale.US);
        }
        return fallback;
    }
}
