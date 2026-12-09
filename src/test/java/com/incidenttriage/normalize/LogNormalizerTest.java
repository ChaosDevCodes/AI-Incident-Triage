package com.incidenttriage.normalize;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class LogNormalizerTest {

    private final LogNormalizer normalizer = new LogNormalizer();

    @ParameterizedTest
    @ValueSource(strings = {
            "2024-05-01T12:30:45.123Z ERROR boom",
            "2024-05-01 12:30:45,123 ERROR boom",
            "2024-05-01T12:30:45+02:00 ERROR boom"})
    void replacesTimestampsWithPlaceholder(String line) {
        assertThat(normalizer.normalize(line)).isEqualTo("<TS> ERROR boom");
    }
}
