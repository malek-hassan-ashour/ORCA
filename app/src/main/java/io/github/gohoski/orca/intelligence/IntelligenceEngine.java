/*
 * ORCA — Android Video Client
 * Copyright © 2026 Malek Hassan Ashour. Licensed under GPL-3.0-only.
 * SPDX-License-Identifier: GPL-3.0-only
 */
package io.github.gohoski.orca.intelligence;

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
 * Advanced local Recommendation Engine for ORCA v1.3.0.
 * Score = 0.30*S + 0.25*I + 0.20*R + 0.15*Q + 0.10*D (normalized 0..100).
 * Missing signals default to neutral (50.0) rather than zero-penalizing items.
 */
public class IntelligenceEngine {
    public static final double WEIGHT_SUBSCRIPTION = 0.30;
    public static final double WEIGHT_INTEREST = 0.25;
    public static final double WEIGHT_RECENCY = 0.20;
    public static final double WEIGHT_QUALITY = 0.15;
    public static final double WEIGHT_DIVERSITY = 0.10;

    public static final double NEUTRAL_SCORE = 50.0;
    public static final double WATCHED_DEMOTION = 22.0;
    public static final double DISLIKED_DEMOTION = 45.0;
    public static final int MAX_CONSECUTIVE_PER_CHANNEL = 2;

    private static final double MS_PER_HOUR = 60.0 * 60.0 * 1000.0;

    public static class ScoredVideoInfo {
        public final VideoInfo video;
        public final double score;
        public final double subscriptionScore;
        public final double interestScore;
        public final double recencyScore;
        public final double qualityScore;
        public final double diversityScore;

        public ScoredVideoInfo(
                VideoInfo video,
                double score,
                double subscriptionScore,
                double interestScore,
                double recencyScore,
                double qualityScore,
                double diversityScore) {
            this.video = video;
            this.score = score;
            this.subscriptionScore = subscriptionScore;
            this.interestScore = interestScore;
            this.recencyScore = recencyScore;
            this.qualityScore = qualityScore;
            this.diversityScore = diversityScore;
        }
    }

    public static class RankingContext {
        public final Set<String> subscribedChannelIds;
        public final Set<String> excludedChannelIds;
        public final Set<String> watchedVideoInfoIds;
        public final Set<String> dislikedVideoInfoIds;
        public final Map<String, Double> decayedAffinities;
        public final long nowMs;

        public RankingContext(
                Set<String> subscribedChannelIds,
                Set<String> excludedChannelIds,
                Set<String> watchedVideoInfoIds,
                Set<String> dislikedVideoInfoIds,
                Map<String, Double> decayedAffinities,
                long nowMs) {
            this.subscribedChannelIds = subscribedChannelIds != null ? subscribedChannelIds : Collections.<String>emptySet();
            this.excludedChannelIds = excludedChannelIds != null ? excludedChannelIds : Collections.<String>emptySet();
            this.watchedVideoInfoIds = watchedVideoInfoIds != null ? watchedVideoInfoIds : Collections.<String>emptySet();
            this.dislikedVideoInfoIds = dislikedVideoInfoIds != null ? dislikedVideoInfoIds : Collections.<String>emptySet();
            this.decayedAffinities = decayedAffinities != null ? decayedAffinities : Collections.<String, Double>emptyMap();
            this.nowMs = nowMs > 0L ? nowMs : System.currentTimeMillis();
        }

        public boolean isColdStart() {
            return subscribedChannelIds.isEmpty() && decayedAffinities.isEmpty();
        }
    }

    private final OrcaDatabaseManager dbManager;
    private final InterestProfiler profiler;

    public IntelligenceEngine(OrcaDatabaseManager dbManager) {
        this.dbManager = dbManager;
        this.profiler = new InterestProfiler(dbManager);
    }

    public RankingContext buildContext(long nowMs) {
        if (dbManager == null) {
            return new RankingContext(null, null, null, null, null, nowMs);
        }
        return new RankingContext(
                dbManager.getActiveSubscribedChannelIds(),
                dbManager.getExcludedChannelIds(),
                dbManager.getWatchedVideoIds(),
                dbManager.getDislikedVideoIds(),
                profiler.getDecayedAffinityMap(nowMs),
                nowMs
        );
    }

    /**
     * Ranks candidate videos from the current local database context.
     */
    public List<VideoInfo> rank(List<VideoInfo> candidates) {
        return rank(candidates, buildContext(System.currentTimeMillis()));
    }

    /**
     * Ranks candidate videos deterministically using an explicit RankingContext.
     */
    public List<VideoInfo> rank(List<VideoInfo> candidates, RankingContext ctx) {
        List<ScoredVideoInfo> scored = scoreCandidates(candidates, ctx);
        return applyDiversityOrder(scored);
    }

    public List<ScoredVideoInfo> scoreCandidates(List<VideoInfo> candidates, RankingContext ctx) {
        List<ScoredVideoInfo> scored = new ArrayList<ScoredVideoInfo>();
        if (candidates == null || candidates.isEmpty()) {
            return scored;
        }
        RankingContext safeCtx = ctx != null ? ctx : new RankingContext(null, null, null, null, null, System.currentTimeMillis());
        Set<String> seenVideoInfoIds = new HashSet<String>();
        Map<String, Integer> channelCandidateCounts = new HashMap<String, Integer>();

        for (int i = 0; i < candidates.size(); i++) {
            VideoInfo v = candidates.get(i);
            if (v == null || v.id == null || v.id.trim().length() == 0) continue;
            String vid = v.id.trim();
            if (!seenVideoInfoIds.add(vid)) continue;
            if (isChannelExcluded(v, safeCtx.excludedChannelIds)) continue;

            String chKey = channelKeyOf(v);
            int seenChCount = 0;
            if (chKey.length() > 0) {
                Integer prev = channelCandidateCounts.get(chKey);
                seenChCount = prev != null ? prev : 0;
                channelCandidateCounts.put(chKey, seenChCount + 1);
            }

            double sScore = computeSubscriptionScore(v, safeCtx);
            double iScore = safeCtx.isColdStart() ? NEUTRAL_SCORE : profiler.computeVideoInfoAffinityScore(v, safeCtx.decayedAffinities);
            double rScore = computeRecencyScore(v, safeCtx.nowMs);
            double qScore = computeQualityScore(v);
            double dScore = computeDiversityScore(seenChCount);

            double total;
            if (safeCtx.isColdStart()) {
                // Cold-start balances freshness, quality, and diversity gracefully without penalizing missing history
                total = 0.40 * rScore + 0.35 * qScore + 0.25 * dScore;
            } else {
                total = WEIGHT_SUBSCRIPTION * sScore
                        + WEIGHT_INTEREST * iScore
                        + WEIGHT_RECENCY * rScore
                        + WEIGHT_QUALITY * qScore
                        + WEIGHT_DIVERSITY * dScore;
            }

            if (safeCtx.watchedVideoInfoIds.contains(vid)) {
                total -= WATCHED_DEMOTION;
            }
            if (safeCtx.dislikedVideoInfoIds.contains(vid)) {
                total -= DISLIKED_DEMOTION;
            }

            total = Math.max(0.0, Math.min(100.0, total));
            scored.add(new ScoredVideoInfo(v, total, sScore, iScore, rScore, qScore, dScore));
        }

        Collections.sort(scored, new Comparator<ScoredVideoInfo>() {
            @Override
            public int compare(ScoredVideoInfo a, ScoredVideoInfo b) {
                return Double.compare(b.score, a.score);
            }
        });
        return scored;
    }

    /**
     * Reorders scored videos so no more than MAX_CONSECUTIVE_PER_CHANNEL appear back-to-back
     * whenever candidates from other channels are available.
     */
    public List<VideoInfo> applyDiversityOrder(List<ScoredVideoInfo> scored) {
        List<VideoInfo> ordered = new ArrayList<VideoInfo>();
        if (scored == null || scored.isEmpty()) {
            return ordered;
        }
        List<ScoredVideoInfo> pool = new ArrayList<ScoredVideoInfo>(scored);
        String lastChannel = "";
        int consecutive = 0;

        while (!pool.isEmpty()) {
            int pickedIndex = 0;
            if (consecutive >= MAX_CONSECUTIVE_PER_CHANNEL && lastChannel.length() > 0) {
                for (int i = 0; i < pool.size(); i++) {
                    String candidateChannel = channelKeyOf(pool.get(i).video);
                    if (!lastChannel.equals(candidateChannel)) {
                        pickedIndex = i;
                        break;
                    }
                }
            }
            ScoredVideoInfo picked = pool.remove(pickedIndex);
            ordered.add(picked.video);
            String ch = channelKeyOf(picked.video);
            if (ch.length() > 0 && ch.equals(lastChannel)) {
                consecutive++;
            } else {
                lastChannel = ch;
                consecutive = 1;
            }
        }
        return ordered;
    }

    private static boolean isChannelExcluded(VideoInfo v, Set<String> excludedIds) {
        if (excludedIds == null || excludedIds.isEmpty()) return false;
        if (v.channelId != null && excludedIds.contains(v.channelId.trim())) return true;
        return false;
    }

    private static double computeSubscriptionScore(VideoInfo v, RankingContext ctx) {
        if (ctx.subscribedChannelIds.isEmpty()) {
            return NEUTRAL_SCORE;
        }
        if (v.channelId != null && ctx.subscribedChannelIds.contains(v.channelId.trim())) {
            return 100.0;
        }
        return 35.0;
    }

    private static double computeRecencyScore(VideoInfo v, long nowMs) {
        if (v.publishedAt == null || v.publishedAt.getTime() <= 0L) {
            return NEUTRAL_SCORE;
        }
        double ageHours = Math.max(0.0, (nowMs - v.publishedAt.getTime()) / MS_PER_HOUR);
        if (ageHours <= 12.0) return 100.0;
        if (ageHours <= 24.0) return 92.0;
        if (ageHours <= 72.0) return 80.0;
        if (ageHours <= 168.0) return 68.0;   // 7 days
        if (ageHours <= 336.0) return 54.0;   // 14 days
        if (ageHours <= 720.0) return 38.0;   // 30 days
        return 22.0;
    }

    private static double computeQualityScore(VideoInfo v) {
        if (v.views <= 0) {
            return NEUTRAL_SCORE;
        }
        double logViews = Math.log10(v.views + 1.0);
        // Scale 100 views (~2) -> ~28, 10k (~4) -> ~57, 1M (~6) -> ~86, 10M (~7) -> ~100
        return Math.max(10.0, Math.min(100.0, logViews * 14.3));
    }

    private static double computeDiversityScore(int priorCountFromSameChannel) {
        if (priorCountFromSameChannel <= 0) return 100.0;
        if (priorCountFromSameChannel == 1) return 75.0;
        if (priorCountFromSameChannel == 2) return 50.0;
        return Math.max(15.0, 50.0 - (priorCountFromSameChannel - 2) * 12.0);
    }

    private static String channelKeyOf(VideoInfo v) {
        if (v == null) return "";
        if (v.channelId != null && v.channelId.trim().length() > 0) {
            return v.channelId.trim().toLowerCase(Locale.US);
        }
        if (v.channel != null && v.channel.trim().length() > 0) {
            return v.channel.trim().toLowerCase(Locale.US);
        }
        return "";
    }
}
