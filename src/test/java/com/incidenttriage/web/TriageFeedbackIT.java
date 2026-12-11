package com.incidenttriage.web;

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

/** Rating a triage answer and reading the accuracy statistics over HTTP. */
@IntegrationTest
@TestPropertySource(properties = "triage.test.database=triage-feedback")
class TriageFeedbackIT {

    @Autowired MockMvc mockMvc;

    private String submit() throws Exception {
        String body = """
                {"service":"feedback-svc","severity":"HIGH","title":"Zebra cache stampede",
                 "logText":"zebra cache stampede detected on quokka node"}""";
        String response = mockMvc.perform(post("/api/incidents").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return JsonPath.read(response, "$.id");
    }

    @Test
    void ratingBeforeAnyTriageIsRejectedWith409() throws Exception {
        String id = submit();

        mockMvc.perform(post("/api/incidents/" + id + "/triage/feedback").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"verdict\":\"CORRECT\"}"))
                .andExpect(status().isConflict());
    }

    @Test
    void anUnknownVerdictIsRejectedWith400() throws Exception {
        String id = submit();

        mockMvc.perform(post("/api/incidents/" + id + "/triage/feedback").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"verdict\":\"MAYBE\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void aTriagedAndRatedIncidentShowsUpInTheStatistics() throws Exception {
        String id = submit();
        mockMvc.perform(post("/api/incidents/" + id + "/triage")).andExpect(status().isOk());

        mockMvc.perform(post("/api/incidents/" + id + "/triage/feedback").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"verdict\":\"CORRECT\",\"comment\":\"spot on\"}"))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/api/stats/triage"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalRuns", greaterThanOrEqualTo(1)));
    }

    @Test
    void feedbackForAnUnknownIncidentIs404() throws Exception {
        mockMvc.perform(post("/api/incidents/" + java.util.UUID.randomUUID() + "/triage/feedback")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"verdict\":\"CORRECT\"}"))
                .andExpect(status().isNotFound());
    }
}
