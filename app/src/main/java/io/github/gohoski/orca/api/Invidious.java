package io.github.gohoski.orca.api;

import android.util.Log;

import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.TimeZone;

import cc.nnproject.json.JSON;
import cc.nnproject.json.JSONArray;
import cc.nnproject.json.JSONException;
import cc.nnproject.json.JSONObject;
import io.github.gohoski.orca.data.Channel;
import io.github.gohoski.orca.data.Comment;
import io.github.gohoski.orca.data.ShortVideoItem;
import io.github.gohoski.orca.data.Video;
import io.github.gohoski.orca.data.VideoInfo;
import io.github.gohoski.orca.discovery.ShortsDetector;
import io.github.gohoski.orca.http.HttpClient;
import io.github.gohoski.orca.http.HttpRequest;
import io.github.gohoski.orca.Utils;

/**
 * Created by Gleb on 19.01.2026.
 * Implementation of Invidious API (https://docs.invidious.io/api/)
 */

class Invidious implements Metadata, VideoStream, RegionalMetadata, SourceProvider {
    private String baseUrl;
    private static final int VIDEO_THUMB = 4;
    private static final int AUTHOR_THUMB = 2;

    Invidious(String baseUrl) {
        this.baseUrl = baseUrl;
    }

    public String getName() { return "Invidious"; }
    public String getHost() {
        return baseUrl.replace("https://", "").replace("http://", "");
    }

    /**
     * Retrieves YouTube Hyped videos via playlists
     */
    @Override
    public List<VideoInfo> getPopularVideos() throws IOException {
        HttpRequest req = new HttpRequest(baseUrl, "/api/v1/playlists/" + Utils.getHypePlaylist());
        JSONArray arr = JSON.getObject(HttpClient.executeToString(req)).getArray("videos");
        List<VideoInfo> videos = new ArrayList<VideoInfo>();
        for (int i = 0; i < arr.size(); i++) {
            JSONObject j = arr.getObject(i);
            if ("video".equals(j.getString("type"))) // Sometimes there is parse-error
                videos.add(new VideoInfo(j.getString("videoId"), j.getString("title"),
                        Utils.parseUrl(baseUrl, j.getArray("videoThumbnails").getObject(VIDEO_THUMB).getString("url")),
                        j.getString("author"), "", j.getString("authorId"), Utils.formatDuration(j.getInt("lengthSeconds")),
                        -1, null));
        }
        return videos;
    }

    @Override public List<VideoInfo> search(String q) throws IOException {
        HttpRequest req = new HttpRequest.Builder(baseUrl, "/api/v1/search").addParam("q",q).addParam("type", "video").build();
        JSONArray json = JSON.getArray(HttpClient.executeToString(req));
        List<VideoInfo> videos = new ArrayList<VideoInfo>();
        for (int i = 0; i < json.size(); i++) {
            VideoInfo info = parseInvidiousVideoObject(json.getObject(i));
            if (info != null) {
                videos.add(info);
            }
        } return videos;
    }

    @Override public List<String> searchSuggestions(String q) throws IOException {
        HttpRequest req = new HttpRequest.Builder(baseUrl, "/api/v1/search/suggestions").addParam("q",q).build();
        JSONArray json = JSON.getObject(HttpClient.executeToString(req)).getArray("suggestions");
        List<String> s = new ArrayList<String>();
        for (int i = 0; i < json.size(); i++) {
            s.add(json.getString(i));
        } return s;
    }

    @Override public Video getVideo(String id) throws IOException {
        HttpRequest req = new HttpRequest(baseUrl, "/api/v1/videos/"+id+"?local=true");
        JSONObject json = JSON.getObject(HttpClient.executeToString(req));
        try {
            String error = json.getString("error", "");
            if (error != null && error.length() > 0) {
                Log.e("Invidious", error);
                if (!Utils.isYouTubeBlockingError(error))
                    throw new ContentUnavailableException(error);
            }
        } catch (JSONException ignored) {}
        return parseVideoDetails(baseUrl, id, json);
    }

    static Video parseVideoDetails(String baseUrl, String id, JSONObject json) throws IOException {
        if (json == null) {
            throw new IOException("Empty Invidious video payload");
        }
        String title = json.getString("title", "");
        if (title == null || title.length() == 0) {
            throw new IOException("Missing video title in Invidious response");
        }
        List<VideoInfo> related = new ArrayList<VideoInfo>();
        JSONArray arr = json.getNullableArray("recommendedVideos");
        SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'");
        sdf.setTimeZone(TimeZone.getTimeZone("UTC"));
        if (arr != null) {
            for (int i = 0; i < arr.size(); i++) {
                try {
                    JSONObject j = arr.getObject(i);
                    if (j == null) continue;
                    String relId = j.getString("videoId", "");
                    if (relId == null || relId.length() == 0) continue;
                    Date published;
                    try {
                        String pubRaw = j.getString("published", "");
                        published = (pubRaw != null && pubRaw.length() > 0) ? sdf.parse(pubRaw) : new Date();
                    } catch (Exception ignored) {
                        published = new Date();
                    }
                    String relThumb = pickThumbnailUrl(baseUrl, j.getNullableArray("videoThumbnails"), VIDEO_THUMB);
                    if (relThumb.length() == 0) {
                        relThumb = baseUrl + "/vi/" + relId + "/mqdefault.jpg";
                    }
                    related.add(new VideoInfo(
                            relId,
                            j.getString("title", ""),
                            relThumb,
                            j.getString("author", ""),
                            null,
                            j.getString("authorId", ""),
                            Utils.formatDuration(j.getInt("lengthSeconds", 0)),
                            Utils.parseTextCount(j.getString("viewCountText", "")),
                            published));
                } catch (Exception ignored) {}
            }
        }

        // Decouple metadata from stream extraction: missing/empty formatStreams must not fail video details.
        String streamUrl = null;
        JSONArray formatStreams = json.getNullableArray("formatStreams");
        if (formatStreams != null && formatStreams.size() > 0) {
            try {
                String candidate = Utils.parseUrl(baseUrl, selectBestFormatStream(formatStreams, "360"));
                if (io.github.gohoski.orca.player.PlaybackSource.isValidPlayableUrl(candidate)) {
                    streamUrl = candidate;
                }
            } catch (IOException ignored) {}
        }
        if (streamUrl == null) {
            try {
                String rawHls = json.getString("hlsUrl", "");
                if (rawHls != null && rawHls.trim().length() > 0 && !"null".equalsIgnoreCase(rawHls.trim())) {
                    String candidate = Utils.parseUrl(baseUrl, rawHls.trim());
                    if (io.github.gohoski.orca.player.PlaybackSource.isValidPlayableUrl(candidate)) {
                        streamUrl = candidate;
                    }
                }
            } catch (JSONException ignored) {}
        }
        if (streamUrl == null) {
            try {
                String rawDash = json.getString("dashUrl", "");
                if (rawDash != null && rawDash.trim().length() > 0 && !"null".equalsIgnoreCase(rawDash.trim())) {
                    String candidate = Utils.parseUrl(baseUrl, rawDash.trim());
                    if (io.github.gohoski.orca.player.PlaybackSource.isValidPlayableUrl(candidate)) {
                        streamUrl = candidate;
                    }
                }
            } catch (JSONException ignored) {}
        }

        String videoThumb = pickThumbnailUrl(baseUrl, json.getNullableArray("videoThumbnails"), VIDEO_THUMB);
        if (videoThumb.length() == 0) {
            videoThumb = baseUrl + "/vi/" + id + "/mqdefault.jpg";
        }
        String authorThumb = pickThumbnailUrl(baseUrl + "/ggpht", json.getNullableArray("authorThumbnails"), AUTHOR_THUMB);
        long publishedSec = 0L;
        try {
            publishedSec = json.getLong("published", 0L);
        } catch (Exception ignored) {}
        long viewCount = 0L;
        try {
            viewCount = json.getLong("viewCount", 0L);
        } catch (Exception ignored) {}
        int likeCount = 0;
        try {
            likeCount = json.getInt("likeCount", 0);
        } catch (Exception ignored) {}
        int lengthSeconds = 0;
        try {
            lengthSeconds = json.getInt("lengthSeconds", 0);
        } catch (Exception ignored) {}
        int subCount = 0;
        try {
            subCount = (int) Utils.parseTextCount(json.getString("subCountText", ""));
        } catch (Exception ignored) {}

        return new Video(
                id,
                title,
                videoThumb,
                json.getString("author", ""),
                authorThumb.length() > 0 ? authorThumb : null,
                json.getString("authorId", ""),
                lengthSeconds,
                viewCount,
                publishedSec > 0L ? new Date(publishedSec * 1000L) : new Date(),
                json.getString("description", ""),
                likeCount,
                subCount,
                streamUrl,
                related,
                null);
    }

    private static String pickThumbnailUrl(String baseUrl, JSONArray thumbs, int preferredIndex) {
        if (thumbs == null || thumbs.size() == 0) return "";
        int[] indices = new int[]{preferredIndex, 0, thumbs.size() - 1};
        for (int i = 0; i < indices.length; i++) {
            int idx = indices[i];
            if (idx < 0 || idx >= thumbs.size()) continue;
            try {
                JSONObject obj = thumbs.getObject(idx);
                if (obj == null) continue;
                String raw = obj.getString("url", "");
                if (raw != null && raw.trim().length() > 0) {
                    return Utils.parseUrl(baseUrl, raw.trim());
                }
            } catch (Exception ignored) {}
        }
        return "";
    }

    @Override public String getVideoUrl(String id, String quality, int timeout) throws IOException {
        HttpRequest req = new HttpRequest(baseUrl, "/api/v1/videos/" + id + "?local=true");
        String body = timeout > 0
                ? HttpClient.executeToString(req, timeout)
                : HttpClient.executeToString(req);
        JSONObject json = JSON.getObject(body);
        try {
            String error = json.getString("error", "");
            if (error.length() > 0) {
                if (!Utils.isYouTubeBlockingError(error)) {
                    throw new ContentUnavailableException(error);
                }
                throw new IOException(error);
            }
        } catch (JSONException ignored) {}
        JSONArray formatStreams = json.getNullableArray("formatStreams");
        return Utils.parseUrl(baseUrl, selectBestFormatStream(formatStreams, quality));
    }

    /**
     * Resolves a rich PlaybackSource containing real selectable muxed qualities and optional
     * HLS/DASH manifest URLs from this Invidious instance without fabricating fake qualities.
     */
    public io.github.gohoski.orca.player.PlaybackSource resolveSource(String id, String quality, int timeout) throws IOException {
        HttpRequest req = new HttpRequest(baseUrl, "/api/v1/videos/" + id + "?local=true");
        String body = timeout > 0
                ? HttpClient.executeToString(req, timeout)
                : HttpClient.executeToString(req);
        JSONObject json = JSON.getObject(body);
        try {
            String error = json.getString("error", "");
            if (error.length() > 0) {
                if (!Utils.isYouTubeBlockingError(error)) {
                    throw new ContentUnavailableException(error);
                }
                throw new IOException(error);
            }
        } catch (JSONException ignored) {}
        return parsePlaybackSource(baseUrl, getHost(), json, quality);
    }

    static io.github.gohoski.orca.player.PlaybackSource parsePlaybackSource(
            String baseUrl,
            String host,
            JSONObject json,
            String preferredQuality) throws IOException {
        List<io.github.gohoski.orca.player.PlaybackSource.QualityOption> qualities =
                new ArrayList<io.github.gohoski.orca.player.PlaybackSource.QualityOption>();

        String hlsUrl = "";
        try {
            String rawHls = json.getString("hlsUrl", "");
            if (rawHls != null && rawHls.trim().length() > 0) {
                hlsUrl = Utils.parseUrl(baseUrl, rawHls.trim());
            }
        } catch (JSONException ignored) {}

        String dashUrl = "";
        try {
            String rawDash = json.getString("dashUrl", "");
            if (rawDash != null && rawDash.trim().length() > 0) {
                dashUrl = Utils.parseUrl(baseUrl, rawDash.trim());
            }
        } catch (JSONException ignored) {}

        boolean isLive = false;
        try {
            isLive = json.getBoolean("liveNow", false);
        } catch (JSONException ignored) {}

        JSONArray formatStreams = json.getNullableArray("formatStreams");
        String selectedUrl = null;
        String selectedMime = null;
        if (formatStreams != null) {
            for (int i = 0; i < formatStreams.size(); i++) {
                JSONObject stream;
                try {
                    stream = formatStreams.getObject(i);
                } catch (Exception ignored) {
                    continue;
                }
                if (stream == null) continue;
                String rawUrl = stream.getString("url", "");
                if (rawUrl == null || rawUrl.trim().length() == 0) continue;
                String fullUrl = Utils.parseUrl(baseUrl, rawUrl.trim());
                String qLabel = stream.getString("qualityLabel", "");
                int height = io.github.gohoski.orca.player.PlaybackSource.parseHeightFromLabel(qLabel);
                String label = (qLabel != null && qLabel.trim().length() > 0)
                        ? qLabel.trim()
                        : (height > 0 ? height + "p" : "MP4");
                String type = stream.getString("type", "");
                String mime = io.github.gohoski.orca.player.PlaybackSource.detectMimeType(fullUrl, type);
                qualities.add(new io.github.gohoski.orca.player.PlaybackSource.QualityOption(
                        label, height, fullUrl, mime, false));
            }
            try {
                selectedUrl = Utils.parseUrl(baseUrl, selectBestFormatStream(formatStreams, preferredQuality));
                selectedMime = io.github.gohoski.orca.player.PlaybackSource.detectMimeType(selectedUrl, null);
            } catch (IOException ignored) {}
        }

        // Prefer adaptive HLS for live streams or when muxed streams are unavailable.
        if ((selectedUrl == null || selectedUrl.length() == 0 || isLive) && hlsUrl.length() > 0) {
            selectedUrl = hlsUrl;
            selectedMime = io.github.gohoski.orca.player.PlaybackSource.MIME_HLS;
        } else if ((selectedUrl == null || selectedUrl.length() == 0) && dashUrl.length() > 0) {
            selectedUrl = dashUrl;
            selectedMime = io.github.gohoski.orca.player.PlaybackSource.MIME_DASH;
        }

        if (selectedUrl == null || selectedUrl.length() == 0) {
            throw new IOException("No valid stream URL returned by Invidious instance");
        }

        return new io.github.gohoski.orca.player.PlaybackSource(
                selectedUrl, selectedMime, null, host, false, isLive, qualities);
    }

    /**
     * Selects the best combined MP4 stream from Invidious's formatStreams array.
     */
    static String selectBestFormatStream(JSONArray formatStreams, String preferredQuality) throws IOException {
        if (formatStreams == null || formatStreams.isEmpty()) {
            throw new IOException("No format streams returned by Invidious instance");
        }
        String target = preferredQuality != null ? preferredQuality.replace("p", "").trim() : "360";
        String exactMp4 = null;
        String anyMp4 = null;
        String firstValid = null;

        for (int i = 0; i < formatStreams.size(); i++) {
            JSONObject stream;
            try {
                stream = formatStreams.getObject(i);
            } catch (Exception ignored) {
                continue;
            }
            if (stream == null) continue;
            String url = stream.getString("url", "");
            if (url == null || url.trim().length() == 0) continue;

            if (firstValid == null) {
                firstValid = url;
            }
            String type = stream.getString("type", "");
            String container = stream.getString("container", "");
            String qualityLabel = stream.getString("qualityLabel", "");
            boolean isMp4 = "mp4".equalsIgnoreCase(container)
                    || (type != null && type.toLowerCase(java.util.Locale.US).contains("video/mp4"));
            boolean matches = qualityLabel != null
                    && target.length() > 0
                    && qualityLabel.startsWith(target);

            if (isMp4 && matches) {
                exactMp4 = url;
                break;
            }
            if (isMp4 && anyMp4 == null) {
                anyMp4 = url;
            }
        }

        if (exactMp4 != null) return exactMp4;
        if (anyMp4 != null) return anyMp4;
        if (firstValid != null) return firstValid;
        throw new IOException("No valid stream URL returned by Invidious instance");
    }

    @Override public List<Comment> getComments(String id) throws IOException {
        HttpRequest req = new HttpRequest(baseUrl, "/api/v1/comments/"+id);
        JSONArray arr = JSON.getObject(HttpClient.executeToString(req)).getArray("comments");
        List<Comment> comments = new ArrayList<Comment>();
        for (int i = 0; i < arr.size(); i++) {
            JSONObject j = arr.getObject(i);
            String thumbnail; try {
                thumbnail = Utils.parseUrl(baseUrl + "/ggpht", j.getString("authorThumbnail"));
            } catch (JSONException ignored) {
                try {
                    thumbnail = Utils.parseUrl(baseUrl + "/ggpht", j.getArray("authorThumbnails").getObject(0).getString("url"));
                } catch(Exception ignored2) {thumbnail = null;}
            }
            comments.add(new Comment(j.getString("author"), thumbnail,
                    j.getString("content"), new Date(j.getLong("published") * 1000L), j.getString("authorId")));
        }
        return comments;
    }

    @Override public List<VideoInfo> getRelated(String id) throws IOException {
        HttpRequest req = new HttpRequest(baseUrl, "/api/v1/videos/"+id);
        JSONObject json = JSON.getObject(HttpClient.executeToString(req, HttpClient.VIDEO_TIMEOUT));
        List<VideoInfo> related = new ArrayList<VideoInfo>();
        JSONArray arr = json.getArray("recommendedVideos");
        SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'");
        sdf.setTimeZone(TimeZone.getTimeZone("UTC"));
        for (int i = 0; i < arr.size(); i++) {
            JSONObject j = arr.getObject(i);
            Date published; try {
                published = sdf.parse(j.getString("published"));
            } catch(Exception e) {
                e.printStackTrace(); published = new Date();
            }
            related.add(new VideoInfo(j.getString("videoId"), j.getString("title"),
                    Utils.parseUrl(baseUrl,j.getArray("videoThumbnails").getObject(VIDEO_THUMB).getString("url")),
                    j.getString("author"), null, j.getString("authorId"), Utils.formatDuration(j.getInt("lengthSeconds")),
                    Utils.parseTextCount(j.getString("viewCountText")), published));
        }
        return related;
    }

    @Override
    public String getThumbnail(String id) {
        return baseUrl + "/vi/" + id + "/mqdefault.jpg";
    }

    @Override
    public Channel getChannel(String id) throws IOException {
        if (!id.startsWith("UC")) {
            id = JSON.getArray(HttpClient.executeToString(
                    new HttpRequest.Builder(baseUrl, "/api/v1/search")
                        .addParam("q", id)
                        .addParam("type", "channel").build()
                    ))
                    .getObject(0).getString("authorId");
        }
        HttpRequest req = new HttpRequest(baseUrl, "/api/v1/channels/"+id);
        JSONObject json = JSON.getObject(HttpClient.executeToString(req));
        try {
            if (json.getString("error").length() > 0)
                throw new ContentUnavailableException("Channel unavailable");
        } catch (JSONException ignored) {}
        List<VideoInfo> videos = parseChannelVideos(json.getArray("latestVideos"));
        JSONArray banners = json.getArray("authorBanners");
        String banner = "";
        if (!banners.isEmpty())
            banner = Utils.parseUrl(baseUrl + "/ggpht", banners.getObject(0).getString("url").replace("w2560", "w900"));
        return new Channel(id, json.getString("author"),
                Utils.parseUrl(baseUrl + "/ggpht", json.getArray("authorThumbnails").getObject(AUTHOR_THUMB).getString("url")), banner,
                json.getString("description"), json.getInt("subCount"), videos);
    }

    @Override
    public String getChannelIcon(String id) throws IOException {
        if (id.startsWith("UC")) {
            HttpRequest req = new HttpRequest(baseUrl, "/api/v1/channels/" + id);
            return Utils.parseUrl(baseUrl + "/ggpht", JSON.getObject(HttpClient.executeToString(req)).getArray("authorThumbnails").getObject(AUTHOR_THUMB).getString("url"));
        } else {
            HttpRequest req = new HttpRequest.Builder(baseUrl, "/api/v1/search").addParam("q", id).addParam("type", "channel").build();
            return Utils.parseUrl(baseUrl + "/ggpht", JSON.getArray(HttpClient.executeToString(req)).getObject(0).getArray("authorThumbnails").getObject(AUTHOR_THUMB).getString("url"));
        }
    }

    @Override
    public List<VideoInfo> getChannelVideos(String id, int sort) throws IOException {
        HttpRequest req = new HttpRequest.Builder(baseUrl, "/api/v1/channels/"+id + "/videos")
                .addParam("sort_by", sort == 1 ? "popular" : "newest").build();
        JSONObject json = JSON.getObject(HttpClient.executeToString(req));
        try {
            String error = json.getString("error");
            if (error != null && error.length() > 0 && !Utils.isYouTubeBlockingError(error))
                throw new ContentUnavailableException(error);
        } catch (JSONException ignored) {}
        List<VideoInfo> videos = parseChannelVideos(json.getArray("videos"));
        if (videos.isEmpty()) {
            if (sort == 1) // At this stage, we can't get popular channel videos
                return videos;
            // If the instance can't parse videos from the channel page, we'll use channel playlist instead
            req = new HttpRequest(baseUrl, "/api/v1/playlists/UU" + id.substring(2));
            JSONObject pjson = JSON.getObject(HttpClient.executeToString(req));
            try {
                String error = pjson.getString("error");
                if (error != null && error.length() > 0 && !Utils.isYouTubeBlockingError(error))
                    throw new ContentUnavailableException(error);
            } catch (JSONException ignored) {}
            JSONArray arr = pjson.getArray("videos");
            for (int i = 0; i < arr.size(); i++) {
                JSONObject j = arr.getObject(i);
                videos.add(new VideoInfo(j.getString("videoId"), j.getString("title"),
                        Utils.parseUrl(baseUrl, j.getArray("videoThumbnails").getObject(VIDEO_THUMB).getString("url")),
                        null, null, null, Utils.formatDuration(j.getInt("lengthSeconds")), -1, null));
            }
        }
        return videos;
    }

    @Override
    public io.github.gohoski.orca.data.PagedResult<VideoInfo> getChannelVideosPage(String id, int sort, String pageToken) throws IOException {
        HttpRequest.Builder reqBuilder = new HttpRequest.Builder(baseUrl, "/api/v1/channels/" + id + "/videos")
                .addParam("sort_by", sort == 1 ? "popular" : "newest");
        if (pageToken != null && pageToken.trim().length() > 0) {
            reqBuilder.addParam("continuation", pageToken.trim());
        }
        JSONObject json = JSON.getObject(HttpClient.executeToString(reqBuilder.build()));
        try {
            String error = json.getString("error");
            if (error != null && error.length() > 0 && !Utils.isYouTubeBlockingError(error)) {
                throw new ContentUnavailableException(error);
            }
        } catch (JSONException ignored) {}
        List<VideoInfo> videos = parseChannelVideos(json.getArray("videos"));
        String continuation = json.getString("continuation", "");
        if (continuation == null) continuation = "";
        if (videos.isEmpty() && (pageToken == null || pageToken.trim().length() == 0)) {
            List<VideoInfo> fallback = getChannelVideos(id, sort);
            return new io.github.gohoski.orca.data.PagedResult<VideoInfo>(fallback, "", false, getName());
        }
        return new io.github.gohoski.orca.data.PagedResult<VideoInfo>(
                videos, continuation, continuation.length() > 0 && !videos.isEmpty(), getName());
    }

    private List<VideoInfo> parseChannelVideos(JSONArray arr) {
        List<VideoInfo> videos = new ArrayList<VideoInfo>();
        for (int i = 0; i < arr.size(); i++) {
            try {
                JSONObject j = arr.getObject(i);
                String type = j.getString("type");
                if (type.equals("video"))
                    videos.add(new VideoInfo(j.getString("videoId"), j.getString("title"),
                            Utils.parseUrl(baseUrl, j.getArray("videoThumbnails").getObject(VIDEO_THUMB).getString("url")),
                            null, null, null,
                            Utils.formatDuration(j.getInt("lengthSeconds")), j.getLong("viewCount"), new Date(j.getLong("published") * 1000L)
                    ));
                else if (type.equals("playlist")) { // Sometimes videos can be incorrectly returned as playlists, but still with valid info
                    String videoId = j.getString("playlistId");
                    videos.add(new VideoInfo(videoId, j.getString("title"),
                            baseUrl + "/vi/" + videoId + "/mqdefault.jpg", "", null, null, "", -1, null
                    ));
                } else Log.w("Invidious", "Unknown channel video type " + type);
            } catch(Exception e) { e.printStackTrace(); }
        }
        return videos;
    }

    @Override
    public List<VideoInfo> getRegionalTrending(String regionCode, String category) throws IOException {
        HttpRequest.Builder builder = new HttpRequest.Builder(baseUrl, "/api/v1/trending");
        if (regionCode != null && regionCode.trim().length() == 2) {
            builder.addParam("region", regionCode.trim().toUpperCase(java.util.Locale.US));
        }
        String typeParam = mapCategoryToInvidiousType(category);
        if (typeParam != null) {
            builder.addParam("type", typeParam);
        }
        JSONArray json = JSON.getArray(HttpClient.executeToString(builder.build()));
        List<VideoInfo> videos = new ArrayList<VideoInfo>();
        for (int i = 0; i < json.size(); i++) {
            VideoInfo info = parseInvidiousVideoObject(json.getObject(i));
            if (info != null) {
                videos.add(info);
            }
        }
        return videos;
    }

    @Override
    public List<VideoInfo> searchSorted(String query, String sortBy, String regionCode) throws IOException {
        return searchSortedPage(query, sortBy, regionCode, 1);
    }

    @Override
    public List<VideoInfo> searchSortedPage(String query, String sortBy, String regionCode, int page) throws IOException {
        HttpRequest.Builder builder = new HttpRequest.Builder(baseUrl, "/api/v1/search")
                .addParam("q", query != null ? query : "")
                .addParam("type", "video")
                .addParam("page", String.valueOf(Math.max(1, page)));
        if (SORT_NEWEST.equals(sortBy)) {
            builder.addParam("sort_by", "upload_date");
        } else if (SORT_MOST_VIEWED.equals(sortBy)) {
            builder.addParam("sort_by", "view_count");
        } else {
            builder.addParam("sort_by", "relevance");
        }
        if (regionCode != null && regionCode.trim().length() == 2) {
            builder.addParam("region", regionCode.trim().toUpperCase(java.util.Locale.US));
        }
        JSONArray json = JSON.getArray(HttpClient.executeToString(builder.build()));
        List<VideoInfo> videos = new ArrayList<VideoInfo>();
        for (int i = 0; i < json.size(); i++) {
            VideoInfo info = parseInvidiousVideoObject(json.getObject(i));
            if (info != null) {
                videos.add(info);
            }
        }
        return videos;
    }

    @Override
    public List<ShortVideoItem> getShortsCandidates(String regionCode, int page) throws IOException {
        List<ShortVideoItem> candidates = new ArrayList<ShortVideoItem>();
        IOException lastError = null;
        if (page <= 1) {
            try {
                HttpRequest.Builder trendBuilder = new HttpRequest.Builder(baseUrl, "/api/v1/trending");
                if (regionCode != null && regionCode.trim().length() == 2) {
                    trendBuilder.addParam("region", regionCode.trim().toUpperCase(java.util.Locale.US));
                }
                JSONArray trendJson = JSON.getArray(HttpClient.executeToString(trendBuilder.build()));
                candidates.addAll(parseShortsArray(trendJson, false, regionCode));
            } catch (IOException e) {
                lastError = e;
            } catch (Exception ignored) {}
        }

        String[] shortQueries = new String[] { "#shorts", "#youtubeshorts", "trending shorts", "viral shorts" };
        String query = shortQueries[(Math.max(1, page) - 1) % shortQueries.length];
        int providerPage = ((Math.max(1, page) - 1) / shortQueries.length) + 1;
        boolean searchSucceeded = false;

        if (regionCode != null && regionCode.trim().length() == 2) {
            try {
                List<ShortVideoItem> regionalSearch = fetchShortsSearch(query, providerPage, regionCode.trim().toUpperCase(java.util.Locale.US));
                candidates.addAll(regionalSearch);
                searchSucceeded = !regionalSearch.isEmpty();
            } catch (IOException e) {
                lastError = e;
            } catch (Exception ignored) {}
        }

        if (!searchSucceeded) {
            try {
                candidates.addAll(fetchShortsSearch(query, providerPage, null));
                searchSucceeded = true;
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

    private List<ShortVideoItem> fetchShortsSearch(String query, int providerPage, String regionUpper) throws IOException {
        HttpRequest.Builder searchBuilder = new HttpRequest.Builder(baseUrl, "/api/v1/search")
                .addParam("q", query)
                .addParam("type", "video")
                .addParam("page", String.valueOf(providerPage));
        if (regionUpper != null && regionUpper.length() == 2) {
            searchBuilder.addParam("region", regionUpper);
        }
        JSONArray searchJson = JSON.getArray(HttpClient.executeToString(searchBuilder.build()));
        return parseShortsArray(searchJson, true, regionUpper != null ? regionUpper : "GLOBAL");
    }

    List<ShortVideoItem> parseShortsArray(JSONArray array, boolean fromTargetedQuery, String regionCode) {
        List<ShortVideoItem> parsed = new ArrayList<ShortVideoItem>();
        if (array == null) return parsed;
        for (int i = 0; i < array.size(); i++) {
            JSONObject j;
            try {
                j = array.getObject(i);
            } catch (Exception ignored) {
                continue;
            }
            if (j == null) continue;
            VideoInfo info = parseInvidiousVideoObject(j);
            String type = j.getString("type", "");
            boolean explicitFlag = j.getBoolean("isShort", false)
                    || "shortVideo".equalsIgnoreCase(type)
                    || "short".equalsIgnoreCase(type);
            String itemUrl = j.getString("url", "");
            ShortVideoItem verified = ShortsDetector.verifyCandidate(
                    info, explicitFlag, itemUrl, fromTargetedQuery, regionCode, getName());
            if (verified != null) {
                parsed.add(verified);
            }
        }
        return parsed;
    }

    private String mapCategoryToInvidiousType(String category) {
        if (CATEGORY_MUSIC.equals(category)) return "Music";
        if (CATEGORY_GAMING.equals(category)) return "Gaming";
        if (CATEGORY_MOVIES.equals(category)) return "Movies";
        return "Default";
    }

    private VideoInfo parseInvidiousVideoObject(JSONObject j) {
        if (j == null) return null;
        String type = j.getString("type", "video");
        if (!"video".equals(type) && !"shortVideo".equals(type) && type.length() > 0) {
            return null;
        }
        String videoId = j.getString("videoId", "");
        if (videoId.length() == 0) return null;

        String thumbUrl = getThumbnail(videoId);
        try {
            JSONArray thumbs = j.getArray("videoThumbnails", null);
            if (thumbs != null && !thumbs.isEmpty()) {
                int idx = Math.min(VIDEO_THUMB, thumbs.size() - 1);
                String rawThumb = thumbs.getObject(idx).getString("url", "");
                if (rawThumb.length() > 0) {
                    thumbUrl = Utils.parseUrl(baseUrl, rawThumb);
                }
            }
        } catch (Exception ignored) {}

        String authorThumb = "";
        try {
            JSONArray aThumbs = j.getArray("authorThumbnails", null);
            if (aThumbs != null && !aThumbs.isEmpty()) {
                int idx = Math.min(AUTHOR_THUMB, aThumbs.size() - 1);
                String rawAuthor = aThumbs.getObject(idx).getString("url", "");
                if (rawAuthor.length() > 0) {
                    authorThumb = Utils.parseUrl(baseUrl + "/ggpht", rawAuthor);
                }
            }
        } catch (Exception ignored) {}

        long publishedSec = j.getLong("published", 0L);
        Date published = publishedSec > 0 ? new Date(publishedSec * 1000L) : null;
        long views = j.getLong("viewCount", -1L);
        if (views < 0) {
            String viewText = j.getString("viewCountText", "");
            if (viewText.length() > 0) {
                views = Utils.parseTextCount(viewText);
            }
        }
        int lengthSec = j.getInt("lengthSeconds", 0);
        return new VideoInfo(
                videoId,
                j.getString("title", ""),
                thumbUrl,
                j.getString("author", ""),
                authorThumb,
                j.getString("authorId", ""),
                Utils.formatDuration(lengthSec),
                views,
                published
        );
    }
}
