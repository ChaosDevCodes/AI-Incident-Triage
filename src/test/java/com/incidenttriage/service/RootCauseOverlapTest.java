package com.incidenttriage.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import org.junit.jupiter.api.Test;

class RootCauseOverlapTest {

    @Test
    void identicalTextScoresOne() {
        assertThat(RootCauseOverlap.score("connection pool exhausted", "Connection pool exhausted"))
                .isEqualTo(1.0);
    }

    @Test
    void unrelatedTextScoresZero() {
        assertThat(RootCauseOverlap.score("slow query on orders", "expired tls certificate")).isZero();
    }

    @Test
    void partialOverlapIsBetweenZeroAndOne() {
        // shared: connection, pool -> precision 2/3, recall 2/5
        assertThat(RootCauseOverlap.score("connection pool leak", "connection pool sized too small"))
                .isCloseTo(2 * (2.0 / 3) * 0.4 / (2.0 / 3 + 0.4), within(1e-9));
    }

    @Test
    void ignoresStopWordsAndHandlesNullOrBlank() {
        assertThat(RootCauseOverlap.score("the and for", "the and for")).isZero();
        assertThat(RootCauseOverlap.score(null, "x pool")).isZero();
    }
}
