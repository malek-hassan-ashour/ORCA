package io.github.gohoski.orca.api;

import android.util.Log;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

import cc.nnproject.json.JSON;
import cc.nnproject.json.JSONArray;
import cc.nnproject.json.JSONException;
import cc.nnproject.json.JSONObject;
import io.github.gohoski.orca.Utils;
import io.github.gohoski.orca.data.Channel;
import io.github.gohoski.orca.data.Comment;
import io.github.gohoski.orca.data.ShortVideoItem;
import io.github.gohoski.orca.data.Video;
import io.github.gohoski.orca.data.VideoInfo;
import io.github.gohoski.orca.discovery.ShortsDetector;
import io.github.gohoski.orca.http.HttpClient;
import io.github.gohoski.orca.http.HttpRequest;

/**
 * Created by Gleb on 05.06.2026.
 */
class Piped implements Metadata, VideoStream, RegionalMetadata, SourceProvider {
    private String baseUrl, proxyUrl;
    Piped(String baseUrl, String proxyUrl) {
        this.baseUrl = baseUrl;
        this.proxyUrl = proxyUrl;
    }

    public String getName() { return "Piped"; }
    public String getHost() {
        return replaceAll(replaceAll(baseUrl, "https://", ""), "http://", "");
    }

    /**
     * Retrieves YouTube Hyped videos via playlists
     */
    @Override
    public List<VideoInfo> getPopularVideos() throws IOException {
        HttpRequest req = new HttpRequest(baseUrl, "/playlists/" + Utils.getHypePlaylist());
        JSONArray arr = JSON.getObject(HttpClient.executeToString(req)).getArray("relatedStreams");
        List<VideoInfo> videos = new ArrayList<VideoInfo>();
        for (int i = 0; i < arr.size(); i++) {
            JSONObject j = arr.getObject(i);
            String videoId = j.getString("url").substring(9);
            videos.add(new VideoInfo(videoId, j.getString("title"),
                    getThumbnail(videoId), j.getString("uploaderName"),
                    "", j.getString("uploaderUrl").substring(9), Utils.formatDuration(j.getInt("duration")),
                    j.getLong("views"), new Date(j.getLong("uploaded"))));
        }
        return videos;
    }


    @Override
    public List<VideoInfo> search(String q) throws IOException {
        HttpRequest req = new HttpRequest.Builder(baseUrl, "/search").addParam("q", q).addParam("filter", "videos").build();
        JSONArray arr = JSON.getObject(HttpClient.executeToString(req)).getNullableArray("items");
        List<VideoInfo> videos = new ArrayList<VideoInfo>();
        if (arr == null) return videos;
        for (int i = 0; i < arr.size(); i++) {
            VideoInfo info = parsePipedItem(arr.getObject(i));
            if (info != null) {
                videos.add(info);
            }
        }
        return videos;
    }

    @Override
    public List<String> searchSuggestions(String q) throws IOException {
        HttpRequest req = new HttpRequest.Builder(baseUrl, "/suggestions").addParam("query", q).build();
        JSONArray arr = JSON.getArray(HttpClient.executeToString(req));
        List<String> s = new ArrayList<String>();
        for (int i = 0; i < arr.size(); i++) {
            s.add(arr.getString(i));
        } return s;
    }

    @Override
    public Video getVideo(String id) throws IOException {
        HttpRequest req = new HttpRequest(baseUrl, "/streams/" + id);
        JSONObject json = JSON.getObject(HttpClient.executeToString(req));
        try {
            String error = json.getString("error", "");
            String message = json.getString("message", "");
            if (error != null && error.length() > 0) {
                Log.e("Piped", error);
                if (!Utils.isYouTubeBlockingError(message)) {
                    throw new ContentUnavailableException(message.length() > 0 ? message : error);
                }
            }
        } catch (JSONException ignored) {}
        return parseVideoDetails(baseUrl, proxyUrl, id, json);
    }

    static Video parseVideoDetails(String baseUrl, String proxyUrl, String id, JSONObject json) throws IOException {
        if (json == null) {
            throw new IOException("Empty Piped video payload");
        }
        String title = json.getString("title", "");
        if (title == null || title.length() == 0) {
            throw new IOException("Missing video title in Piped response");
        }
        List<VideoInfo> related = new ArrayList<VideoInfo>();
        JSONArray arr = json.getNullableArray("relatedStreams");
        if (arr != null) {
            for (int i = 0; i < arr.size(); i++) {
                try {
                    JSONObject j = arr.getObject(i);
                    if (j == null) continue;
                    String videoId = extractPathId(j.getString("url", ""));
                    if (videoId.length() == 0) continue;
                    String relAvatarRaw = j.getString("uploaderAvatar", "");
                    String relAvatar = relAvatarRaw != null && relAvatarRaw.length() > 0
                            ? Utils.parseUrl(proxyUrl, replaceAll(relAvatarRaw, "-no-rw?host=", "-no-rj?host=") + "&rewrite=false")
                            : null;
                    related.add(new VideoInfo(
                            videoId,
                            j.getString("title", ""),
                            buildThumbnailUrl(baseUrl, proxyUrl, videoId),
                            j.getString("uploaderName", ""),
                            relAvatar,
                            extractPathId(j.getString("uploaderUrl", "")),
                            Utils.formatDuration(j.getInt("duration", 0)),
                            j.getLong("views", 0L),
                            new Date(j.getLong("uploaded", 0L))));
                } catch (Exception ignored) {}
            }
        }

        // Decouple metadata from stream extraction: missing/empty videoStreams must not fail video details.
        String streamUrl = null;
        JSONArray videoStreams = json.getNullableArray("videoStreams");
        if (videoStreams != null && videoStreams.size() > 0) {
            try {
                String candidate = resolveMediaUrlFor(baseUrl, proxyUrl, selectBestMuxedStream(videoStreams, "360"));
                if (io.github.gohoski.orca.player.PlaybackSource.isValidPlayableUrl(candidate)) {
                    streamUrl = candidate;
                }
            } catch (IOException ignored) {}
        }
        if (streamUrl == null) {
            try {
                String rawHls = json.getString("hls", "");
                if (rawHls != null && rawHls.trim().length() > 0 && !"null".equalsIgnoreCase(rawHls.trim())) {
                    String candidate = resolveMediaUrlFor(baseUrl, proxyUrl, rawHls.trim());
                    if (io.github.gohoski.orca.player.PlaybackSource.isValidPlayableUrl(candidate)) {
                        streamUrl = candidate;
                    }
                }
            } catch (JSONException ignored) {}
        }
        if (streamUrl == null) {
            try {
                String rawDash = json.getString("dash", "");
                if (rawDash != null && rawDash.trim().length() > 0 && !"null".equalsIgnoreCase(rawDash.trim())) {
                    String candidate = resolveMediaUrlFor(baseUrl, proxyUrl, rawDash.trim());
                    if (io.github.gohoski.orca.player.PlaybackSource.isValidPlayableUrl(candidate)) {
                        streamUrl = candidate;
                    }
                }
            } catch (JSONException ignored) {}
        }

        String avatarRaw = json.getString("uploaderAvatar", "");
        String uploaderAvatar = avatarRaw != null && avatarRaw.length() > 0
                ? resolveMediaUrlFor(baseUrl, proxyUrl, replaceAll(avatarRaw, "-no-rw?host=", "-no-rj?host=") + "&rewrite=false")
                : null;
        int duration = 0;
        try {
            duration = json.getInt("duration", 0);
        } catch (Exception ignored) {}
        long views = 0L;
        try {
            views = json.getLong("views", 0L);
        } catch (Exception ignored) {}
        long uploaded = 0L;
        try {
            uploaded = json.getLong("uploaded", 0L);
        } catch (Exception ignored) {}
        int likes = 0;
        try {
            likes = json.getInt("likes", 0);
        } catch (Exception ignored) {}
        int subs = 0;
        try {
            subs = json.getInt("uploaderSubscriberCount", 0);
        } catch (Exception ignored) {}
        String desc = json.getString("description", "");

        return new Video(
                id,
                title,
                buildThumbnailUrl(baseUrl, proxyUrl, id),
                json.getString("uploader", ""),
                uploaderAvatar,
                extractPathId(json.getString("uploaderUrl", "")),
                duration,
                views,
                uploaded > 0L ? new Date(uploaded) : new Date(),
                desc != null ? Utils.cleanHtml(desc) : "",
                likes,
                subs,
                streamUrl,
                related,
                null);
    }

    private static String extractPathId(String raw) {
        if (raw == null) return "";
        String trimmed = raw.trim();
        if (trimmed.length() == 0) return "";
        if (trimmed.startsWith("/watch?v=")) {
            String rest = trimmed.substring(9);
            int amp = rest.indexOf('&');
            return amp >= 0 ? rest.substring(0, amp) : rest;
        }
        if (trimmed.startsWith("/channel/")) {
            return trimmed.substring(9);
        }
        if (trimmed.startsWith("/shorts/")) {
            return trimmed.substring(8);
        }
        int slash = trimmed.lastIndexOf('/');
        return slash >= 0 && slash + 1 < trimmed.length() ? trimmed.substring(slash + 1) : trimmed;
    }

    private static String buildThumbnailUrl(String baseUrl, String proxyUrl, String id) {
        if (baseUrl != null && proxyUrl != null && !baseUrl.equals(proxyUrl)) {
            return proxyUrl + "/vi/" + id + "/mqdefault.jpg?host=i.ytimg.com&rewrite=false";
        }
        return "https://i.ytimg.com/vi/" + id + "/mqdefault.jpg";
    }

    private static String resolveMediaUrlFor(String baseUrl, String proxyUrl, String rawUrl) {
        if (rawUrl == null || rawUrl.length() == 0) return "";
        if (baseUrl != null && proxyUrl != null && !baseUrl.equals(proxyUrl)) {
            return Utils.parseUrl(proxyUrl, rawUrl);
        }
        if (rawUrl.startsWith("//")) {
            return "https:" + rawUrl;
        }
        if (rawUrl.startsWith("/")) {
            return proxyUrl + rawUrl;
        }
        return rawUrl;
    }

    @Override
    public String getVideoUrl(String id, String quality, int timeout) throws IOException {
        HttpRequest req = new HttpRequest(baseUrl, "/streams/" + id);
        String body = timeout > 0
                ? HttpClient.executeToString(req, timeout)
                : HttpClient.executeToString(req);
        JSONObject json = JSON.getObject(body);
        try {
            String error = json.getString("error", "");
            String message = json.getString("message", "");
            if (error.length() > 0 && !Utils.isYouTubeBlockingError(message)) {
                throw new ContentUnavailableException(message.length() > 0 ? message : error);
            } else if (error.length() > 0) {
                throw new IOException(message.length() > 0 ? message : error);
            }
        } catch (JSONException ignored) {}
        JSONArray videoStreams = json.getNullableArray("videoStreams");
        return resolveMediaUrl(selectBestMuxedStream(videoStreams, quality));
    }

    /**
     * Resolves a rich PlaybackSource containing real selectable muxed qualities and optional
     * HLS/DASH manifest URLs from this Piped instance without inventing fake qualities.
     */
    public io.github.gohoski.orca.player.PlaybackSource resolveSource(String id, String quality, int timeout) throws IOException {
        HttpRequest req = new HttpRequest(baseUrl, "/streams/" + id);
        String body = timeout > 0
                ? HttpClient.executeToString(req, timeout)
                : HttpClient.executeToString(req);
        JSONObject json = JSON.getObject(body);
        try {
            String error = json.getString("error", "");
            String message = json.getString("message", "");
            if (error.length() > 0 && !Utils.isYouTubeBlockingError(message)) {
                throw new ContentUnavailableException(message.length() > 0 ? message : error);
            } else if (error.length() > 0) {
                throw new IOException(message.length() > 0 ? message : error);
            }
        } catch (JSONException ignored) {}

        List<io.github.gohoski.orca.player.PlaybackSource.QualityOption> qualities =
                new ArrayList<io.github.gohoski.orca.player.PlaybackSource.QualityOption>();

        String hlsUrl = "";
        try {
            String rawHls = json.getString("hls", "");
            if (rawHls != null && rawHls.trim().length() > 0 && !"null".equalsIgnoreCase(rawHls.trim())) {
                hlsUrl = resolveMediaUrl(rawHls.trim());
            }
        } catch (JSONException ignored) {}

        String dashUrl = "";
        try {
            String rawDash = json.getString("dash", "");
            if (rawDash != null && rawDash.trim().length() > 0 && !"null".equalsIgnoreCase(rawDash.trim())) {
                dashUrl = resolveMediaUrl(rawDash.trim());
            }
        } catch (JSONException ignored) {}

        boolean isLive = false;
        try {
            isLive = json.getBoolean("livestream", false);
        } catch (JSONException ignored) {}

        JSONArray videoStreams = json.getNullableArray("videoStreams");
        String selectedUrl = null;
        String selectedMime = null;
        if (videoStreams != null) {
            for (int i = 0; i < videoStreams.size(); i++) {
                JSONObject stream;
                try {
                    stream = videoStreams.getObject(i);
                } catch (Exception ignored) {
                    continue;
                }
                if (stream == null) continue;
                boolean videoOnly = stream.getBoolean("videoOnly", false);
                if (videoOnly) continue; // Only expose muxed streams with audio to avoid silent playback
                String rawUrl = stream.getString("url", "");
                if (rawUrl == null || rawUrl.trim().length() == 0) continue;
                String fullUrl = resolveMediaUrl(rawUrl.trim());
                String qLabel = stream.getString("quality", "");
                int height = io.github.gohoski.orca.player.PlaybackSource.parseHeightFromLabel(qLabel);
                String label = (qLabel != null && qLabel.trim().length() > 0)
                        ? qLabel.trim()
                        : (height > 0 ? height + "p" : "MP4");
                String mimeType = stream.getString("mimeType", "");
                String mime = io.github.gohoski.orca.player.PlaybackSource.detectMimeType(fullUrl, mimeType);
                qualities.add(new io.github.gohoski.orca.player.PlaybackSource.QualityOption(
                        label, height, fullUrl, mime, false));
            }
            try {
                selectedUrl = resolveMediaUrl(selectBestMuxedStream(videoStreams, quality));
                selectedMime = io.github.gohoski.orca.player.PlaybackSource.detectMimeType(selectedUrl, null);
            } catch (IOException ignored) {}
        }

        if ((selectedUrl == null || selectedUrl.length() == 0 || isLive) && hlsUrl.length() > 0) {
            selectedUrl = hlsUrl;
            selectedMime = io.github.gohoski.orca.player.PlaybackSource.MIME_HLS;
        } else if ((selectedUrl == null || selectedUrl.length() == 0) && dashUrl.length() > 0) {
            selectedUrl = dashUrl;
            selectedMime = io.github.gohoski.orca.player.PlaybackSource.MIME_DASH;
        }

        if (selectedUrl == null || selectedUrl.length() == 0) {
            throw new IOException("No valid stream URL returned by Piped instance");
        }

        return new io.github.gohoski.orca.player.PlaybackSource(
                selectedUrl, selectedMime, null, getHost(), false, isLive, qualities);
    }

    /**
     * Selects the best playable stream URL from Piped's videoStreams array,
     * strongly preferring muxed (videoOnly == false) MP4 streams to prevent silent video-only playback.
     */
    static String selectBestMuxedStream(JSONArray videoStreams, String preferredQuality) throws IOException {
        if (videoStreams == null || videoStreams.isEmpty()) {
            throw new IOException("No video streams returned by Piped instance");
        }
        String target = preferredQuality != null ? preferredQuality.replace("p", "").trim() : "360";
        String exactMuxedMp4 = null;
        String anyMuxedMp4 = null;
        String anyMuxed = null;
        String fallbackUrl = null;

        for (int i = 0; i < videoStreams.size(); i++) {
            JSONObject stream;
            try {
                stream = videoStreams.getObject(i);
            } catch (Exception ignored) {
                continue;
            }
            if (stream == null) continue;
            String url = stream.getString("url", "");
            if (url == null || url.trim().length() == 0) continue;

            if (fallbackUrl == null) {
                fallbackUrl = url;
            }
            boolean videoOnly = stream.getBoolean("videoOnly", false);
            String format = stream.getString("format", "");
            String mimeType = stream.getString("mimeType", "");
            String quality = stream.getString("quality", "");
            boolean isMp4 = "MPEG_4".equalsIgnoreCase(format)
                    || "MP4".equalsIgnoreCase(format)
                    || (mimeType != null && mimeType.toLowerCase(java.util.Locale.US).contains("mp4"));
            boolean matchesQuality = quality != null
                    && target.length() > 0
                    && quality.replace("p", "").trim().equals(target);

            if (!videoOnly) {
                if (isMp4 && matchesQuality) {
                    exactMuxedMp4 = url;
                    break;
                }
                if (isMp4 && anyMuxedMp4 == null) {
                    anyMuxedMp4 = url;
                }
                if (anyMuxed == null) {
                    anyMuxed = url;
                }
            }
        }

        if (exactMuxedMp4 != null) return exactMuxedMp4;
        if (anyMuxedMp4 != null) return anyMuxedMp4;
        if (anyMuxed != null) return anyMuxed;
        if (fallbackUrl != null) return fallbackUrl;
        throw new IOException("No valid stream URL returned by Piped instance");
    }

    private String resolveMediaUrl(String rawUrl) {
        if (rawUrl == null || rawUrl.length() == 0) return "";
        if (!baseUrl.equals(proxyUrl)) {
            return Utils.parseUrl(proxyUrl, rawUrl);
        }
        if (rawUrl.startsWith("//")) {
            return "https:" + rawUrl;
        }
        if (rawUrl.startsWith("/")) {
            return proxyUrl + rawUrl;
        }
        return rawUrl;
    }

    @Override
    public List<Comment> getComments(String id) throws IOException {
        HttpRequest req = new HttpRequest(baseUrl, "/comments/" + id);
        JSONArray arr = JSON.getObject(HttpClient.executeToString(req)).getArray("comments");
        List<Comment> comments = new ArrayList<Comment>();
        for (int i = 0; i < arr.size(); i++) {
            JSONObject j = arr.getObject(i);
            comments.add(new Comment(j.getString("author"), Utils.parseUrl(proxyUrl, replaceAll(j.getString("thumbnail"), "-no-rw?host=", "-no-rj?host=") + "&rewrite=false"),
                    Utils.cleanHtml(j.getString("commentText")), Utils.parseRelativeDate(j.getString("commentedTime")), j.getString("commentorUrl").substring(9)));
        }
        return comments;
    }

    @Override
    public List<VideoInfo> getRelated(String id) throws IOException {
        HttpRequest req = new HttpRequest(baseUrl, "/streams/" + id);
        JSONObject json = JSON.getObject(HttpClient.executeToString(req));
        List<VideoInfo> related = new ArrayList<VideoInfo>();
        JSONArray arr = json.getArray("relatedStreams");
        for (int i = 0; i < arr.size(); i++) {
            JSONObject j = arr.getObject(i);
            String videoId = j.getString("url").substring(9);
            related.add(new VideoInfo(videoId, j.getString("title"),
                    getThumbnail(videoId), j.getString("uploaderName"),
                    Utils.parseUrl(proxyUrl, replaceAll(j.getString("uploaderAvatar"), "-no-rw?host=", "-no-rj?host=") + "&rewrite=false"),
                    j.getString("uploaderUrl").substring(9), Utils.formatDuration(j.getInt("duration")),
                    j.getLong("views"), new Date(j.getLong("uploaded"))));
        }
        return related;
    }

    @Override
    public String getThumbnail(String id) {
        if (!baseUrl.equals(proxyUrl)) {
            return proxyUrl + "/vi/" + id + "/mqdefault.jpg?host=i.ytimg.com&rewrite=false";
        }
        return "https://i.ytimg.com/vi/" + id + "/mqdefault.jpg";
    }

    @Override
    public Channel getChannel(String id) throws IOException {
        if (!id.startsWith("UC")) {
            id = JSON.getObject(HttpClient.executeToString(
                    new HttpRequest.Builder(baseUrl, "/search")
                            .addParam("q", id)
                            .addParam("filter", "channels").build()
            )).getArray("items")
                    .getObject(0).getString("url").substring(9);
        }
        HttpRequest req = new HttpRequest(baseUrl, "/channel/" + id);
        JSONObject json = JSON.getObject(HttpClient.executeToString(req));
        try {
            if (json.getString("error").length() > 0)
                throw new ContentUnavailableException(json.getString("message"));
        } catch (JSONException ignored) {}
        List<VideoInfo> videos = new ArrayList<VideoInfo>();
        JSONArray arr = json.getArray("relatedStreams");
        String thumbnail = Utils.parseUrl(proxyUrl, replaceAll(json.getString("avatarUrl"), "-no-rw?host=", "-no-rj?host=") + "&rewrite=false");
        for (int i = 0; i < arr.size(); i++) {
            try {
                JSONObject j = arr.getObject(i);
                String videoId = j.getString("url").substring(9);
                videos.add(new VideoInfo(videoId, j.getString("title"),
                        getThumbnail(videoId), j.getString("uploaderName"),
                        thumbnail, id, Utils.formatDuration(j.getInt("duration")),
                        j.getLong("views"), new Date(j.getLong("uploaded"))));
            } catch(Exception e) { e.printStackTrace(); }
        }
        return new Channel(json.getString("id"), json.getString("name"), thumbnail,
                Utils.parseUrl(proxyUrl, replaceAll(replaceAll(json.getString("bannerUrl"), "w2560", "w900"), "-rw?host=", "-rj?host=") + "&rewrite=false"),
                json.getString("description"), json.getInt("subscriberCount"), videos);
    }

    @Override
    public String getChannelIcon(String id) throws IOException {
        String avatarUrl;
        if (id.startsWith("UC")) {
            HttpRequest req = new HttpRequest(baseUrl, "/channel/" + id);
            avatarUrl = JSON.getObject(HttpClient.executeToString(req)).getString("avatarUrl");
        } else {
            HttpRequest req = new HttpRequest.Builder(baseUrl, "/search").addParam("q", id).addParam("filter", "channels").build();
            avatarUrl = JSON.getObject(HttpClient.executeToString(req)).getArray("items").getObject(0).getString("thumbnail");
        }
        return Utils.parseUrl(proxyUrl, replaceAll(avatarUrl, "-no-rw", "-no-rj") + "&rewrite=false");
    }

    @Override
    public List<VideoInfo> getChannelVideos(String id, int sort) throws IOException {
        List<VideoInfo> videos = new ArrayList<VideoInfo>();
        HttpRequest req = new HttpRequest(baseUrl, "/playlists/" + (sort == 0 ? "UU" : "UULP") + id.substring(2));
        JSONObject json = JSON.getObject(HttpClient.executeToString(req));
        try {
            String error = json.getString("error");
            String message = json.getString("message", "");
            if (error.length() > 0 && !Utils.isYouTubeBlockingError(message)) {
                throw new ContentUnavailableException(message.length() > 0 ? message : error);
            }
        } catch (JSONException ignored) {}
        JSONArray arr = json.getArray("relatedStreams");
        for (int i = 0; i < arr.size(); i++) {
            try {
                JSONObject j = arr.getObject(i);
                String videoId = j.getString("url").substring(9);
                videos.add(new VideoInfo(videoId, j.getString("title"),
                        getThumbnail(videoId), null, null, null,
                        Utils.formatDuration(j.getInt("duration")), j.getLong("views"), new Date(j.getLong("uploaded"))));
            } catch(Exception e) { e.printStackTrace(); }
        }
        return videos;
    }

    @Override
    public io.github.gohoski.orca.data.PagedResult<VideoInfo> getChannelVideosPage(String id, int sort, String pageToken) throws IOException {
        List<VideoInfo> videos = new ArrayList<VideoInfo>();
        String playlistId = (sort == 0 ? "UU" : "UULP") + id.substring(2);
        HttpRequest req;
        if (pageToken != null && pageToken.trim().length() > 0) {
            req = new HttpRequest.Builder(baseUrl, "/nextpage/playlists/" + playlistId)
                    .addParam("nextpage", pageToken.trim())
                    .build();
        } else {
            req = new HttpRequest(baseUrl, "/playlists/" + playlistId);
        }
        JSONObject json = JSON.getObject(HttpClient.executeToString(req));
        try {
            String error = json.getString("error");
            String message = json.getString("message", "");
            if (error.length() > 0 && !Utils.isYouTubeBlockingError(message)) {
                throw new ContentUnavailableException(message.length() > 0 ? message : error);
            }
        } catch (JSONException ignored) {}
        JSONArray arr = json.getArray("relatedStreams");
        for (int i = 0; i < arr.size(); i++) {
            try {
                JSONObject j = arr.getObject(i);
                String videoId = j.getString("url").substring(9);
                videos.add(new VideoInfo(videoId, j.getString("title"),
                        getThumbnail(videoId), null, null, null,
                        Utils.formatDuration(j.getInt("duration")), j.getLong("views"), new Date(j.getLong("uploaded"))));
            } catch (Exception e) { e.printStackTrace(); }
        }
        String nextPage = json.getString("nextpage", "");
        if (nextPage == null || "null".equals(nextPage)) nextPage = "";
        return new io.github.gohoski.orca.data.PagedResult<VideoInfo>(
                videos, nextPage, nextPage.length() > 0 && !videos.isEmpty(), getName());
    }

    /**
     * High-performance, memory-friendly non-regex replacement engine for Java 1.5+.
     * Resolves major performance penalties encountered in legacy standard String.replace.
     */
    private static String replaceAll(String src, String target, String replacement) {
        if (src == null || target == null || replacement == null || target.length() == 0) {
            return src;
        }
        int idx = src.indexOf(target);
        if (idx == -1) {
            return src; // Match not found: prevents instantiation of unnecessary StringBuilder
        }
        StringBuilder sb = new StringBuilder(src.length());
        int len = target.length();
        int prev = 0;
        while (idx != -1) {
            sb.append(src, prev, idx); // Appends characters directly without creating substring objects
            sb.append(replacement);
            prev = idx + len;
            idx = src.indexOf(target, prev);
        }
        sb.append(src, prev, src.length());
        return sb.toString();
    }

    @Override
    public List<VideoInfo> getRegionalTrending(String regionCode, String category) throws IOException {
        if (CATEGORY_MUSIC.equals(category) || CATEGORY_GAMING.equals(category) || CATEGORY_MOVIES.equals(category)) {
            return searchSorted(category, SORT_TRENDING, regionCode);
        }
        HttpRequest.Builder builder = new HttpRequest.Builder(baseUrl, "/trending");
        if (regionCode != null && regionCode.trim().length() == 2) {
            builder.addParam("region", regionCode.trim().toUpperCase(java.util.Locale.US));
        }
        JSONArray arr = JSON.getArray(HttpClient.executeToString(builder.build()));
        List<VideoInfo> videos = new ArrayList<VideoInfo>();
        for (int i = 0; i < arr.size(); i++) {
            VideoInfo info = parsePipedItem(arr.getObject(i));
            if (info != null) {
                videos.add(info);
            }
        }
        return videos;
    }

    @Override
    public List<VideoInfo> searchSorted(String query, String sortBy, String regionCode) throws IOException {
        List<VideoInfo> list = search(query != null ? query : "");
        if (SORT_NEWEST.equals(sortBy)) {
            java.util.Collections.sort(list, new java.util.Comparator<VideoInfo>() {
                @Override
                public int compare(VideoInfo a, VideoInfo b) {
                    long ta = a.publishedAt != null ? a.publishedAt.getTime() : 0L;
                    long tb = b.publishedAt != null ? b.publishedAt.getTime() : 0L;
                    return Long.compare(tb, ta);
                }
            });
        } else if (SORT_MOST_VIEWED.equals(sortBy)) {
            java.util.Collections.sort(list, new java.util.Comparator<VideoInfo>() {
                @Override
                public int compare(VideoInfo a, VideoInfo b) {
                    return Long.compare(b.views, a.views);
                }
            });
        }
        return list;
    }

    @Override
    public List<ShortVideoItem> getShortsCandidates(String regionCode, int page) throws IOException {
        List<ShortVideoItem> candidates = new ArrayList<ShortVideoItem>();
        IOException lastError = null;
        if (page <= 1) {
            try {
                HttpRequest.Builder trendBuilder = new HttpRequest.Builder(baseUrl, "/trending");
                if (regionCode != null && regionCode.trim().length() == 2) {
                    trendBuilder.addParam("region", regionCode.trim().toUpperCase(java.util.Locale.US));
                }
                JSONArray arr = JSON.getArray(HttpClient.executeToString(trendBuilder.build()));
                candidates.addAll(parseShortsArray(arr, false, regionCode));
            } catch (IOException e) {
                lastError = e;
            } catch (Exception ignored) {}
        }

        String[] shortQueries = new String[] { "#shorts", "#youtubeshorts", "trending shorts", "viral shorts" };
        String query = shortQueries[(Math.max(1, page) - 1) % shortQueries.length];
        String[] filters = new String[] { "videos", "all" };
        boolean searchSucceeded = false;

        for (int f = 0; f < filters.length; f++) {
            try {
                HttpRequest searchReq = new HttpRequest.Builder(baseUrl, "/search")
                        .addParam("q", query)
                        .addParam("filter", filters[f])
                        .build();
                JSONObject searchObj = JSON.getObject(HttpClient.executeToString(searchReq));
                JSONArray items = searchObj.getNullableArray("items");
                List<ShortVideoItem> found = parseShortsArray(items, true, regionCode);
                if (!found.isEmpty()) {
                    candidates.addAll(found);
                    searchSucceeded = true;
                    break;
                }
                if (items != null) {
                    searchSucceeded = true;
                }
            } catch (IOException e) {
                lastError = e;
            } catch (Exception ignored) {}
        }

        List<ShortVideoItem> deduped = ShortsDetector.deduplicate(candidates);
        if (deduped.isEmpty() && !searchSucceeded && lastError != null) {
            throw lastError;
        }
        return deduped;
    }

    List<ShortVideoItem> parseShortsArray(JSONArray items, boolean fromTargetedQuery, String regionCode) {
        List<ShortVideoItem> parsed = new ArrayList<ShortVideoItem>();
        if (items == null) return parsed;
        for (int i = 0; i < items.size(); i++) {
            JSONObject j;
            try {
                j = items.getObject(i);
            } catch (Exception ignored) {
                continue;
            }
            if (j == null) continue;
            VideoInfo info = parsePipedItem(j);
            String type = j.getString("type", "");
            boolean explicitFlag = j.getBoolean("isShort", false)
                    || "short".equalsIgnoreCase(type)
                    || "shortVideo".equalsIgnoreCase(type);
            String url = j.getString("url", "");
            ShortVideoItem verified = ShortsDetector.verifyCandidate(
                    info, explicitFlag, url, fromTargetedQuery, regionCode, getName());
            if (verified != null) {
                parsed.add(verified);
            }
        }
        return parsed;
    }

    private VideoInfo parsePipedItem(JSONObject j) {
        if (j == null) return null;
        String type = j.getString("type", "stream");
        if (type.length() > 0
                && !"stream".equalsIgnoreCase(type)
                && !"short".equalsIgnoreCase(type)
                && !"shortVideo".equalsIgnoreCase(type)
                && !"video".equalsIgnoreCase(type)) {
            return null;
        }
        String url = j.getString("url", "");
        if (url.startsWith("/channel/") || url.startsWith("/playlist")) {
            return null;
        }
        String videoId = extractVideoIdFromPipedUrl(url);
        if (videoId.length() == 0) return null;

        String uploaderUrl = j.getString("uploaderUrl", "");
        String uploaderId = uploaderUrl.length() > 9 ? uploaderUrl.substring(9) : uploaderUrl;
        String avatar = j.getString("uploaderAvatar", "");
        String avatarParsed = "";
        if (avatar.length() > 0) {
            avatarParsed = Utils.parseUrl(proxyUrl, replaceAll(avatar, "-no-rw?host=", "-no-rj?host=") + "&rewrite=false");
        }
        long uploaded = j.getLong("uploaded", 0L);
        return new VideoInfo(
                videoId,
                j.getString("title", ""),
                getThumbnail(videoId),
                j.getString("uploaderName", ""),
                avatarParsed,
                uploaderId,
                Utils.formatDuration(j.getInt("duration", 0)),
                j.getLong("views", -1L),
                uploaded > 0 ? new Date(uploaded) : null
        );
    }

    static String extractVideoIdFromPipedUrl(String url) {
        if (url == null) return "";
        int idx = url.indexOf("v=");
        if (idx >= 0) {
            int amp = url.indexOf('&', idx + 2);
            return amp >= 0 ? url.substring(idx + 2, amp) : url.substring(idx + 2);
        }
        int shortsIdx = url.indexOf("/shorts/");
        if (shortsIdx >= 0) {
            String rest = url.substring(shortsIdx + 8);
            int end = rest.length();
            int q = rest.indexOf('?');
            int amp = rest.indexOf('&');
            int slash = rest.indexOf('/');
            if (q >= 0 && q < end) end = q;
            if (amp >= 0 && amp < end) end = amp;
            if (slash >= 0 && slash < end) end = slash;
            return rest.substring(0, end);
        }
        if (url.startsWith("/watch/")) {
            return url.substring(7);
        }
        return "";
    }
}