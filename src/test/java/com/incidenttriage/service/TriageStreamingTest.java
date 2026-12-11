package com.incidenttriage.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.incidenttriage.domain.Incident;
import com.incidenttriage.domain.RetrievalResult;
import com.incidenttriage.domain.Severity;
import com.incidenttriage.domain.SimilarIncident;
import com.incidenttriage.llm.LlmClient;
import com.incidenttriage.llm.LlmUnavailableException;
import com.incidenttriage.llm.PromptBuilder;
import com.incidenttriage.llm.TriageResponseParser;
import com.incidenttriage.llm.TriageResult;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/** Progress events, streaming and metrics of triage. */
@ExtendWith(MockitoExtension.class)
class TriageStreamingTest {

    @Mock IncidentService incidentService;
    @Mock RetrievalService retrievalService;
    @Mock LlmClient llmClient;
    @Mock TriageRunService runService;

    SimpleMeterRegistry registry = new SimpleMeterRegistry();
    TriageService service;
    Incident current;
    Incident past;

    @BeforeEach
    void setUp() {
        service = new TriageService(incidentService, retrievalService, new PromptBuilder(), llmClient,
                new TriageResponseParser(new ObjectMapper()), runService, new TriageMetrics(registry));
        current = new Incident("orders-api", Severity.HIGH, "Checkout timing out", "log", null, "n");
        past = new Incident("orders-api", Severity.HIGH, "Pool exhausted", null, null, "pool");
        past.resolve("slow query", "add index");
        when(incidentService.get(current.getId())).thenReturn(current);
    }

    private String json() {
        return """
                {"likelyRootCause":"Slow query","suggestedFixes":["Add an index"],"confidence":"HIGH",
                 "references":[{"incidentId":"%s","snippet":"same"}]}""".formatted(past.getId());
    }

    private static class Recorder implements TriageListener {
        final List<String> events = new ArrayList<>();
        @Override public void status(String step) { events.add("status:" + step); }
        @Override public void token(String text) { events.add("token:" + text); }
    }

    @Test
    void streamsTheModelReplyAndReportsStepsInOrder() {
        when(retrievalService.retrieve(current)).thenReturn(
                new RetrievalResult(List.of(new SimilarIncident(past, 0.9)), List.of()));
        String reply = json();
        when(llmClient.stream(anyString(), anyString(), any())).thenAnswer(inv -> {
            Consumer<String> onToken = inv.getArgument(2);
            onToken.accept(reply.substring(0, 10));
            onToken.accept(reply.substring(10));
            return reply;
        });
        Recorder recorder = new Recorder();

        TriageResult result = service.triage(current.getId(), recorder);

        assertThat(result.likelyRootCause()).isEqualTo("Slow query");
        assertThat(recorder.events).containsExactly("status:retrieving", "status:generating",
                "token:" + reply.substring(0, 10), "token:" + reply.substring(10));
        verify(llmClient, never()).complete(anyString(), anyString());
    }

    @Test
    void anInvalidFirstReplyReportsARetry() {
        when(retrievalService.retrieve(current)).thenReturn(
                new RetrievalResult(List.of(new SimilarIncident(past, 0.9)), List.of()));
        when(llmClient.stream(anyString(), anyString(), any())).thenReturn("not json", json());
        Recorder recorder = new Recorder();

        service.triage(current.getId(), recorder);

        assertThat(recorder.events).contains("status:generating", "status:retrying");
    }

    @Test
    void countsOutcomesInMetrics() {
        when(retrievalService.retrieve(current)).thenReturn(new RetrievalResult(List.of(), List.of()));

        service.triage(current.getId());

        assertThat(registry.counter("triage.requests", "outcome", "INSUFFICIENT_DATA").count()).isEqualTo(1.0);
        assertThat(registry.find("triage.duration").timer().count()).isEqualTo(1);
    }

    @Test
    void anUnreachableModelIsCountedAndRethrown() {
        when(retrievalService.retrieve(current)).thenReturn(
                new RetrievalResult(List.of(new SimilarIncident(past, 0.9)), List.of()));
        when(llmClient.complete(anyString(), anyString())).thenThrow(new LlmUnavailableException("down", null));

        assertThatThrownBy(() -> service.triage(current.getId())).isInstanceOf(LlmUnavailableException.class);

        assertThat(registry.counter("triage.requests", "outcome", "LLM_UNAVAILABLE").count()).isEqualTo(1.0);
    }
}
