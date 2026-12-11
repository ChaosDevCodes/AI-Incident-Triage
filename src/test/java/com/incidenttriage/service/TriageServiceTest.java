package com.incidenttriage.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.incidenttriage.domain.Incident;
import com.incidenttriage.domain.RetrievalResult;
import com.incidenttriage.domain.RunbookHit;
import com.incidenttriage.domain.Severity;
import com.incidenttriage.domain.SimilarIncident;
import com.incidenttriage.llm.Confidence;
import com.incidenttriage.llm.LlmClient;
import com.incidenttriage.llm.LlmUnavailableException;
import com.incidenttriage.llm.PromptBuilder;
import com.incidenttriage.llm.TriageResponseParser;
import com.incidenttriage.llm.TriageResult;
import com.incidenttriage.support.LogCapture;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/** Triage orchestration with a MOCKED LLM and retrieval: fast, deterministic, no model needed. */
@ExtendWith(MockitoExtension.class)
class TriageServiceTest {

    @Mock IncidentService incidentService;
    @Mock RetrievalService retrievalService;
    @Mock LlmClient llmClient;
    @Mock TriageRunService runService;

    TriageService service;
    Incident current;
    Incident past;

    @BeforeEach
    void setUp() {
        service = new TriageService(incidentService, retrievalService, new PromptBuilder(),
                llmClient, new TriageResponseParser(new ObjectMapper()), runService,
                new TriageMetrics(new io.micrometer.core.instrument.simple.SimpleMeterRegistry()));
        current = new Incident("orders-api", Severity.HIGH, "Checkout timing out", "log", null, "n");
        past = new Incident("orders-api", Severity.HIGH, "Pool exhausted", null, null, "pool");
        past.resolve("slow query", "add index");
        // lenient: shared setup, not every test looks this incident up
        lenient().when(incidentService.get(current.getId())).thenReturn(current);
    }

    private void retrievalFindsThePastIncident() {
        when(retrievalService.retrieve(current)).thenReturn(
                new RetrievalResult(List.of(new SimilarIncident(past, 0.9)), List.of()));
    }

    private String llmJson(String confidence, String refKey, UUID refId) {
        return """
                {"likelyRootCause":"Slow query held connections","suggestedFixes":["Add an index"],
                 "confidence":"%s","references":[{"%s":"%s","snippet":"same pool timeout"}]}""".formatted(confidence, refKey, refId);
    }

    @Test
    void returnsInsufficientDataWithoutCallingTheLlmWhenNothingUsefulWasRetrieved() {
        when(retrievalService.retrieve(current)).thenReturn(new RetrievalResult(List.of(), List.of()));

        TriageResult result = service.triage(current.getId());

        assertThat(result.likelyRootCause()).isEqualTo("insufficient data");
        assertThat(result.confidence()).isEqualTo(Confidence.NONE);
        assertThat(result.suggestedFixes()).isEmpty();
        assertThat(result.references()).isEmpty();
        verifyNoInteractions(llmClient);
    }

    @Test
    void returnsTheValidatedLlmAnswerWithReferencesToRetrievedItems() {
        retrievalFindsThePastIncident();
        when(llmClient.complete(anyString(), anyString())).thenReturn(llmJson("HIGH", "incidentId", past.getId()));

        TriageResult result = service.triage(current.getId());

        assertThat(result.confidence()).isEqualTo(Confidence.HIGH);
        assertThat(result.references()).singleElement().satisfies(r -> assertThat(r.incidentId()).isEqualTo(past.getId()));
    }

    @Test
    void sendsThePromptBuiltFromTheIncidentAndRetrievedContext() {
        retrievalFindsThePastIncident();
        when(llmClient.complete(anyString(), anyString())).thenReturn(llmJson("LOW", "incidentId", past.getId()));

        service.triage(current.getId());

        ArgumentCaptor<String> user = ArgumentCaptor.forClass(String.class);
        verify(llmClient).complete(anyString(), user.capture());
        assertThat(user.getValue()).contains("Checkout timing out").contains("[INCIDENT " + past.getId() + "]")
                .contains("Root cause: slow query");
    }

    @Test
    void retriesOnceWithTheProblemExplainedWhenTheFirstReplyIsMalformed() {
        retrievalFindsThePastIncident();
        when(llmClient.complete(anyString(), anyString()))
                .thenReturn("Sure, the database is slow!")
                .thenReturn(llmJson("MEDIUM", "incidentId", past.getId()));

        TriageResult result = service.triage(current.getId());

        assertThat(result.confidence()).isEqualTo(Confidence.MEDIUM);
        ArgumentCaptor<String> user = ArgumentCaptor.forClass(String.class);
        verify(llmClient, times(2)).complete(anyString(), user.capture());
        assertThat(user.getAllValues().get(1)).contains("rejected").contains("no JSON object");
    }

    @Test
    void failsWithAClearErrorAfterTheSingleRetryAlsoFails() {
        retrievalFindsThePastIncident();
        when(llmClient.complete(anyString(), anyString())).thenReturn("not json", "still not json");

        assertThatThrownBy(() -> service.triage(current.getId()))
                .isInstanceOf(LlmOutputException.class)
                .hasMessageContaining("2 attempts").hasMessageContaining("no JSON object");
        verify(llmClient, times(2)).complete(anyString(), anyString()); // exactly one retry, never more
    }

    @Test
    void rejectsReferencesToIdsThatWereNeverInTheContext() {
        retrievalFindsThePastIncident();
        UUID invented = UUID.randomUUID();
        when(llmClient.complete(anyString(), anyString()))
                .thenReturn(llmJson("HIGH", "incidentId", invented))
                .thenReturn(llmJson("HIGH", "incidentId", past.getId()));

        TriageResult result = service.triage(current.getId());

        assertThat(result.references()).singleElement().satisfies(r -> assertThat(r.incidentId()).isEqualTo(past.getId()));
        ArgumentCaptor<String> user = ArgumentCaptor.forClass(String.class);
        verify(llmClient, times(2)).complete(anyString(), user.capture());
        assertThat(user.getAllValues().get(1)).contains(invented.toString()).contains("not in the provided context");
    }

    @Test
    void acceptsRunbookReferencesThatWereRetrieved() {
        UUID runbookId = UUID.randomUUID();
        when(retrievalService.retrieve(current)).thenReturn(new RetrievalResult(List.of(),
                List.of(new RunbookHit(runbookId, "Pool exhaustion", "restart", 0.8))));
        when(llmClient.complete(anyString(), anyString())).thenReturn(llmJson("MEDIUM", "runbookId", runbookId));

        assertThat(service.triage(current.getId()).references())
                .singleElement().satisfies(r -> assertThat(r.runbookId()).isEqualTo(runbookId));
    }

    @Test
    void doesNotRetryWhenTheLlmIsUnreachable() {
        retrievalFindsThePastIncident();
        when(llmClient.complete(anyString(), anyString())).thenThrow(new LlmUnavailableException("ollama down", null));

        assertThatThrownBy(() -> service.triage(current.getId())).isInstanceOf(LlmUnavailableException.class);
        verify(llmClient, times(1)).complete(anyString(), anyString());
    }

    @Test
    void unknownIncidentFailsBeforeAnyRetrievalOrLlmCall() {
        UUID id = UUID.randomUUID();
        when(incidentService.get(id)).thenThrow(new IncidentNotFoundException(id));

        assertThatThrownBy(() -> service.triage(id)).isInstanceOf(IncidentNotFoundException.class);
        verify(retrievalService, never()).retrieve(org.mockito.ArgumentMatchers.any());
        verifyNoInteractions(llmClient);
    }

    @Test
    void logsOneStructuredSummaryWithRetrievalCountsAttemptsAndLatency() {
        retrievalFindsThePastIncident();
        when(llmClient.complete(anyString(), anyString())).thenReturn(llmJson("HIGH", "incidentId", past.getId()));

        try (LogCapture logs = LogCapture.of(TriageService.class)) {
            service.triage(current.getId());

            var fields = LogCapture.fields(logs.event("triage completed"));
            assertThat(fields).containsEntry("incidentId", current.getId())
                    .containsEntry("outcome", "OK").containsEntry("attempts", 1)
                    .containsEntry("similarIncidents", 1).containsEntry("runbookHits", 0);
            assertThat((Long) fields.get("llmLatencyMs")).isGreaterThanOrEqualTo(0);
            assertThat((Long) fields.get("totalLatencyMs")).isGreaterThanOrEqualTo(0);
        }
    }

    @Test
    void logsInsufficientDataOutcomeWithoutAnyLlmLatency() {
        when(retrievalService.retrieve(current)).thenReturn(new RetrievalResult(List.of(), List.of()));

        try (LogCapture logs = LogCapture.of(TriageService.class)) {
            service.triage(current.getId());

            assertThat(LogCapture.fields(logs.event("triage completed")))
                    .containsEntry("outcome", "INSUFFICIENT_DATA").containsEntry("attempts", 0)
                    .containsEntry("llmLatencyMs", 0L);
        }
    }

    @Test
    void logsInvalidOutputOutcomeAfterTheRetryAlsoFails() {
        retrievalFindsThePastIncident();
        when(llmClient.complete(anyString(), anyString())).thenReturn("nope", "still nope");

        try (LogCapture logs = LogCapture.of(TriageService.class)) {
            assertThatThrownBy(() -> service.triage(current.getId())).isInstanceOf(LlmOutputException.class);

            assertThat(LogCapture.fields(logs.event("triage completed")))
                    .containsEntry("outcome", "INVALID_LLM_OUTPUT").containsEntry("attempts", 2);
        }
    }
}
