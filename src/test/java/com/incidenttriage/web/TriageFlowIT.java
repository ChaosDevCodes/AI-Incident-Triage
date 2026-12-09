package com.incidenttriage.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.incidenttriage.support.IntegrationTest;
import com.incidenttriage.support.StubChatModel;
import com.incidenttriage.support.StubChatModel.Mode;
import com.jayway.jsonpath.JsonPath;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

/** Resolution and triage over HTTP, with real pgvector, fake embeddings and a stub LLM. */
@IntegrationTest
class TriageFlowIT {

    @Autowired MockMvc mockMvc;
    @Autowired StubChatModel stubChat;

    // Vocabulary unique to this test class so rows from other tests cannot match.
    private static String sentinelIncident(String timestamp, String ip, String millis, String uniqueWords) {
        return """
                {"service":"cache-tier","severity":"HIGH","title":"Redis sentinel failover storm after quorum loss",
                 "logText":"%s WARN sentinel +sdown master mymaster %s failover quorum not reached after %sms %s"}"""
                .formatted(timestamp, ip, millis, uniqueWords);
    }

    /** Letters-only random words: unique per scenario so identical text from other tests cannot tie for best match. */
    private static String uniqueWords() {
        return java.util.stream.IntStream.range(0, 3)
                .mapToObj(i -> UUID.randomUUID().toString().replaceAll("[^a-f]", "x"))
                .collect(java.util.stream.Collectors.joining(" "));
    }

    private static final String UNRELATED = """
            {"service":"lab","severity":"LOW","title":"Quantum flux capacitor overheated",
             "logText":"temporal coil thermal runaway detected in chrono chamber"}""";

    @BeforeEach
    void resetStub() {
        stubChat.reset(Mode.CITE_CONTEXT);
    }

    private String submit(String body) throws Exception {
        String response = mockMvc.perform(post("/api/incidents").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return JsonPath.read(response, "$.id");
    }

    private void resolve(String id, String rootCause, String fix) throws Exception {
        mockMvc.perform(post("/api/incidents/" + id + "/resolution").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rootCause\":\"%s\",\"fix\":\"%s\"}".formatted(rootCause, fix)))
                .andExpect(status().isOk());
    }

    /** Past incident that is resolved, plus a new incident with the same symptoms. Returns the new id. */
    private String[] resolvedPastAndNewOccurrence() throws Exception {
        String words = uniqueWords();
        String past = submit(sentinelIncident("2024-05-01T09:00:01Z", "10.0.0.5", "120", words));
        resolve(past, "Sentinel quorum configured as 3 of 3", "Set sentinel quorum to 2");
        return new String[] {past, submit(sentinelIncident("2024-05-10T17:45:59Z", "10.9.9.9", "987", words))};
    }

    @Test
    void resolutionStoresRootCauseAndFixAndMarksTheIncidentResolved() throws Exception {
        String id = submit(UNRELATED);

        mockMvc.perform(post("/api/incidents/" + id + "/resolution").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rootCause\":\"Coil overheated\",\"fix\":\"Replaced the coil\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("RESOLVED"))
                .andExpect(jsonPath("$.rootCause").value("Coil overheated"))
                .andExpect(jsonPath("$.fix").value("Replaced the coil"))
                .andExpect(jsonPath("$.resolvedAt").isNotEmpty());
    }

    @Test
    void resolvingTwiceIs409ValidationIs400AndUnknownIs404() throws Exception {
        String id = submit(UNRELATED);
        resolve(id, "cause", "fix");

        mockMvc.perform(post("/api/incidents/" + id + "/resolution").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rootCause\":\"again\",\"fix\":\"again\"}"))
                .andExpect(status().isConflict());
        mockMvc.perform(post("/api/incidents/" + submit(UNRELATED) + "/resolution")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"rootCause\":\" \"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.rootCause").isNotEmpty())
                .andExpect(jsonPath("$.fieldErrors.fix").isNotEmpty());
        mockMvc.perform(post("/api/incidents/" + UUID.randomUUID() + "/resolution")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"rootCause\":\"a\",\"fix\":\"b\"}"))
                .andExpect(status().isNotFound());
    }

    @Test
    void triageCitesTheResolvedPastIncidentAndThePromptCarriesItsRecordedRootCause() throws Exception {
        String[] ids = resolvedPastAndNewOccurrence();

        mockMvc.perform(post("/api/incidents/" + ids[1] + "/triage"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.likelyRootCause").isNotEmpty())
                .andExpect(jsonPath("$.suggestedFixes", hasSize(1)))
                .andExpect(jsonPath("$.confidence").value("MEDIUM"))
                .andExpect(jsonPath("$.references[0].incidentId").value(ids[0]))
                .andExpect(jsonPath("$.references[0].runbookId").doesNotExist())
                .andExpect(jsonPath("$.references[0].snippet").isNotEmpty());

        // The learning loop: what the engineer recorded at resolution time is now grounding context.
        assertThat(stubChat.lastUserPrompt())
                .contains("Sentinel quorum configured as 3 of 3").contains("Set sentinel quorum to 2");
    }

    @Test
    void triageSaysInsufficientDataAndNeverCallsTheLlmWhenNothingRelevantExists() throws Exception {
        String id = submit(UNRELATED);

        mockMvc.perform(post("/api/incidents/" + id + "/triage"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.likelyRootCause").value("insufficient data"))
                .andExpect(jsonPath("$.confidence").value("NONE"))
                .andExpect(jsonPath("$.suggestedFixes", hasSize(0)))
                .andExpect(jsonPath("$.references", hasSize(0)));
        assertThat(stubChat.calls()).isZero();
    }

    @Test
    void triageRecoversWhenTheFirstReplyIsGarbageAndTheRetryIsValid() throws Exception {
        String[] ids = resolvedPastAndNewOccurrence();
        stubChat.reset(Mode.GARBAGE_THEN_CITE_CONTEXT);

        mockMvc.perform(post("/api/incidents/" + ids[1] + "/triage"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.references[0].incidentId").value(ids[0]));
        assertThat(stubChat.calls()).isEqualTo(2);
        assertThat(stubChat.lastUserPrompt()).contains("rejected");
    }

    @Test
    void triageReturns502AfterTwoGarbageReplies() throws Exception {
        String[] ids = resolvedPastAndNewOccurrence();
        stubChat.reset(Mode.GARBAGE);

        mockMvc.perform(post("/api/incidents/" + ids[1] + "/triage"))
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.status").value(502))
                .andExpect(jsonPath("$.message", containsString("valid triage answer")));
        assertThat(stubChat.calls()).isEqualTo(2);
    }

    @Test
    void triageReturns503WhenTheLlmIsDownWithoutRetrying() throws Exception {
        String[] ids = resolvedPastAndNewOccurrence();
        stubChat.reset(Mode.DOWN);

        mockMvc.perform(post("/api/incidents/" + ids[1] + "/triage"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.status").value(503));
        assertThat(stubChat.calls()).isEqualTo(1);
    }

    @Test
    void triageOfUnknownIncidentIs404() throws Exception {
        mockMvc.perform(post("/api/incidents/" + UUID.randomUUID() + "/triage")).andExpect(status().isNotFound());
    }
}
