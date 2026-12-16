/*
 * ORCA — Android Video Client (based on notPipe)
 * Copyright © 2026 Malek Hassan Ashour. Licensed under GPL-3.0-only.
 * SPDX-License-Identifier: GPL-3.0-only
 */
package io.github.gohoski.orca.discovery;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import io.github.gohoski.orca.data.VideoInfo;
import io.github.gohoski.orca.db.OrcaDatabaseManager;

/**
 * Deterministic local behavioral video ranker.
 * Computes additive preference weights purely from on-device SQLite records
 * (watch completion, explicit interactions, search tokens, and subscribed channels).
 * When no behavioral data exists yet, input ordering is preserved untouched.
 */
public final class RecommendationRanker {

    public static class UserBehaviorProfile {
        public final Map<String, Float> channelAffinity;
        public final Map<String, Float> categoryAffinity;
        public final Map<String, Float> videoInteractionScore;
        public final Set<String> dislikedVideoIds;
        public final Set<String> watchedVideoIds;
        public final Set<String> searchTokens;
        public final Set<String> subscribedChannelIds;

        public UserBehaviorProfile(
                Map<String, Float> channelAffinity,
                Map<String, Float> categoryAffinity,
                Map<String, Float> videoInteractionScore,
                Set<String> dislikedVideoIds,
                Set<String> watchedVideoIds,
                Set<String> searchTokens,
                Set<String> subscribedChannelIds) {
            this.channelAffinity = channelAffinity;
            this.categoryAffinity = categoryAffinity;
            this.videoInteractionScore = videoInteractionScore;
            this.dislikedVideoIds = dislikedVideoIds;
            this.watchedVideoIds = watchedVideoIds;
            this.searchTokens = searchTokens;
            this.subscribedChannelIds = subscribedChannelIds;
        }

        public boolean isEmpty() {
            return channelAffinity.isEmpty()
                    && categoryAffinity.isEmpty()
                    && videoInteractionScore.isEmpty()
                    && dislikedVideoIds.isEmpty()
                    && watchedVideoIds.isEmpty()
                    && searchTokens.isEmpty()
                    && subscribedChannelIds.isEmpty();
        }
    }

    private RecommendationRanker() {}

    public static UserBehaviorProfile buildProfile(
            List<OrcaDatabaseManager.WatchHistoryEntry> watchHistory,
            List<OrcaDatabaseManager.InteractionEntry> interactions,
            List<String> recentSearches,
            Set<String> subscribedChannels) {
        Map<String, Float> channelAffinity = new HashMap<String, Float>();
        Map<String, Float> categoryAffinity = new HashMap<String, Float>();
        Map<String, Float> videoInteractionScore = new HashMap<String, Float>();
        Set<String> disliked = new HashSet<String>();
        Set<String> watched = new HashSet<String>();
        Set<String> tokens = new HashSet<String>();
        Set<String> subs = new HashSet<String>();

        if (subscribedChannels != null) {
            for (String ch : subscribedChannels) {
                if (ch != null && ch.trim().length() > 0) {
                    subs.add(ch.trim().toLowerCase(Locale.US));
                }
            }
        }

        if (watchHistory != null) {
            for (int i = 0; i < watchHistory.size(); i++) {
                OrcaDatabaseManager.WatchHistoryEntry entry = watchHistory.get(i);
                if (entry == null) continue;
                if (entry.videoId != null) watched.add(entry.videoId);
                float weight = 0f;
                if (entry.completionPercentage >= 70f) {
                    weight = 3.0f;
                } else if (entry.completionPercentage >= 35f || entry.watchDurationSeconds >= 30) {
                    weight = 1.5f;
                } else if (entry.watchDurationSeconds > 0 && entry.watchDurationSeconds < 10) {
                    weight = -0.5f;
                }
                if (weight != 0f) {
                    addWeight(channelAffinity, entry.channel, weight);
                    addWeight(categoryAffinity, entry.category, weight);
                }
            }
        }

        if (interactions != null) {
            for (int i = 0; i < interactions.size(); i++) {
                OrcaDatabaseManager.InteractionEntry entry = interactions.get(i);
                if (entry == null || entry.videoId == null) continue;
                float delta = 0f;
                if (OrcaDatabaseManager.INTERACTION_LIKE.equals(entry.interactionType)) {
                    delta = 3.5f;
                } else if (OrcaDatabaseManager.INTERACTION_SHARE.equals(entry.interactionType)) {
                    delta = 4.0f;
                } else if (OrcaDatabaseManager.INTERACTION_SAVE.equals(entry.interactionType)) {
                    delta = 3.0f;
                } else if (OrcaDatabaseManager.INTERACTION_SUBSCRIBE.equals(entry.interactionType)) {
                    delta = 5.0f;
                } else if (OrcaDatabaseManager.INTERACTION_DISLIKE.equals(entry.interactionType)) {
                    delta = -8.0f;
                    disliked.add(entry.videoId);
                }
                if (delta != 0f) {
                    addWeight(videoInteractionScore, entry.videoId, delta);
                    addWeight(channelAffinity, entry.channel, delta * 0.6f);
                    addWeight(categoryAffinity, entry.category, delta * 0.5f);
                }
            }
        }

        if (recentSearches != null) {
            for (int i = 0; i < recentSearches.size(); i++) {
                String q = recentSearches.get(i);
                if (q == null) continue;
                String[] parts = q.toLowerCase(Locale.US).split("\\s+");
                for (int p = 0; p < parts.length; p++) {
                    String token = parts[p].trim();
                    if (token.length() >= 3) {
                        tokens.add(token);
                    }
                }
            }
        }

        return new UserBehaviorProfile(
                channelAffinity,
                categoryAffinity,
                videoInteractionScore,
                disliked,
                watched,
                tokens,
                subs
        );
    }

    public static List<VideoInfo> rankVideos(
            List<VideoInfo> candidates,
            final String feedCategory,
            final UserBehaviorProfile profile) {
        if (candidates == null || candidates.size() <= 1 || profile == null || profile.isEmpty()) {
            return candidates != null ? new ArrayList<VideoInfo>(candidates) : new ArrayList<VideoInfo>();
        }

        final int count = candidates.size();
        final List<ScoredVideo> scored = new ArrayList<ScoredVideo>(count);
        for (int i = 0; i < count; i++) {
            VideoInfo v = candidates.get(i);
            if (v == null) continue;
            float basePositionScore = (count - i) / (float) count * 2.0f;
            float behaviorScore = scoreVideo(v, feedCategory, profile);
            scored.add(new ScoredVideo(v, i, basePositionScore + behaviorScore));
        }

        Collections.sort(scored, new Comparator<ScoredVideo>() {
            @Override
            public int compare(ScoredVideo a, ScoredVideo b) {
                int cmp = Float.compare(b.score, a.score);
                return cmp != 0 ? cmp : Integer.compare(a.originalIndex, b.originalIndex);
            }
        });

        List<VideoInfo> result = new ArrayList<VideoInfo>(scored.size());
        for (int i = 0; i < scored.size(); i++) {
            result.add(scored.get(i).video);
        }
        return result;
    }

    public static float scoreVideo(VideoInfo video, String feedCategory, UserBehaviorProfile profile) {
        if (video == null || profile == null) return 0f;
        float score = 0f;

        if (video.id != null) {
            if (profile.dislikedVideoIds.contains(video.id)) {
                score -= 10.0f;
            }
            Float vidWeight = profile.videoInteractionScore.get(video.id);
            if (vidWeight != null) {
                score += vidWeight;
            }
            if (profile.watchedVideoIds.contains(video.id)) {
                score -= 0.75f; // slight novelty decay so unwatched items surface cleanly
            }
        }

        if (video.channelId != null && profile.subscribedChannelIds.contains(video.channelId.toLowerCase(Locale.US))) {
            score += 4.5f;
        }
        if (video.channel != null) {
            Float chWeight = profile.channelAffinity.get(video.channel.trim().toLowerCase(Locale.US));
            if (chWeight != null) {
                score += Math.min(6.0f, Math.max(-4.0f, chWeight));
            }
        }
        if (feedCategory != null) {
            Float catWeight = profile.categoryAffinity.get(feedCategory.trim().toLowerCase(Locale.US));
            if (catWeight != null) {
                score += Math.min(4.0f, Math.max(-2.0f, catWeight * 0.5f));
            }
        }

        if (!profile.searchTokens.isEmpty() && video.title != null) {
            String lowerTitle = video.title.toLowerCase(Locale.US);
            int matches = 0;
            for (String token : profile.searchTokens) {
                if (lowerTitle.contains(token)) {
                    matches++;
                    if (matches >= 3) break;
                }
            }
            score += matches * 1.5f;
        }

        return score;
    }

    private static void addWeight(Map<String, Float> map, String key, float delta) {
        if (key == null) return;
        String norm = key.trim().toLowerCase(Locale.US);
        if (norm.length() == 0) return;
        Float cur = map.get(norm);
        map.put(norm, (cur != null ? cur : 0f) + delta);
    }

    private static final class ScoredVideo {
        final VideoInfo video;
        final int originalIndex;
        final float score;

        ScoredVideo(VideoInfo video, int originalIndex, float score) {
            this.video = video;
            this.originalIndex = originalIndex;
            this.score = score;
        }
    }
}
