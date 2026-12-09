package com.incidenttriage.eval;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import com.incidenttriage.eval.ThresholdSelector.Metrics;
import com.incidenttriage.eval.ThresholdSelector.ScoredPair;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * The selector turns labelled similarity scores into a threshold. These tests pin down the rule: the LOWEST threshold
 * (best recall) whose precision is still at least the required minimum, placed in the middle of the gap between the
 * last accepted and the first rejected score so it does not sit on a knife edge.
 */
class ThresholdSelectorTest {

    private static ScoredPair related(double score) {
        return new ScoredPair(score, true);
    }

    private static ScoredPair unrelated(double score) {
        return new ScoredPair(score, false);
    }

    @Test
    void metricsCountsPairsAtOrAboveTheThreshold() {
        List<ScoredPair> pairs = List.of(related(0.9), related(0.7), unrelated(0.8), unrelated(0.4));

        Metrics m = ThresholdSelector.at(pairs, 0.75);

        // accepted: 0.9 (related) and 0.8 (unrelated)
        assertThat(m.truePositives()).isEqualTo(1);
        assertThat(m.falsePositives()).isEqualTo(1);
        assertThat(m.falseNegatives()).isEqualTo(1);
        assertThat(m.precision()).isCloseTo(0.5, within(1e-9));
        assertThat(m.recall()).isCloseTo(0.5, within(1e-9));
    }

    @Test
    void anEmptyAcceptedSetHasPrecisionOneByConventionAndRecallZero() {
        Metrics m = ThresholdSelector.at(List.of(related(0.5)), 0.9);
        assertThat(m.precision()).isEqualTo(1.0);
        assertThat(m.recall()).isEqualTo(0.0);
    }

    @Test
    void perfectlySeparatedScoresGetTheMidpointOfTheGap() {
        List<ScoredPair> pairs = List.of(related(0.9), related(0.8), unrelated(0.6), unrelated(0.5));

        Metrics chosen = ThresholdSelector.choose(pairs, 0.9).orElseThrow();

        assertThat(chosen.threshold()).isCloseTo(0.7, within(1e-9)); // between 0.8 (lowest related) and 0.6
        assertThat(chosen.precision()).isEqualTo(1.0);
        assertThat(chosen.recall()).isEqualTo(1.0);
    }

    @Test
    void overlappingScoresTradeRecallForPrecisionAccordingToTheMinimum() {
        List<ScoredPair> pairs = List.of(related(0.9), related(0.8), related(0.6), unrelated(0.85), unrelated(0.5));

        // Strict: only the 0.9 pair is safe, because 0.85 is unrelated.
        Metrics strict = ThresholdSelector.choose(pairs, 0.9).orElseThrow();
        assertThat(strict.threshold()).isCloseTo(0.875, within(1e-9));
        assertThat(strict.recall()).isCloseTo(1.0 / 3, within(1e-9));

        // Looser: accepting down to 0.6 gives 3 of 4 correct (0.75) and finds every related pair.
        Metrics loose = ThresholdSelector.choose(pairs, 0.75).orElseThrow();
        assertThat(loose.threshold()).isCloseTo(0.55, within(1e-9));
        assertThat(loose.recall()).isEqualTo(1.0);
    }

    @Test
    void scoresThatTieAreAcceptedOrRejectedTogether() {
        // The two 0.8 pairs cannot be split by any threshold, so accepting one means accepting both (50% precision).
        List<ScoredPair> pairs = List.of(related(0.9), related(0.8), unrelated(0.8), unrelated(0.3));

        Metrics chosen = ThresholdSelector.choose(pairs, 0.9).orElseThrow();

        assertThat(chosen.threshold()).isCloseTo(0.85, within(1e-9));
        assertThat(chosen.truePositives()).isEqualTo(1);
        assertThat(chosen.falsePositives()).isEqualTo(0);
    }

    @Test
    void noThresholdIsReturnedWhenTheHighestScoreIsAlreadyWrong() {
        List<ScoredPair> pairs = List.of(unrelated(0.95), related(0.9), related(0.8));
        assertThat(ThresholdSelector.choose(pairs, 0.9)).isEmpty();
    }

    @Test
    void aucIsOneWhenEveryRelatedPairOutscoresEveryUnrelatedPair() {
        assertThat(ThresholdSelector.auc(List.of(related(0.9), related(0.8), unrelated(0.6), unrelated(0.5)))).isEqualTo(1.0);
    }

    @Test
    void aucIsZeroWhenTheScoresAreExactlyBackwards() {
        assertThat(ThresholdSelector.auc(List.of(related(0.3), unrelated(0.9)))).isEqualTo(0.0);
    }

    @Test
    void aucCountsATieAsHalf() {
        assertThat(ThresholdSelector.auc(List.of(related(0.7), unrelated(0.7)))).isEqualTo(0.5);
    }

    @Test
    void aucIsTheShareOfRelatedUnrelatedCombinationsRankedCorrectly() {
        // related {0.9, 0.6}, unrelated {0.8, 0.5}: (0.9>0.8) (0.9>0.5) (0.6<0.8) (0.6>0.5) -> 3 of 4
        assertThat(ThresholdSelector.auc(List.of(related(0.9), related(0.6), unrelated(0.8), unrelated(0.5)))).isEqualTo(0.75);
    }
}
