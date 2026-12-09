package com.incidenttriage.web;

import static org.hamcrest.Matchers.greaterThan;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.incidenttriage.support.IntegrationTest;
import com.jayway.jsonpath.JsonPath;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

/** Submit -> similar flow against real pgvector, using the deterministic fake embedding model. */
@IntegrationTest
class SimilarityFlowIT {

    @Autowired MockMvc mockMvc;

    // Vocabulary here is deliberately unique to this test so other tests' rows in the shared DB cannot match.
    private static final String TLS_MONDAY = """
            {"service":"payments-gateway","severity":"CRITICAL","title":"TLS certificate expired on upstream bank endpoint",
             "logText":"2024-05-01T09:00:01Z ERROR SSLHandshakeException certificate_expired bank endpoint 10.0.0.5:443 after 120ms"}""";
    private static final String TLS_FRIDAY = """
            {"service":"payments-gateway","severity":"CRITICAL","title":"TLS certificate expired on upstream bank endpoint",
             "logText":"2024-05-10T17:45:59Z ERROR SSLHandshakeException certificate_expired bank endpoint 10.9.9.9:443 after 987ms"}""";
    private static final String SEARCH_OOM = """
            {"service":"search-indexer","severity":"HIGH","title":"Indexer heap exhausted during bulk reindex",
             "logText":"java.lang.OutOfMemoryError Java heap space while merging lucene segments"}""";

    private String submit(String body, String expectedStatus) throws Exception {
        String response = mockMvc.perform(post("/api/incidents").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(response, expectedStatus);
    }

    @Test
    void secondOccurrenceOfTheSameErrorMatchesTheFirstWithHighScoreAndNotAnUnrelatedOne() throws Exception {
        String monday = submit(TLS_MONDAY, "$.id");
        String oom = submit(SEARCH_OOM, "$.id");

        mockMvc.perform(post("/api/incidents").contentType(MediaType.APPLICATION_JSON).content(TLS_FRIDAY))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.similarIncidents[*].incidentId", hasItem(monday)))
                .andExpect(jsonPath("$.similarIncidents[*].incidentId", not(hasItem(oom))))
                .andExpect(jsonPath("$.similarIncidents[0].score", greaterThan(0.9)))
                .andExpect(jsonPath("$.similarIncidents[0].title").isNotEmpty());
    }

    @Test
    void similarEndpointReturnsPastIncidentsOnlyAndNeverTheIncidentItself() throws Exception {
        String monday = submit(TLS_MONDAY, "$.id");
        String friday = submit(TLS_FRIDAY, "$.id");
        String oom = submit(SEARCH_OOM, "$.id");

        mockMvc.perform(get("/api/incidents/" + friday + "/similar"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].incidentId", hasItem(monday)))
                .andExpect(jsonPath("$[*].incidentId", not(hasItem(friday))))
                .andExpect(jsonPath("$[*].incidentId", not(hasItem(oom))));
    }

    @Test
    void similarForUnknownIncidentIs404() throws Exception {
        mockMvc.perform(get("/api/incidents/" + UUID.randomUUID() + "/similar"))
                .andExpect(status().isNotFound());
    }
}
