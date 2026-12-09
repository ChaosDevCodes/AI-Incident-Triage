package com.incidenttriage.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.incidenttriage.support.IntegrationTest;
import com.incidenttriage.support.StubChatModel;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

/** Seeding only runs into an empty database, so this class gets its own isolated one (see the property below). */
@IntegrationTest
// The fake embedding is purely lexical, so a short incident vs a long runbook chunk scores very low (real embeddings
// behave differently). This test is about wiring and ranking, not threshold calibration, so the runbook threshold is
// lowered to ~0 here: it shows the threshold is a plain config knob and that the RIGHT runbook still ranks first.
@TestPropertySource(properties = {"triage.test.database=seed-admin", "triage.retrieval.runbook-min-score=0.05"})
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class SeedAdminIT {

    @Autowired MockMvc mockMvc;
    @Autowired StubChatModel stubChat;

    @Test
    @Order(1)
    void seedLoadsThirtyIncidentsTwentyFourResolvedAndThreeRunbooks() throws Exception {
        mockMvc.perform(post("/api/admin/seed"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.seeded").value(true))
                .andExpect(jsonPath("$.incidents").value(30))
                .andExpect(jsonPath("$.resolved").value(24))
                .andExpect(jsonPath("$.runbooks").value(3));

        mockMvc.perform(get("/api/incidents").param("size", "100"))
                .andExpect(jsonPath("$", hasSize(30)));
        mockMvc.perform(get("/api/incidents").param("status", "RESOLVED").param("size", "100"))
                .andExpect(jsonPath("$", hasSize(24)));
    }

    @Test
    @Order(2)
    void seedingAgainDoesNotDuplicateAnything() throws Exception {
        mockMvc.perform(post("/api/admin/seed"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.seeded").value(false))
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("force=true")));

        mockMvc.perform(get("/api/incidents").param("size", "100")).andExpect(jsonPath("$", hasSize(30)));
    }

    @Test
    @Order(3)
    void aNewIncidentLikeASeededOneIsTriagedUsingTheSeededResolutionAndRunbook() throws Exception {
        stubChat.reset(StubChatModel.Mode.CITE_CONTEXT);
        String body = mockMvc.perform(post("/api/incidents").contentType(MediaType.APPLICATION_JSON).content("""
                        {"service":"orders-api","severity":"HIGH","title":"Checkout requests failing: database connection pool exhausted",
                         "logText":"2024-11-04T09:12:31.204Z ERROR [http-nio-8080-exec-12] HikariPool-1 - Connection is not available, request timed out after 30000ms (total=50, active=50, idle=0, waiting=41) host=10.20.4.18"}"""))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.indexed").value(true))
                .andExpect(jsonPath("$.similarIncidents[0].score", greaterThanOrEqualTo(0.65)))
                .andReturn().getResponse().getContentAsString();
        String id = JsonPath.read(body, "$.id");

        mockMvc.perform(post("/api/incidents/" + id + "/triage"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.references[0].incidentId").isNotEmpty());

        // The seeded resolution and the seeded runbook both reached the prompt.
        String prompt = stubChat.lastUserPrompt();
        assertThat(prompt).contains("statement timeout").contains("read replica");
        String firstRunbookHeader = prompt.lines().filter(l -> l.startsWith("[RUNBOOK ")).findFirst().orElseThrow();
        assertThat(firstRunbookHeader).as("the pool runbook ranks first").contains("\"Database connection pool exhaustion\"");
    }

    @Test
    @Order(4)
    void reindexReEmbedsEveryIncidentAndReportsTheCount() throws Exception {
        mockMvc.perform(post("/api/admin/reindex"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reindexed").value(31)); // 30 seeded + the one submitted in the previous test
    }
}
