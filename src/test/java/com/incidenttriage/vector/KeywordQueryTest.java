package com.incidenttriage.vector;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class KeywordQueryTest {

    @Test
    void keepsIdentifiersAndOrsThemTogether() {
        assertThat(KeywordQuery.from("<TS> ERROR HikariPool-<NUM> timed out ORA_00054 at OrderService"))
                .isEqualTo("hikaripool | timed | out | ora_00054 | orderservice");
    }

    @Test
    void dropsPlaceholdersDuplicatesAndStopWords() {
        assertThat(KeywordQuery.from("<NUM> <IP> the pool pool and POOL")).isEqualTo("pool");
    }

    @Test
    void neverEmitsTsqueryOperators() {
        assertThat(KeywordQuery.from("a'); DROP TABLE x; -- & ! ( ) :*")).isEqualTo("drop | table");
    }

    @Test
    void emptyForNullOrNoUsableTokens() {
        assertThat(KeywordQuery.from(null)).isEmpty();
        assertThat(KeywordQuery.from("12 34 <NUM>")).isEmpty();
    }

    @Test
    void capsTheNumberOfTokens() {
        String text = String.join(" ", java.util.stream.IntStream.range(0, 100).mapToObj(i -> "token" + i).toList());
        assertThat(KeywordQuery.from(text).split(" \\| ")).hasSize(30);
    }
}
