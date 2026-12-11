package com.incidenttriage.vector;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class RankFusionTest {

    private final UUID a = UUID.randomUUID();
    private final UUID b = UUID.randomUUID();
    private final UUID c = UUID.randomUUID();

    @Test
    void itemsInBothListsBeatItemsInOne() {
        Map<UUID, Double> scores = RankFusion.fuse(List.of(a, b), List.of(c, b), 60);

        assertThat(scores.get(b)).isGreaterThan(scores.get(a)).isGreaterThan(scores.get(c));
    }

    @Test
    void scoreIsReciprocalOfKPlusRank() {
        Map<UUID, Double> scores = RankFusion.fuse(List.of(a), List.of(), 60);

        assertThat(scores.get(a)).isEqualTo(1.0 / 61);
    }

    @Test
    void emptyInputsGiveEmptyResult() {
        assertThat(RankFusion.fuse(List.of(), List.of(), 60)).isEmpty();
    }
}
