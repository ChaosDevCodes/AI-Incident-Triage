package com.incidenttriage.vector;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Reciprocal Rank Fusion: merges two ranked lists without having to compare their incompatible scores
 * (cosine similarity vs. text rank). Each list contributes {@code 1 / (k + rank)} per item, ranks start at 1.
 */
final class RankFusion {

    private RankFusion() {
    }

    static Map<UUID, Double> fuse(List<UUID> vectorRanking, List<UUID> keywordRanking, int k) {
        Map<UUID, Double> scores = new HashMap<>();
        add(scores, vectorRanking, k);
        add(scores, keywordRanking, k);
        return scores;
    }

    private static void add(Map<UUID, Double> scores, List<UUID> ranking, int k) {
        for (int i = 0; i < ranking.size(); i++) {
            scores.merge(ranking.get(i), 1.0 / (k + i + 1), Double::sum);
        }
    }
}
