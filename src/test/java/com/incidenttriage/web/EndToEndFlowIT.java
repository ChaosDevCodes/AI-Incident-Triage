package com.incidenttriage.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.greaterThan;
import static org.hamcrest.Matchers.hasItem;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.incidenttriage.support.IntegrationTest;
import com.incidenttriage.support.StubChatModel;
import com.jayway.jsonpath.JsonPath;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;

/**
 * The whole product story in one test: runbook upload -> submit -> similar -> triage -> resolve -> triage again.
 * Real HTTP layer, real pgvector (Testcontainers), fake embeddings, stub LLM. No Ollama, no network.
 */
@IntegrationTest
class EndToEndFlowIT {

    @Autowired MockMvc mockMvc;
    @Autowired StubChatModel stubChat;

    // Invented vocabulary so no other test's data can match.
    private static final String RUNBOOK = """
            # Quibblefrost ingestion stall

            ## Symptoms
            Quibblefrost ingestion stalls when the wumblefax queue backs up and offsets stop moving.

            ## Mitigation
            Drain the wumblefax queue and restart the quibblefrost ingester.
            """;

    private static String incidentJson(String title, String log) {
        return """
                {"service":"quibble-ingest","severity":"HIGH","title":"%s","logText":"%s"}""".formatted(title, log);
    }

    private String submit(String json) throws Exception {
        String body = mockMvc.perform(post("/api/incidents").contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.id");
    }

    @Test
    void theKnowledgeBaseImprovesAsRunbooksAndResolutionsAreAdded() throws Exception {
        stubChat.reset(StubChatModel.Mode.CITE_CONTEXT);

        // 1. A past incident is recorded, but nobody has resolved it yet.
        String past = submit(incidentJson("Zanzibar flux ingester stalled by gloopnix backlog",
                "2024-05-01T09:00:00Z ERROR zanzibar flux ingester stalled gloopnix backlog offsets frozen after 900ms"));

        // 2. The same problem happens again: submit finds the past incident and returns it with a score.
        String current = null;
        String currentBody = mockMvc.perform(post("/api/incidents").contentType(MediaType.APPLICATION_JSON)
                        .content(incidentJson("Zanzibar flux ingester stalled by gloopnix backlog",
                                "2024-05-09T18:30:00Z ERROR zanzibar flux ingester stalled gloopnix backlog offsets frozen after 450ms")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.similarIncidents[*].incidentId", hasItem(past)))
                .andExpect(jsonPath("$.similarIncidents[0].score", greaterThan(0.9)))
                .andReturn().getResponse().getContentAsString();
        current = JsonPath.read(currentBody, "$.id");

        // 3. The dedicated endpoint agrees (and never lists the incident itself).
        mockMvc.perform(get("/api/incidents/" + current + "/similar"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].incidentId", hasItem(past)));

        // 4. Triage refuses to guess: the similar incident has no recorded cause or fix, and there is no runbook.
        mockMvc.perform(post("/api/incidents/" + current + "/triage"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.likelyRootCause").value("insufficient data"));
        assertThat(stubChat.calls()).as("no LLM call without grounding").isZero();

        // 5. An engineer resolves the past incident, recording what really happened.
        mockMvc.perform(post("/api/incidents/" + past + "/resolution").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rootCause\":\"gloopnix consumer deadlocked\",\"fix\":\"restart gloopnix and cap its backlog\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("RESOLVED"));

        // 6. Same triage request, now grounded: the answer cites the resolved incident and the prompt carried its fix.
        mockMvc.perform(post("/api/incidents/" + current + "/triage"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.references[0].incidentId").value(past))
                .andExpect(jsonPath("$.confidence").value("MEDIUM"));
        assertThat(stubChat.calls()).isEqualTo(1);
        assertThat(stubChat.lastUserPrompt()).contains("gloopnix consumer deadlocked").contains("restart gloopnix");

        // 7. Uploading a runbook adds a second kind of grounding: an unrelated-to-history incident can now be triaged.
        mockMvc.perform(multipart("/api/runbooks").file(new MockMultipartFile("file", "quibblefrost.md",
                        "text/markdown", RUNBOOK.getBytes(StandardCharsets.UTF_8))))
                .andExpect(status().isCreated());
        String fresh = submit(incidentJson("Quibblefrost ingestion stalls and wumblefax queue backs up",
                "quibblefrost ingestion stalls wumblefax queue backs up offsets stop moving"));
        stubChat.reset(StubChatModel.Mode.CITE_CONTEXT);
        String runbookId = JsonPath.read(mockMvc.perform(post("/api/incidents/" + fresh + "/triage"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.references[0].runbookId").isNotEmpty())
                .andReturn().getResponse().getContentAsString(), "$.references[0].runbookId");
        assertThat(stubChat.lastUserPrompt()).contains("[RUNBOOK " + runbookId + "]").contains("Drain the wumblefax queue");

        // 8. Finally the new incident is resolved, closing the loop.
        mockMvc.perform(post("/api/incidents/" + current + "/resolution").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rootCause\":\"same gloopnix deadlock\",\"fix\":\"applied the same restart\"}"))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/incidents/" + current))
                .andExpect(jsonPath("$.status").value("RESOLVED"))
                .andExpect(jsonPath("$.rootCause").value("same gloopnix deadlock"));
    }
}
