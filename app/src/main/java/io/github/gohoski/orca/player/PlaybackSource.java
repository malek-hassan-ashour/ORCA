/*
 * ORCA — Android Video Client
 * Copyright © 2026 Malek Hassan Ashour. Licensed under GPL-3.0-only.
 * SPDX-License-Identifier: GPL-3.0-only
 */
package io.github.gohoski.orca.player;

import java.net.URI;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Immutable playback source descriptor for ORCA's internal Media3 ExoPlayer.
 * Preserves real extracted stream metadata, optional HTTP headers, and real selectable
 * quality variants without ever inventing placeholder entries or leaking sensitive headers.
 */
public final class PlaybackSource {
    public static final String MIME_MP4 = "video/mp4";
    public static final String MIME_WEBM = "video/webm";
    public static final String MIME_HLS = "application/x-mpegURL";
    public static final String MIME_DASH = "application/dash+xml";

    public static final class QualityOption {
        public final String label;
        public final int height;
        public final String url;
        public final String mimeType;
        public final boolean isAdaptive;

        public QualityOption(String label, int height, String url, String mimeType, boolean isAdaptive) {
            this.label = label != null ? label : "";
            this.height = Math.max(0, height);
            this.url = url != null ? url : "";
            this.mimeType = mimeType != null ? mimeType : detectMimeType(this.url, null);
            this.isAdaptive = isAdaptive;
        }
    }

    public final String url;
    public final String mimeType;
    public final Map<String, String> headers;
    public final String host;
    public final boolean isLocal;
    public final boolean isLive;
    public final List<QualityOption> qualities;

    public PlaybackSource(
            String url,
            String mimeType,
            Map<String, String> headers,
            String host,
            boolean isLocal,
            boolean isLive,
            List<QualityOption> qualities) {
        this.url = url != null ? url : "";
        this.isLocal = isLocal || isLocalUri(this.url);
        this.isLive = isLive;
        this.mimeType = (mimeType != null && mimeType.trim().length() > 0)
                ? mimeType.trim()
                : detectMimeType(this.url, null);
        this.host = (host != null && host.trim().length() > 0) ? host.trim() : extractHost(this.url);
        this.headers = sanitizeHeaders(headers);
        if (qualities == null || qualities.isEmpty()) {
            this.qualities = Collections.emptyList();
        } else {
            List<QualityOption> copy = new ArrayList<QualityOption>();
            for (int i = 0; i < qualities.size(); i++) {
                QualityOption q = qualities.get(i);
                if (q != null && q.url.length() > 0) {
                    copy.add(q);
                }
            }
            this.qualities = Collections.unmodifiableList(copy);
        }
    }

    public static PlaybackSource fromSingleUrl(String url, String host, boolean isLocal) {
        return new PlaybackSource(url, detectMimeType(url, null), null, host, isLocal, false, null);
    }

    public PlaybackSource withSelectedQuality(QualityOption option) {
        if (option == null || option.url.length() == 0) {
            return this;
        }
        return new PlaybackSource(
                option.url,
                option.mimeType,
                this.headers,
                this.host,
                false,
                this.isLive,
                this.qualities);
    }

    public boolean isAdaptive() {
        return MIME_HLS.equalsIgnoreCase(mimeType) || MIME_DASH.equalsIgnoreCase(mimeType);
    }

    /**
     * Infers a Media3-compatible MIME type from URL path/query hints or HTTP Content-Type.
     * Returns null when format should be auto-sniffed by ExoPlayer.
     */
    public static String detectMimeType(String url, String contentType) {
        if (contentType != null && contentType.trim().length() > 0) {
            String ct = contentType.toLowerCase(Locale.US);
            if (ct.contains("mpegurl") || ct.contains("x-mpegurl") || ct.contains("vnd.apple.mpegurl")) {
                return MIME_HLS;
            }
            if (ct.contains("dash+xml")) {
                return MIME_DASH;
            }
            if (ct.contains("webm")) {
                return MIME_WEBM;
            }
            if (ct.contains("mp4")) {
                return MIME_MP4;
            }
        }
        if (url == null || url.trim().length() == 0) {
            return null;
        }
        String lower = url.toLowerCase(Locale.US);
        String path = lower;
        int qIdx = path.indexOf('?');
        if (qIdx >= 0) {
            path = path.substring(0, qIdx);
        }
        int fIdx = path.indexOf('#');
        if (fIdx >= 0) {
            path = path.substring(0, fIdx);
        }

        if (path.endsWith(".m3u8") || lower.contains("mime=application%2fx-mpegurl")
                || lower.contains("format=hls") || lower.contains("/manifest/hls_")) {
            return MIME_HLS;
        }
        if (path.endsWith(".mpd") || lower.contains("mime=application%2fdash%2bxml")
                || lower.contains("format=dash") || lower.contains("/manifest/dash/")) {
            return MIME_DASH;
        }
        if (path.endsWith(".webm") || lower.contains("mime=video%2fwebm")) {
            return MIME_WEBM;
        }
        if (path.endsWith(".mp4") || path.endsWith(".m4v") || lower.contains("mime=video%2fmp4")) {
            return MIME_MP4;
        }
        return null;
    }

    public static boolean isLocalUri(String url) {
        if (url == null || url.length() == 0) return false;
        String lower = url.toLowerCase(Locale.US);
        return lower.startsWith("file://")
                || lower.startsWith("content://")
                || url.startsWith("/");
    }

    /**
     * Validates that a stream URL is syntactically usable by Media3 before preparing playback.
     * Rejects empty strings, "null" literals, whitespace, unsupported schemes, and hostless network URLs.
     */
    public static boolean isValidPlayableUrl(String url) {
        if (url == null) return false;
        String trimmed = url.trim();
        if (trimmed.length() == 0 || "null".equalsIgnoreCase(trimmed)) {
            return false;
        }
        if (isLocalUri(trimmed)) {
            if (trimmed.startsWith("/")) {
                return trimmed.length() > 1;
            }
            String lowerLocal = trimmed.toLowerCase(Locale.US);
            if (lowerLocal.startsWith("file://")) {
                return trimmed.length() > 8;
            }
            return trimmed.length() > 10;
        }
        String lower = trimmed.toLowerCase(Locale.US);
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) {
            return false;
        }
        try {
            URI uri = URI.create(trimmed);
            String host = uri.getHost();
            return host != null && host.trim().length() > 0;
        } catch (Exception ignored) {
            return false;
        }
    }

    public static int parseHeightFromLabel(String label) {
        if (label == null || label.trim().length() == 0) return 0;
        StringBuilder digits = new StringBuilder();
        for (int i = 0; i < label.length(); i++) {
            char c = label.charAt(i);
            if (c >= '0' && c <= '9') {
                digits.append(c);
            } else if (digits.length() > 0) {
                break;
            }
        }
        if (digits.length() == 0) return 0;
        try {
            return Integer.parseInt(digits.toString());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    public static Map<String, String> sanitizeHeaders(Map<String, String> input) {
        if (input == null || input.isEmpty()) {
            return Collections.emptyMap();
        }
        Map<String, String> out = new LinkedHashMap<String, String>();
        for (Map.Entry<String, String> entry : input.entrySet()) {
            String k = entry.getKey();
            String v = entry.getValue();
            if (k == null || v == null) continue;
            String cleanKey = k.trim();
            String cleanVal = v.replace('\r', ' ').replace('\n', ' ').trim();
            if (cleanKey.length() > 0 && cleanVal.length() > 0) {
                out.put(cleanKey, cleanVal);
            }
        }
        return out.isEmpty() ? Collections.<String, String>emptyMap() : Collections.unmodifiableMap(out);
    }

    public static String extractHost(String url) {
        if (url == null || url.length() == 0) return "";
        if (isLocalUri(url)) return "local";
        try {
            URI uri = URI.create(url);
            return uri.getHost() != null ? uri.getHost() : "";
        } catch (Exception ignored) {
            return "";
        }
    }

    public static boolean isSensitiveHeader(String name) {
        if (name == null) return false;
        String lower = name.trim().toLowerCase(Locale.US);
        return lower.equals("cookie")
                || lower.equals("set-cookie")
                || lower.equals("authorization")
                || lower.equals("proxy-authorization")
                || lower.contains("token");
    }

    /**
     * Produces a secret-safe summary for diagnostics. Never includes query parameters,
     * Cookie values, Authorization headers, or signed stream tokens.
     */
    public String toSafeDebugString() {
        StringBuilder sb = new StringBuilder();
        sb.append("PlaybackSource{host=").append(host)
                .append(", mime=").append(mimeType != null ? mimeType : "auto")
                .append(", local=").append(isLocal)
                .append(", live=").append(isLive)
                .append(", qualities=").append(qualities.size())
                .append(", headers=[");
        boolean first = true;
        for (Map.Entry<String, String> e : headers.entrySet()) {
            if (!first) sb.append(", ");
            first = false;
            sb.append(e.getKey()).append('=');
            sb.append(isSensitiveHeader(e.getKey()) ? "<redacted>" : e.getValue());
        }
        sb.append("]}");
        return sb.toString();
    }
}
