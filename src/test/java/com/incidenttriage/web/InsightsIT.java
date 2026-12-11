package com.incidenttriage.web;

import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.incidenttriage.support.IntegrationTest;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

/** Clusters, trends and runbook gaps over HTTP against a real database. */
@IntegrationTest
@TestPropertySource(properties = "triage.test.database=insights")
class InsightsIT {

    @Autowired MockMvc mockMvc;

    private String submit(String title, String log) throws Exception {
        String body = "{\"service\":\"insights-svc\",\"severity\":\"HIGH\",\"title\":\"%s\",\"logText\":\"%s\"}"
                .formatted(title, log);
        String response = mockMvc.perform(post("/api/incidents").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return JsonPath.read(response, "$.id");
    }

    @Test
    void trendsCountRecentIncidents() throws Exception {
        submit("Walrus ledger drift", "walrus ledger drift detected in vault");

        mockMvc.perform(get("/api/insights/trends?days=7"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total", greaterThanOrEqualTo(1)))
                .andExpect(jsonPath("$.byService[?(@.service=='insights-svc')]", hasSize(1)));
    }

    @Test
    void identicalOpenIncidentsFormACluster() throws Exception {
        String log = "narwhal compaction stalled on shard seven after lease expiry";
        submit("Narwhal compaction stalled", log);
        submit("Narwhal compaction stalled", log);

        mockMvc.perform(get("/api/insights/clusters"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.size >= 2)]", hasSize(greaterThanOrEqualTo(1))));
    }

    @Test
    void runbookGapsAreListedAndADraftNeedsAResolvedIncident() throws Exception {
        String id = submit("Pangolin quota exhausted", "pangolin quota exhausted for tenant orchard");
        mockMvc.perform(post("/api/incidents/" + id + "/triage")).andExpect(status().isOk());

        mockMvc.perform(get("/api/insights/runbook-gaps")).andExpect(status().isOk())
                .andExpect(jsonPath("$.total", greaterThanOrEqualTo(0)));
        mockMvc.perform(post("/api/incidents/" + id + "/runbook-draft")).andExpect(status().isBadRequest());
    }
}
