package com.incidenttriage.support;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import org.junit.jupiter.api.Test;

class FakeEmbeddingModelTest {

    private final FakeEmbeddingModel model = new FakeEmbeddingModel();

    static double cosine(float[] a, float[] b) {
        double dot = 0;
        for (int i = 0; i < a.length; i++) {
            dot += a[i] * b[i];
        }
        return dot; // vectors are unit length, so the dot product IS the cosine similarity
    }

    @Test
    void producesFixedSizeUnitVectors() {
        float[] v = model.embed("connection pool exhausted");

        assertThat(v).hasSize(768);
        assertThat(cosine(v, v)).isCloseTo(1.0, within(1e-5));
    }

    @Test
    void sameTextAlwaysGivesTheSameVector() {
        assertThat(model.embed("kafka consumer lag")).containsExactly(model.embed("kafka consumer lag"));
    }

    @Test
    void overlappingWordsScoreHigherThanUnrelatedText() {
        float[] base = model.embed("database connection pool exhausted timeout");
        float[] related = model.embed("database connection pool timeout error");
        float[] unrelated = model.embed("kafka consumer rebalance lag partition");

        assertThat(cosine(base, related)).isGreaterThan(0.6);
        assertThat(cosine(base, unrelated)).isLessThan(0.1);
    }

    @Test
    void emptyTextStillGivesAUsableVector() {
        assertThat(cosine(model.embed(""), model.embed(""))).isCloseTo(1.0, within(1e-5));
    }
}
