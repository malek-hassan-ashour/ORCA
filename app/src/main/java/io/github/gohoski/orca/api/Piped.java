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
class Piped implements Metadata, VideoStream, RegionalMetadata {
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
        JSONArray arr = JSON.getObject(HttpClient.executeToString(req)).getArray("items");
        List<VideoInfo> videos = new ArrayList<VideoInfo>();
        for (int i = 0; i < arr.size(); i++) {
            JSONObject j = arr.getObject(i);
            String videoId = j.getString("url").substring(9);
            videos.add(new VideoInfo(videoId, j.getString("title"),
                    getThumbnail(videoId), j.getString("uploaderName"),
                    Utils.parseUrl(proxyUrl, replaceAll(j.getString("uploaderAvatar"), "-no-rw?host=", "-no-rj?host=") + "&rewrite=false"),
                    j.getString("uploaderUrl").substring(9), Utils.formatDuration(j.getInt("duration")),
                    j.getLong("views"), new Date(j.getLong("uploaded"))));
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
            String error = json.getString("error"), message = json.getString("message");
            Log.e("Piped", error);
            if (error.length() > 0 && !Utils.isYouTubeBlockingError(message)) {
                throw new ContentUnavailableException(message);
            }
        } catch (JSONException ignored) {}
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
        JSONArray videoStreams = json.getArray("videoStreams");
        return new Video(id, json.getString("title"), getThumbnail(id),
                json.getString("uploader"), Utils.parseUrl(proxyUrl, replaceAll(json.getString("uploaderAvatar"), "-no-rw?host=", "-no-rj?host=") + "&rewrite=false"),
                json.getString("uploaderUrl").substring(9), json.getInt("duration"), json.getLong("views"),
                new Date(json.getLong("uploaded")), Utils.cleanHtml(json.getString("description")), json.getInt("likes"), json.getInt("uploaderSubscriberCount"),
                Utils.parseUrl(proxyUrl, videoStreams.getObject(videoStreams.size()-1).getString("url")), related, null);
    }

    @Override
    public String getVideoUrl(String id, String ignored, int ignored2) throws IOException {
        HttpRequest req = new HttpRequest(baseUrl, "/streams/" + id);
        JSONArray videoStreams = JSON.getObject(HttpClient.executeToString(req)).getArray("videoStreams");
        return Utils.parseUrl(proxyUrl, videoStreams.getObject(videoStreams.size()-1).getString("url"));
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
        return proxyUrl + "/vi/" + id + "/mqdefault.jpg?host=i.ytimg.com&rewrite=false";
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
        if (page <= 1) {
            try {
                HttpRequest.Builder trendBuilder = new HttpRequest.Builder(baseUrl, "/trending");
                if (regionCode != null && regionCode.trim().length() == 2) {
                    trendBuilder.addParam("region", regionCode.trim().toUpperCase(java.util.Locale.US));
                }
                JSONArray arr = JSON.getArray(HttpClient.executeToString(trendBuilder.build()));
                for (int i = 0; i < arr.size(); i++) {
                    JSONObject j = arr.getObject(i);
                    VideoInfo info = parsePipedItem(j);
                    boolean explicitFlag = j.getBoolean("isShort", false);
                    String url = j.getString("url", "");
                    ShortVideoItem verified = ShortsDetector.verifyCandidate(
                            info, explicitFlag, url, false, regionCode, getName());
                    if (verified != null) {
                        candidates.add(verified);
                    }
                }
            } catch (Exception ignored) {}
        }

        HttpRequest searchReq = new HttpRequest.Builder(baseUrl, "/search")
                .addParam("q", page > 1 ? "#youtubeshorts" : "#shorts")
                .addParam("filter", "videos")
                .build();
        JSONArray items = JSON.getObject(HttpClient.executeToString(searchReq)).getArray("items");
        for (int i = 0; i < items.size(); i++) {
            JSONObject j = items.getObject(i);
            VideoInfo info = parsePipedItem(j);
            boolean explicitFlag = j.getBoolean("isShort", false);
            String url = j.getString("url", "");
            ShortVideoItem verified = ShortsDetector.verifyCandidate(
                    info, explicitFlag, url, true, regionCode, getName());
            if (verified != null) {
                candidates.add(verified);
            }
        }
        return ShortsDetector.deduplicate(candidates);
    }

    private VideoInfo parsePipedItem(JSONObject j) {
        if (j == null) return null;
        String url = j.getString("url", "");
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

    private static String extractVideoIdFromPipedUrl(String url) {
        if (url == null) return "";
        int idx = url.indexOf("v=");
        if (idx >= 0) {
            int amp = url.indexOf('&', idx + 2);
            return amp >= 0 ? url.substring(idx + 2, amp) : url.substring(idx + 2);
        }
        int shortsIdx = url.indexOf("/shorts/");
        if (shortsIdx >= 0) {
            String rest = url.substring(shortsIdx + 8);
            int q = rest.indexOf('?');
            return q >= 0 ? rest.substring(0, q) : rest;
        }
        return url.length() > 9 ? url.substring(9) : "";
    }
}