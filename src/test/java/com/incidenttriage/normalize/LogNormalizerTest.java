package com.incidenttriage.normalize;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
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

    @Test
    void replacesUuids() {
        assertThat(normalizer.normalize("order 123e4567-e89b-12d3-a456-426614174000 failed"))
                .isEqualTo("order <UUID> failed");
    }

    @Test
    void replacesIpAddressesIncludingPort() {
        assertThat(normalizer.normalize("connect to 10.0.3.17:5432 refused"))
                .isEqualTo("connect to <IP> refused");
    }

    @Test
    void replacesHexAddresses() {
        assertThat(normalizer.normalize("segfault at 0x7f3a9c21b8e0")).isEqualTo("segfault at <HEX>");
    }

    @Test
    void replacesStandaloneNumbers() {
        assertThat(normalizer.normalize("Retry 3 of 5 took 1532 ms"))
                .isEqualTo("Retry <NUM> of <NUM> took <NUM> ms");
    }

    @Test
    void masksNumbersGluedToUnits() {
        assertThat(normalizer.normalize("timed out after 30000ms")).isEqualTo("timed out after <NUM>ms");
    }

    @Test
    void keepsDigitsInsideIdentifiers() {
        assertThat(normalizer.normalize("http2 handler on x86 failed")).isEqualTo("http2 handler on x86 failed");
    }

    @Test
    void masksStackTraceLineNumbersButKeepsClassAndMethod() {
        assertThat(normalizer.normalize("at com.acme.OrderService.process(OrderService.java:142)"))
                .isEqualTo("at com.acme.OrderService.process(OrderService.java:<NUM>)");
    }

    @Test
    void collapsesWhitespaceAndTrims() {
        assertThat(normalizer.normalize("  ERROR   boom\n\n\tat x  ")).isEqualTo("ERROR boom at x");
    }

    @ParameterizedTest
    @CsvSource(value = {"null", "''", "'   '"}, nullValues = "null")
    void nullOrBlankBecomesEmptyString(String input) {
        assertThat(normalizer.normalize(input)).isEmpty();
    }

    @Test
    void sameErrorWithDifferentNoiseNormalizesToIdenticalText() {
        String monday = "2024-05-01T09:00:01.100Z ERROR [pool-3-thread-7] req=9f1c2d3e-0000-4000-8000-123456789abc "
                + "java.sql.SQLTransientConnectionException: HikariPool-1 - Connection is not available, "
                + "request timed out after 30000ms host=10.1.2.3:5432";
        String friday = "2024-05-10T17:45:59.900Z ERROR [pool-9-thread-2] req=aaaaaaaa-1111-4222-9333-bbbbbbbbbbbb "
                + "java.sql.SQLTransientConnectionException: HikariPool-1 - Connection is not available, "
                + "request timed out after 30001ms host=10.9.9.9:5432";

        assertThat(normalizer.normalize(monday)).isEqualTo(normalizer.normalize(friday));
    }
}
