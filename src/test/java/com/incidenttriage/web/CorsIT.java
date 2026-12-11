package com.incidenttriage.web;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.incidenttriage.support.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;

/**
 * The Angular dev server runs on http://localhost:4200 and the API on :8080: different origins, so the browser
 * sends a "preflight" OPTIONS request first and blocks the real call unless the API answers it correctly.
 */
@IntegrationTest
class CorsIT {

    @Autowired MockMvc mockMvc;

    @Test
    void preflightFromTheAngularDevServerIsAllowed() throws Exception {
        mockMvc.perform(options("/api/incidents")
                        .header("Origin", "http://localhost:4200")
                        .header("Access-Control-Request-Method", "POST")
                        .header("Access-Control-Request-Headers", "content-type"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", "http://localhost:4200"))
                .andExpect(header().string("Access-Control-Allow-Methods", org.hamcrest.Matchers.containsString("POST")));
    }

    @Test
    void preflightForPatchIsAllowedSoTheUiCanSetServiceAndSeverity() throws Exception {
        mockMvc.perform(options("/api/incidents/00000000-0000-0000-0000-000000000000")
                        .header("Origin", "http://localhost:4200")
                        .header("Access-Control-Request-Method", "PATCH")
                        .header("Access-Control-Request-Headers", "content-type"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Methods", org.hamcrest.Matchers.containsString("PATCH")));
    }

    @Test
    void actualRequestsFromTheDevServerCarryTheAllowOriginHeader() throws Exception {
        mockMvc.perform(get("/api/incidents").header("Origin", "http://localhost:4200"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", "http://localhost:4200"))
                // the UI shows this id in error messages, and browsers hide non-safelisted headers unless exposed
                .andExpect(header().string("Access-Control-Expose-Headers", org.hamcrest.Matchers.containsString("X-Request-Id")));
    }

    @Test
    void otherOriginsAreRejected() throws Exception {
        mockMvc.perform(options("/api/incidents")
                        .header("Origin", "http://evil.example")
                        .header("Access-Control-Request-Method", "POST"))
                .andExpect(status().isForbidden());
    }
}
