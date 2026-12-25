/*
 * ORCA — Android Video Client
 * Copyright © 2026 Malek Hassan Ashour. Licensed under GPL-3.0-only.
 * SPDX-License-Identifier: GPL-3.0-only
 */
package io.github.gohoski.orca.intelligence;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import io.github.gohoski.orca.data.VideoInfo;
import io.github.gohoski.orca.db.OrcaDatabaseManager;

/**
 * Composes personalized, non-empty, duplicate-free feed sections for ORCA Home:
 * For You, Following, Because You Watch, Continue Exploring, and Recent Activity.
 */
public class FeedComposer {
    public enum SectionType {
        FOR_YOU,
        FOLLOWING,
        BECAUSE_YOU_WATCH,
        CONTINUE_EXPLORING,
        RECENT_ACTIVITY
    }

    public static class FeedSection {
        public final SectionType type;
        public final String topicHint;
        public final List<VideoInfo> videos;

        public FeedSection(SectionType type, String topicHint, List<VideoInfo> videos) {
            this.type = type;
            this.topicHint = topicHint != null ? topicHint : "";
            this.videos = videos != null ? videos : new ArrayList<VideoInfo>();
        }
    }

    private static final int MAX_FOLLOWING = 12;
    private static final int MAX_FOR_YOU = 20;
    private static final int MAX_BECAUSE = 12;
    private static final int MAX_EXPLORE = 20;
    private static final int MAX_RECENT = 8;

    private final OrcaDatabaseManager dbManager;
    private final IntelligenceEngine engine;
    private final InterestProfiler profiler;

    public FeedComposer(OrcaDatabaseManager dbManager) {
        this.dbManager = dbManager;
        this.engine = new IntelligenceEngine(dbManager);
        this.profiler = new InterestProfiler(dbManager);
    }

    /**
     * Composes all non-empty sections without repeating the same videoId across sections.
     */
    public List<FeedSection> compose(List<VideoInfo> discoveryCandidates, List<VideoInfo> subscriptionVideos) {
        long now = System.currentTimeMillis();
        IntelligenceEngine.RankingContext ctx = engine.buildContext(now);
        List<OrcaDatabaseManager.InterestProfileEntry> topTopics = profiler.getTopTopics(3, now);
        List<OrcaDatabaseManager.WatchHistoryEntry> history = dbManager != null
                ? dbManager.getRecentWatchHistory(MAX_RECENT)
                : new ArrayList<OrcaDatabaseManager.WatchHistoryEntry>();
        return compose(discoveryCandidates, subscriptionVideos, ctx, topTopics, history);
    }

    public List<FeedSection> compose(
            List<VideoInfo> discoveryCandidates,
            List<VideoInfo> subscriptionVideos,
            IntelligenceEngine.RankingContext ctx,
            List<OrcaDatabaseManager.InterestProfileEntry> topTopics,
            List<OrcaDatabaseManager.WatchHistoryEntry> recentHistory) {
        List<FeedSection> sections = new ArrayList<FeedSection>();
        Set<String> usedIds = new HashSet<String>();

        List<VideoInfo> safeDiscovery = discoveryCandidates != null ? discoveryCandidates : new ArrayList<VideoInfo>();
        List<VideoInfo> safeSubs = subscriptionVideos != null ? subscriptionVideos : new ArrayList<VideoInfo>();

        // 1. FOR YOU — blend of discovery + subscriptions ranked by IntelligenceEngine
        List<VideoInfo> blended = new ArrayList<VideoInfo>(safeDiscovery);
        blended.addAll(safeSubs);
        List<VideoInfo> rankedAll = engine.rank(blended, ctx);
        List<VideoInfo> forYou = takeUnique(rankedAll, usedIds, MAX_FOR_YOU);
        if (!forYou.isEmpty()) {
            sections.add(new FeedSection(SectionType.FOR_YOU, "", forYou));
        }

        // 2. FOLLOWING — latest videos from active subscriptions
        List<VideoInfo> following = takeUnique(ContentSyncManager.dedupeAndSortVideos(safeSubs), usedIds, MAX_FOLLOWING);
        if (!following.isEmpty()) {
            sections.add(new FeedSection(SectionType.FOLLOWING, "", following));
        }

        // 3. BECAUSE YOU WATCH — videos matching user's strongest topic
        if (topTopics != null && !topTopics.isEmpty()) {
            OrcaDatabaseManager.InterestProfileEntry bestTopic = topTopics.get(0);
            String targetKey = bestTopic.topicKey.startsWith(InterestProfiler.PREFIX_TOPIC)
                    ? bestTopic.topicKey.substring(InterestProfiler.PREFIX_TOPIC.length())
                    : bestTopic.topicKey;
            List<VideoInfo> topicMatches = new ArrayList<VideoInfo>();
            for (int i = 0; i < rankedAll.size(); i++) {
                VideoInfo v = rankedAll.get(i);
                if (usedIds.contains(v.id)) continue;
                Map<String, String> vTopics = InterestProfiler.extractTopics(v.title, null);
                if (vTopics.containsKey(targetKey)) {
                    topicMatches.add(v);
                    if (topicMatches.size() >= MAX_BECAUSE) break;
                }
            }
            List<VideoInfo> picked = takeUnique(topicMatches, usedIds, MAX_BECAUSE);
            if (!picked.isEmpty()) {
                sections.add(new FeedSection(SectionType.BECAUSE_YOU_WATCH, bestTopic.topicLabel, picked));
            }
        }

        // 4. CONTINUE EXPLORING — diverse non-subscribed discovery items
        List<VideoInfo> exploreCandidates = new ArrayList<VideoInfo>();
        for (int i = 0; i < rankedAll.size(); i++) {
            VideoInfo v = rankedAll.get(i);
            if (usedIds.contains(v.id)) continue;
            if (v.channelId != null && ctx.subscribedChannelIds.contains(v.channelId.trim())) continue;
            exploreCandidates.add(v);
        }
        List<VideoInfo> exploring = takeUnique(exploreCandidates, usedIds, MAX_EXPLORE);
        if (!exploring.isEmpty()) {
            sections.add(new FeedSection(SectionType.CONTINUE_EXPLORING, "", exploring));
        }

        // 5. RECENT ACTIVITY — lightweight metadata entries derived from real local watch history
        if (recentHistory != null && !recentHistory.isEmpty()) {
            List<VideoInfo> recentVideos = new ArrayList<VideoInfo>();
            for (int i = 0; i < recentHistory.size() && recentVideos.size() < MAX_RECENT; i++) {
                OrcaDatabaseManager.WatchHistoryEntry h = recentHistory.get(i);
                if (h == null || h.videoId == null || h.videoId.trim().length() == 0) continue;
                if (h.title == null || h.title.trim().length() == 0) continue;
                if (usedIds.contains(h.videoId)) continue;
                recentVideos.add(new VideoInfo(
                        h.videoId,
                        h.title,
                        "",
                        h.channel != null ? h.channel : "",
                        "",
                        "",
                        "",
                        -1L,
                        h.watchedAt > 0L ? new java.util.Date(h.watchedAt) : null
                ));
            }
            List<VideoInfo> pickedRecent = takeUnique(recentVideos, usedIds, MAX_RECENT);
            if (!pickedRecent.isEmpty()) {
                sections.add(new FeedSection(SectionType.RECENT_ACTIVITY, "", pickedRecent));
            }
        }

        return sections;
    }

    /**
     * Flattens composed sections into a single duplicate-free video list suitable for legacy adapters.
     */
    public static List<VideoInfo> flattenUnique(List<FeedSection> sections) {
        List<VideoInfo> out = new ArrayList<VideoInfo>();
        Set<String> seen = new HashSet<String>();
        if (sections == null) return out;
        for (int i = 0; i < sections.size(); i++) {
            FeedSection section = sections.get(i);
            if (section == null || section.videos == null) continue;
            for (int j = 0; j < section.videos.size(); j++) {
                VideoInfo v = section.videos.get(j);
                if (v == null || v.id == null) continue;
                if (seen.add(v.id)) {
                    out.add(v);
                }
            }
        }
        return out;
    }

    private static List<VideoInfo> takeUnique(List<VideoInfo> source, Set<String> usedIds, int max) {
        List<VideoInfo> picked = new ArrayList<VideoInfo>();
        if (source == null || source.isEmpty()) return picked;
        for (int i = 0; i < source.size() && picked.size() < max; i++) {
            VideoInfo v = source.get(i);
            if (v == null || v.id == null || v.id.trim().length() == 0) continue;
            if (usedIds.add(v.id.trim())) {
                picked.add(v);
            }
        }
        return picked;
    }
}
