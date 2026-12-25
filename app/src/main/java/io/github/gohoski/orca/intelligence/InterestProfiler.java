/*
 * ORCA — Android Video Client
 * Copyright © 2026 Malek Hassan Ashour. Licensed under GPL-3.0-only.
 * SPDX-License-Identifier: GPL-3.0-only
 */
package io.github.gohoski.orca.intelligence;

import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import io.github.gohoski.orca.data.VideoInfo;
import io.github.gohoski.orca.db.OrcaDatabaseManager;

/**
 * Local-only Interest Profiler that extracts normalized Arabic/English topics
 * from video metadata, separates channel affinity from topic affinity,
 * applies exponential time decay, and caps per-event/per-channel contributions.
 */
public class InterestProfiler {
    public static final String PREFIX_TOPIC = "topic:";
    public static final String PREFIX_CHANNEL = "ch:";

    public static final double HALF_LIFE_DAYS = 21.0;
    public static final double MAX_EVENT_DELTA = 5.0;
    public static final double MIN_SCORE = -25.0;
    public static final double MAX_SCORE = 40.0;
    public static final double MAX_TOPIC_PER_VIDEO_CONTRIBUTION = 18.0;
    public static final double MAX_CHANNEL_AFFINITY_CAP = 20.0;

    private static final double MS_PER_DAY = 24.0 * 60.0 * 60.0 * 1000.0;
    private static final int MAX_TOPICS_PER_ITEM = 6;

    private static final Set<String> STOP_WORDS = new HashSet<String>(Arrays.asList(
            // English
            "the", "and", "for", "with", "that", "this", "from", "your", "have", "are",
            "was", "were", "will", "about", "into", "more", "some", "what", "when", "where",
            "which", "their", "they", "them", "been", "being", "also", "just", "like", "very",
            "over", "after", "before", "only", "new", "video", "videos", "official", "full",
            "part", "episode", "live", "shorts", "short", "how", "why", "best", "top", "2024",
            "2025", "2026", "watch", "channel", "youtube", "orca",
            // Arabic
            "في", "من", "على", "إلى", "الى", "عن", "مع", "هذا", "هذه", "ذلك", "تلك",
            "التي", "الذي", "الذين", "ما", "ماذا", "لماذا", "كيف", "متى", "أين", "هل",
            "كان", "كانت", "يكون", "أن", "إن", "لا", "لم", "لن", "قد", "هو", "هي", "هم",
            "نحن", "أنت", "كل", "بعض", "غير", "بين", "بعد", "قبل", "فيديو", "مقطع", "جديد",
            "حلقة", "الجزء", "رسمي", "مباشر", "شورتس", "قناة", "شاهد", "افضل", "أفضل"
    ));

    private final OrcaDatabaseManager dbManager;

    public InterestProfiler(OrcaDatabaseManager dbManager) {
        this.dbManager = dbManager;
    }

    /**
     * Applies a weighted behavioral signal to both channel affinity and extracted topic affinities.
     */
    public void applySignal(
            String channelId,
            String channelName,
            String title,
            String category,
            double rawDelta,
            long timestampMs) {
        if (dbManager == null || Math.abs(rawDelta) < 0.001) return;
        double clampedDelta = Math.max(-MAX_EVENT_DELTA, Math.min(MAX_EVENT_DELTA, rawDelta));
        long now = timestampMs > 0L ? timestampMs : System.currentTimeMillis();

        // Separate channel affinity entry (prefer stable channelId, fallback to normalized name)
        String chKeyRaw = (channelId != null && channelId.trim().length() > 0)
                ? channelId.trim()
                : normalizeToken(channelName);
        if (chKeyRaw.length() > 0) {
            String chLabel = (channelName != null && channelName.trim().length() > 0)
                    ? channelName.trim() : chKeyRaw;
            updateEntry(PREFIX_CHANNEL + chKeyRaw.toLowerCase(Locale.US), chLabel, clampedDelta, now, 1.0);
        }

        // Topic affinity entries extracted from category + title
        Map<String, String> topics = extractTopics(title, category);
        double topicWeightScale = topics.isEmpty() ? 1.0 : Math.min(1.0, 3.0 / Math.max(3.0, topics.size()));
        for (Map.Entry<String, String> entry : topics.entrySet()) {
            updateEntry(PREFIX_TOPIC + entry.getKey(), entry.getValue(), clampedDelta * topicWeightScale, now, 0.75);
        }
    }

    private void updateEntry(String topicKey, String label, double delta, long nowMs, double confidenceStep) {
        OrcaDatabaseManager.InterestProfileEntry existing = dbManager.getInterestEntry(topicKey);
        double baseScore = 0.0;
        double baseConfidence = 0.0;
        int signalCount = 0;

        if (existing != null) {
            baseScore = applyDecay(existing.score, existing.updatedAt, nowMs);
            baseConfidence = existing.confidence * decayFactor(existing.updatedAt, nowMs);
            signalCount = existing.signalCount;
        }

        double nextScore = clamp(baseScore + delta, MIN_SCORE, MAX_SCORE);
        int nextCount = signalCount + 1;
        double nextConfidence = Math.min(1.0, baseConfidence + (0.18 * confidenceStep));

        dbManager.upsertInterestEntry(new OrcaDatabaseManager.InterestProfileEntry(
                topicKey,
                label,
                nextScore,
                nextConfidence,
                nextCount,
                nowMs
        ));
    }

    /**
     * Loads the decayed snapshot of all topic and channel affinities.
     */
    public Map<String, Double> getDecayedAffinityMap(long nowMs) {
        Map<String, Double> map = new HashMap<String, Double>();
        if (dbManager == null) return map;
        List<OrcaDatabaseManager.InterestProfileEntry> entries = dbManager.getAllInterestEntries();
        for (int i = 0; i < entries.size(); i++) {
            OrcaDatabaseManager.InterestProfileEntry e = entries.get(i);
            double decayed = applyDecay(e.score, e.updatedAt, nowMs);
            if (Math.abs(decayed) >= 0.1) {
                map.put(e.topicKey, decayed);
            }
        }
        return map;
    }

    /**
     * Returns top positive topic labels (excluding channel keys) for "Because You Watch" UI headers.
     */
    public List<OrcaDatabaseManager.InterestProfileEntry> getTopTopics(int limit, long nowMs) {
        List<OrcaDatabaseManager.InterestProfileEntry> entries = dbManager != null
                ? dbManager.getAllInterestEntries() : java.util.Collections.<OrcaDatabaseManager.InterestProfileEntry>emptyList();
        List<OrcaDatabaseManager.InterestProfileEntry> result = new java.util.ArrayList<OrcaDatabaseManager.InterestProfileEntry>();
        for (int i = 0; i < entries.size(); i++) {
            OrcaDatabaseManager.InterestProfileEntry e = entries.get(i);
            if (!e.topicKey.startsWith(PREFIX_TOPIC)) continue;
            double decayed = applyDecay(e.score, e.updatedAt, nowMs);
            if (decayed >= 1.5) {
                result.add(new OrcaDatabaseManager.InterestProfileEntry(
                        e.topicKey, e.topicLabel, decayed, e.confidence, e.signalCount, e.updatedAt));
            }
        }
        java.util.Collections.sort(result, (a, b) -> Double.compare(b.score, a.score));
        if (result.size() > limit) {
            return new java.util.ArrayList<OrcaDatabaseManager.InterestProfileEntry>(result.subList(0, limit));
        }
        return result;
    }

    /**
     * Computes normalized interest match score [0, 100] for a candidate video.
     * Returns 50.0 (neutral) if the profile has no affinity signals yet.
     */
    public double computeVideoInfoAffinityScore(VideoInfo video, Map<String, Double> decayedMap) {
        if (video == null || decayedMap == null || decayedMap.isEmpty()) {
            return 50.0;
        }
        double channelContrib = 0.0;
        if (video.channelId != null && video.channelId.trim().length() > 0) {
            Double v = decayedMap.get(PREFIX_CHANNEL + video.channelId.trim().toLowerCase(Locale.US));
            if (v != null) channelContrib = v;
        }
        if (channelContrib == 0.0 && video.channel != null && video.channel.trim().length() > 0) {
            Double v = decayedMap.get(PREFIX_CHANNEL + normalizeToken(video.channel));
            if (v != null) channelContrib = v;
        }
        channelContrib = clamp(channelContrib, -MAX_CHANNEL_AFFINITY_CAP, MAX_CHANNEL_AFFINITY_CAP);

        Map<String, String> topics = extractTopics(video.title, null);
        double topicContrib = 0.0;
        int matched = 0;
        for (String key : topics.keySet()) {
            Double v = decayedMap.get(PREFIX_TOPIC + key);
            if (v != null) {
                topicContrib += v;
                matched++;
            }
        }
        if (matched > 0) {
            topicContrib = clamp(topicContrib / Math.sqrt(matched), -MAX_TOPIC_PER_VIDEO_CONTRIBUTION, MAX_TOPIC_PER_VIDEO_CONTRIBUTION);
        }

        double combined = channelContrib * 0.45 + topicContrib * 0.55;
        return clamp(50.0 + combined * 2.5, 0.0, 100.0);
    }

    public void reset() {
        if (dbManager != null) {
            dbManager.resetInterestProfile();
        }
    }

    public static Map<String, String> extractTopics(String title, String category) {
        Map<String, String> topics = new LinkedHashMap<String, String>();
        if (category != null && category.trim().length() >= 3) {
            String normCat = normalizeToken(category);
            if (normCat.length() >= 3 && !STOP_WORDS.contains(normCat) && !"trending".equals(normCat) && !"home".equals(normCat)) {
                topics.put(normCat, category.trim());
            }
        }
        if (title == null || title.trim().length() == 0) {
            return topics;
        }
        String cleaned = title.replaceAll("https?://\\S+", " ");
        String[] rawTokens = cleaned.split("[\\s\\p{Punct}،؛؟|•—–]+");
        for (int i = 0; i < rawTokens.length && topics.size() < MAX_TOPICS_PER_ITEM; i++) {
            String raw = rawTokens[i].trim();
            if (raw.length() < 3) continue;
            String norm = normalizeToken(raw);
            if (norm.length() < 3 || STOP_WORDS.contains(norm) || isDigitsOnly(norm)) continue;
            if (!topics.containsKey(norm)) {
                topics.put(norm, raw);
            }
        }
        return topics;
    }

    public static String normalizeToken(String input) {
        if (input == null) return "";
        String lower = input.trim().toLowerCase(Locale.US);
        // Normalize common Arabic alef/ya/ta-marbuta forms & strip diacritics
        StringBuilder sb = new StringBuilder(lower.length());
        for (int i = 0; i < lower.length(); i++) {
            char c = lower.charAt(i);
            if (c >= '\u064B' && c <= '\u065F') continue; // harakat
            if (c == '\u0640') continue; // tatweel
            if (c == '\u0622' || c == '\u0623' || c == '\u0625') c = '\u0627';
            else if (c == '\u0649') c = '\u064A';
            else if (c == '\u0629') c = '\u0647';
            sb.append(c);
        }
        String out = sb.toString().trim();
        if (out.startsWith("ال") && out.length() >= 5) {
            out = out.substring(2);
        }
        return out;
    }

    public static double applyDecay(double score, long updatedAtMs, long nowMs) {
        return score * decayFactor(updatedAtMs, nowMs);
    }

    public static double decayFactor(long updatedAtMs, long nowMs) {
        if (updatedAtMs <= 0L || nowMs <= updatedAtMs) {
            return 1.0;
        }
        double ageDays = (nowMs - updatedAtMs) / MS_PER_DAY;
        return Math.pow(0.5, ageDays / HALF_LIFE_DAYS);
    }

    private static boolean isDigitsOnly(String s) {
        for (int i = 0; i < s.length(); i++) {
            if (!Character.isDigit(s.charAt(i))) return false;
        }
        return true;
    }

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }
}
