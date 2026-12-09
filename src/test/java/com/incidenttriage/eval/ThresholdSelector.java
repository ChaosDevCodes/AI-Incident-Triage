package com.incidenttriage.eval;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.TreeMap;

/**
 * Chooses a similarity threshold from labelled scores, instead of guessing one.
 * <p>
 * Input: pairs of (similarity score, are these really related?). Rule: take the LOWEST threshold, which gives the best
 * recall, whose precision is still at least a required minimum. Precision is "of the results we would show, how many
 * are really related"; recall is "of the really related pairs, how many we would show".
 * The threshold is put in the middle of the gap between the last accepted and the first rejected score, so it does not
 * sit exactly on one example.
 */
public final class ThresholdSelector {

    private ThresholdSelector() {
    }

    /** One similarity score and whether the two items really belong together (same failure category). */
    public record ScoredPair(double score, boolean related) {
    }

    public record Metrics(double threshold, int truePositives, int falsePositives, int falseNegatives) {
        /** Of everything accepted, the share that is related. An empty accepted set counts as 1.0 by convention. */
        public double precision() {
            int accepted = truePositives + falsePositives;
            return accepted == 0 ? 1.0 : truePositives / (double) accepted;
        }

        /** Of all related pairs, the share that is accepted. */
        public double recall() {
            int related = truePositives + falseNegatives;
            return related == 0 ? 0.0 : truePositives / (double) related;
        }
    }

    /** Counts what a given threshold would accept (score >= threshold). */
    public static Metrics at(List<ScoredPair> pairs, double threshold) {
        int tp = 0;
        int fp = 0;
        int fn = 0;
        for (ScoredPair p : pairs) {
            boolean accepted = p.score() >= threshold;
            if (accepted && p.related()) tp++;
            else if (accepted) fp++;
            else if (p.related()) fn++;
        }
        return new Metrics(threshold, tp, fp, fn);
    }

    /** The best threshold meeting {@code minPrecision}, or empty if even the highest-scoring pairs are not good enough. */
    public static Optional<Metrics> choose(List<ScoredPair> pairs, double minPrecision) {
        // Group by score, highest first: pairs with the same score can never be separated by a threshold.
        TreeMap<Double, List<ScoredPair>> byScore = new TreeMap<>(Comparator.reverseOrder());
        pairs.forEach(p -> byScore.computeIfAbsent(p.score(), s -> new java.util.ArrayList<>()).add(p));

        int tp = 0;
        int fp = 0;
        Double bestLowestAccepted = null;
        Double nextRejected = null;
        var groups = byScore.entrySet().iterator();
        while (groups.hasNext()) {
            var group = groups.next();
            for (ScoredPair p : group.getValue()) {
                if (p.related()) tp++;
                else fp++;
            }
            if (tp / (double) (tp + fp) >= minPrecision) {
                // Every later group only adds recall, so the last group that still meets the precision wins.
                bestLowestAccepted = group.getKey();
                nextRejected = byScore.higherKey(group.getKey());
            }
        }
        if (bestLowestAccepted == null) {
            return Optional.empty();
        }
        double threshold = (bestLowestAccepted + (nextRejected == null ? 0.0 : nextRejected)) / 2.0;
        return Optional.of(at(pairs, threshold));
    }

    /**
     * Area under the ROC curve: the chance that a randomly picked related pair scores higher than a randomly picked
     * unrelated pair (ties count half). 1.0 means some threshold separates them perfectly, 0.5 means the scores say
     * nothing. It does not depend on any threshold, so it tells how good the embedding itself is.
     */
    public static double auc(List<ScoredPair> pairs) {
        double wins = 0;
        long combinations = 0;
        for (ScoredPair r : pairs) {
            if (!r.related()) continue;
            for (ScoredPair u : pairs) {
                if (u.related()) continue;
                combinations++;
                if (r.score() > u.score()) wins += 1;
                else if (r.score() == u.score()) wins += 0.5;
            }
        }
        return combinations == 0 ? 0.0 : wins / combinations;
    }
}
