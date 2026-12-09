package com.incidenttriage.llm;

import static org.assertj.core.api.Assertions.assertThat;

import com.incidenttriage.domain.Incident;
import com.incidenttriage.domain.RetrievalResult;
import com.incidenttriage.domain.RunbookHit;
import com.incidenttriage.domain.Severity;
import com.incidenttriage.domain.SimilarIncident;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class PromptBuilderTest {

    final PromptBuilder builder = new PromptBuilder();

    static Incident current() {
        return new Incident("orders-api", Severity.HIGH, "Checkout timing out",
                "ERROR HikariPool-1 - Connection is not available", "java.sql.SQLTransientConnectionException",
                "normalized");
    }

    static Incident resolvedPast() {
        Incident past = new Incident("orders-api", Severity.HIGH, "Pool exhausted last month", null, null,
                "<TS> ERROR HikariPool-<NUM> Connection is not available");
        past.resolve("A report query held connections for minutes", "Added a statement timeout and an index");
        return past;
    }

    static Incident openPast() {
        return new Incident("billing", Severity.LOW, "Looks similar but unresolved", null, null, "some symptoms");
    }

    static RetrievalResult retrieval(Incident past, RunbookHit... hits) {
        return new RetrievalResult(List.of(new SimilarIncident(past, 0.912)), List.of(hits));
    }

    @Test
    void systemPromptDefinesGroundingRulesUntrustedDataAndTheJsonShape() {
        String system = builder.build(current(), retrieval(resolvedPast())).system();

        assertThat(system).contains("ONLY").contains("untrusted").contains("likelyRootCause")
                .contains("suggestedFixes").contains("references").contains("incidentId").contains("runbookId");
    }

    @Test
    void anUnclassifiedIncidentIsShownAsUnknownNotAsTheWordNull() {
        Incident unclassified = new Incident(null, null, "Checkout timing out", "log line", null, "log line");

        String user = builder.build(unclassified, retrieval(resolvedPast())).user();

        assertThat(user).contains("Service: unknown").contains("Severity: unknown").doesNotContain("null");
    }

    @Test
    void userPromptContainsTheCurrentIncident() {
        String user = builder.build(current(), retrieval(resolvedPast())).user();

        assertThat(user).contains("orders-api").contains("HIGH").contains("Checkout timing out")
                .contains("HikariPool-1 - Connection is not available")
                .contains("java.sql.SQLTransientConnectionException");
    }

    @Test
    void resolvedPastIncidentsAreShownWithIdScoreRootCauseAndFix() {
        Incident past = resolvedPast();

        String user = builder.build(current(), retrieval(past)).user();

        assertThat(user).contains("[INCIDENT " + past.getId() + "]").contains("similarity=0.91")
                .contains("status=RESOLVED").contains("Root cause: A report query held connections")
                .contains("Fix: Added a statement timeout and an index");
    }

    @Test
    void unresolvedPastIncidentsAreMarkedAsHavingNoResolution() {
        Incident past = openPast();

        String user = builder.build(current(), retrieval(past)).user();

        assertThat(user).contains("[INCIDENT " + past.getId() + "]").contains("no resolution recorded");
    }

    @Test
    void runbookExcerptsAreShownWithIdAndTitle() {
        UUID runbookId = UUID.randomUUID();
        var hit = new RunbookHit(runbookId, "Pool exhaustion", "## Mitigation\nRestart the service", 0.77);

        String user = builder.build(current(), retrieval(resolvedPast(), hit)).user();

        assertThat(user).contains("[RUNBOOK " + runbookId + "]").contains("Pool exhaustion")
                .contains("Restart the service");
    }

    @Test
    void emptySectionsSayNone() {
        var empty = new RetrievalResult(List.of(), List.of());

        String user = builder.build(current(), empty).user();

        assertThat(user).contains("(none)");
    }

    @Test
    void everyPlaceholderIsFilled() {
        BuiltPrompt prompt = builder.build(current(), retrieval(resolvedPast()));

        assertThat(prompt.system()).doesNotContain("{{");
        assertThat(prompt.user()).doesNotContain("{{");
    }

    @Test
    void userTextThatLooksLikeAPlaceholderIsNotExpanded() {
        Incident tricky = new Incident("svc", Severity.LOW, "{{runbooks}} {{logs}}", "{{title}}", null, "n");

        String user = builder.build(tricky, new RetrievalResult(List.of(), List.of())).user();

        assertThat(user).contains("Title: {{runbooks}} {{logs}}").contains("{{title}}");
    }

    @Test
    void veryLongLogsAreTruncatedWithAMarker() {
        Incident big = new Incident("svc", Severity.LOW, "t", "x".repeat(20_000), null, "n");

        String user = builder.build(big, retrieval(resolvedPast())).user();

        assertThat(user.length()).isLessThan(8_000);
        assertThat(user).contains("[truncated]");
    }

    @Test
    void correctionAppendsTheProblemToTheOriginalUserPrompt() {
        BuiltPrompt original = builder.build(current(), retrieval(resolvedPast()));

        BuiltPrompt retry = builder.withCorrection(original, "confidence must be one of LOW, MEDIUM, HIGH");

        assertThat(retry.system()).isEqualTo(original.system());
        assertThat(retry.user()).startsWith(original.user())
                .contains("rejected").contains("confidence must be one of LOW, MEDIUM, HIGH");
    }
}
