package com.incidenttriage.web;

import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.incidenttriage.PgVectorTestContainerConfig;
import com.jayway.jsonpath.JsonPath;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
@Import(PgVectorTestContainerConfig.class)
class IncidentControllerIT {

    @Autowired MockMvc mockMvc;

    private String json(String service, String severity, String title) {
        return """
                {"service":"%s","severity":"%s","title":"%s",
                 "logText":"2024-05-01T12:30:45Z ERROR HikariPool-1 timed out after 30000ms",
                 "stackTrace":"java.sql.SQLTransientConnectionException\\n\\tat com.acme.Repo.find(Repo.java:42)"}
                """.formatted(service, severity, title);
    }

    private String create(String service, String severity) throws Exception {
        String body = mockMvc.perform(post("/api/incidents").contentType(MediaType.APPLICATION_JSON)
                        .content(json(service, severity, "Pool exhausted")))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.id");
    }

    @Test
    void createReturns201WithNormalizedTextAndOpenStatus() throws Exception {
        mockMvc.perform(post("/api/incidents").contentType(MediaType.APPLICATION_JSON)
                        .content(json("orders-api", "HIGH", "Pool exhausted")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").isNotEmpty())
                .andExpect(jsonPath("$.status").value("OPEN"))
                .andExpect(jsonPath("$.severity").value("HIGH"))
                .andExpect(jsonPath("$.normalizedText", containsString("<TS> ERROR HikariPool-<NUM>")))
                .andExpect(jsonPath("$.normalizedText", not(containsString("2024-05-01"))));
    }

    @Test
    void createRejectsBlankTitleAndMissingSeverityWithFieldErrors() throws Exception {
        mockMvc.perform(post("/api/incidents").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"service\":\"orders-api\",\"title\":\" \"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.fieldErrors.title").isNotEmpty())
                .andExpect(jsonPath("$.fieldErrors.severity").isNotEmpty());
    }

    @Test
    void createRejectsOversizedLogText() throws Exception {
        String huge = "x".repeat(50_001);
        mockMvc.perform(post("/api/incidents").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"service\":\"s\",\"severity\":\"LOW\",\"title\":\"t\",\"logText\":\"" + huge + "\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.logText").isNotEmpty());
    }

    @Test
    void getByIdReturnsTheIncident() throws Exception {
        String id = create("billing-" + UUID.randomUUID(), "MEDIUM");

        mockMvc.perform(get("/api/incidents/" + id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(id))
                .andExpect(jsonPath("$.title").value("Pool exhausted"));
    }

    @Test
    void getUnknownIdReturns404WithJsonError() throws Exception {
        mockMvc.perform(get("/api/incidents/" + UUID.randomUUID()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.message", containsString("Incident not found")));
    }

    @Test
    void listFiltersByServiceAndSeverity() throws Exception {
        String svc = "list-" + UUID.randomUUID();
        create(svc, "LOW");
        create(svc, "HIGH");
        create("other-" + UUID.randomUUID(), "HIGH");

        mockMvc.perform(get("/api/incidents").param("service", svc))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)));

        mockMvc.perform(get("/api/incidents").param("service", svc).param("severity", "HIGH"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].severity").value("HIGH"));

        mockMvc.perform(get("/api/incidents").param("service", svc).param("status", "RESOLVED"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(0)));
    }
}
