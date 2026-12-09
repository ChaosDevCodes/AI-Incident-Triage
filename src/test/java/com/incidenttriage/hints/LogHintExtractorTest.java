package com.incidenttriage.hints;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** Only explicit signals count: a wrong suggestion looks like fact, so a missing one is better than a guess. */
class LogHintExtractorTest {

    private final LogHintExtractor extractor = new LogHintExtractor();

    // ---- service ----

    @Test
    void readsAServiceFromKeyValueAndShowsWhereItCameFrom() {
        LogHints hints = extractor.extract("2024-05-01 ERROR service=orders-api pool exhausted");

        assertThat(hints.service().value()).isEqualTo("orders-api");
        assertThat(hints.service().basis()).isEqualTo("service=orders-api");
    }

    @Test
    void readsAServiceFromJsonLogsAndOtherCommonKeys() {
        assertThat(extractor.extract("{\"level\":\"error\",\"service\":\"payments\",\"msg\":\"x\"}").service().value())
                .isEqualTo("payments");
        assertThat(extractor.extract("service.name: checkout-web").service().value()).isEqualTo("checkout-web");
        assertThat(extractor.extract("app=inventory_svc started").service().value()).isEqualTo("inventory_svc");
        assertThat(extractor.extract("application_name=\"billing\"").service().value()).isEqualTo("billing");
    }

    @Test
    void sameServiceRepeatedIsStillOneSuggestion() {
        assertThat(extractor.extract("service=a-b one\nservice=a-b two\nSERVICE=a-b three").service().value())
                .isEqualTo("a-b");
    }

    @Test
    void conflictingServicesGiveNoSuggestionBecauseWeWouldBeGuessing() {
        assertThat(extractor.extract("service=orders-api calls service=inventory").service()).isNull();
    }

    @Test
    void proseAndNoiseAreNotMistakenForAServiceName() {
        assertThat(extractor.extract("The service is down for everyone").service()).isNull();
        assertThat(extractor.extract("service: unavailable").service()).isNull();
        assertThat(extractor.extract("happ=1 disservice=bad").service()).isNull();
        assertThat(extractor.extract("service=" + "x".repeat(150)).service()).isNull();
        assertThat(extractor.extract("service=has spaces,ignored").service().value()).isEqualTo("has");
    }

    // ---- severity ----

    @Test
    void anExplicitSeverityIsUsedAsWrittenIgnoringCase() {
        LogHints hints = extractor.extract("alert severity=Critical on node 3");

        assertThat(hints.severity().value()).isEqualTo("CRITICAL");
        assertThat(hints.severity().basis()).isEqualTo("severity=Critical");
        assertThat(extractor.extract("{\"severity\": \"high\"}").severity().value()).isEqualTo("HIGH");
    }

    @Test
    void anExplicitSeverityBeatsTheLogLevel() {
        assertThat(extractor.extract("FATAL boom severity=low").severity().value()).isEqualTo("LOW");
    }

    @Test
    void anInvalidExplicitSeverityIsIgnoredAndTheLogLevelIsUsedInstead() {
        LogHints hints = extractor.extract("severity=urgent ERROR something failed");

        assertThat(hints.severity().value()).isEqualTo("HIGH");
        assertThat(hints.severity().basis()).contains("ERROR");
    }

    @Test
    void theHighestLogLevelFoundDecidesTheSuggestion() {
        assertThat(extractor.extract("INFO ok\nWARN slow\nERROR bad\nINFO ok").severity().value()).isEqualTo("HIGH");
        assertThat(extractor.extract("WARN slow\nINFO ok").severity().value()).isEqualTo("MEDIUM");
        assertThat(extractor.extract("ERROR bad\nFATAL worse").severity().value()).isEqualTo("CRITICAL");
        assertThat(extractor.extract("SEVERE: failed").severity().value()).isEqualTo("HIGH");
        assertThat(extractor.extract("WARNING: deprecated").severity().value()).isEqualTo("MEDIUM");
    }

    @Test
    void theBasisNamesTheLevelThatWasFound() {
        assertThat(extractor.extract("INFO a\nERROR b").severity().basis()).isEqualTo("highest log level in the logs: ERROR");
    }

    @Test
    void levelKeysInStructuredLogsCount() {
        assertThat(extractor.extract("time=1 level=error msg=x").severity().value()).isEqualTo("HIGH");
        assertThat(extractor.extract("{\"level\":\"warn\"}").severity().value()).isEqualTo("MEDIUM");
    }

    @Test
    void infoAndDebugOnlyGiveNoSuggestion() {
        assertThat(extractor.extract("INFO started\nDEBUG details\nTRACE x").severity()).isNull();
    }

    @Test
    void theWordErrorInProseOrInsideAnotherWordIsNotALogLevel() {
        assertThat(extractor.extract("there was an error in the cart, errors everywhere, TERROR, ERROR_CODE=5").severity()).isNull();
    }

    // ---- edges ----

    @Test
    void nullBlankAndSignalFreeTextGiveNothing() {
        assertThat(extractor.extract(null)).isEqualTo(new LogHints(null, null));
        assertThat(extractor.extract("   ")).isEqualTo(new LogHints(null, null));
        assertThat(extractor.extract("just some text")).isEqualTo(new LogHints(null, null));
    }

    @Test
    void aHugeLogIsHandledQuickly() {
        String log = ("2024-05-01T10:00:00Z INFO request handled in 12ms path=/api/orders\n").repeat(20_000)
                + "ERROR service=orders-api failed";
        long start = System.nanoTime();

        LogHints hints = extractor.extract(log);

        assertThat(hints.service().value()).isEqualTo("orders-api");
        assertThat(hints.severity().value()).isEqualTo("HIGH");
        assertThat((System.nanoTime() - start) / 1_000_000).isLessThan(2_000);
    }
}
