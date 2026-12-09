package com.incidenttriage.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.incidenttriage.support.IntegrationTest;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

/** Every failure, from any layer, must come back as the same JSON error shape. */
@IntegrationTest
class ErrorHandlingIT {

    @Autowired MockMvc mockMvc;

    @Test
    void malformedJsonBodyIs400() throws Exception {
        mockMvc.perform(post("/api/incidents").contentType(MediaType.APPLICATION_JSON).content("{not json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.error").value("Bad Request"))
                .andExpect(jsonPath("$.message", containsString("Malformed JSON")))
                .andExpect(jsonPath("$.timestamp").isNotEmpty());
    }

    @Test
    void unknownEnumValueInBodyNamesTheFieldAndTheAllowedValues() throws Exception {
        mockMvc.perform(post("/api/incidents").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"service\":\"s\",\"severity\":\"BANANA\",\"title\":\"t\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.severity", containsString("CRITICAL")));
    }

    @Test
    void unknownEnumValueInQueryParameterIs400() throws Exception {
        mockMvc.perform(get("/api/incidents").param("severity", "BANANA"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message", containsString("severity")))
                .andExpect(jsonPath("$.message", containsString("CRITICAL")));
    }

    @Test
    void invalidUuidInPathIs400() throws Exception {
        mockMvc.perform(get("/api/incidents/not-a-uuid"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message", containsString("id")));
    }

    @Test
    void unsupportedContentTypeIs415() throws Exception {
        mockMvc.perform(post("/api/incidents").contentType(MediaType.TEXT_PLAIN).content("hello"))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.status").value(415));
    }

    @Test
    void wrongHttpMethodIs405() throws Exception {
        mockMvc.perform(delete("/api/incidents"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.status").value(405));
    }

    @Test
    void unknownPathIs404WithJsonBody() throws Exception {
        mockMvc.perform(get("/api/nope"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404));
    }

    @Test
    void missingMultipartFilePartIs400() throws Exception {
        mockMvc.perform(multipart("/api/runbooks"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message", containsString("file")));
    }

    @Test
    void bodyLargerThanTheConfiguredLimitIs413BeforeItIsParsed() throws Exception {
        String huge = "{\"service\":\"s\",\"severity\":\"LOW\",\"title\":\"t\",\"logText\":\"" + "x".repeat(1_100_000) + "\"}";

        mockMvc.perform(post("/api/incidents").contentType(MediaType.APPLICATION_JSON).content(huge))
                .andExpect(status().isPayloadTooLarge())
                .andExpect(jsonPath("$.status").value(413))
                .andExpect(jsonPath("$.message", containsString("too large")));
    }

    @Test
    void clientSuppliedRequestIdIsEchoedInTheHeaderAndTheErrorBody() throws Exception {
        mockMvc.perform(get("/api/incidents/" + UUID.randomUUID()).header("X-Request-Id", "req-abc-123"))
                .andExpect(status().isNotFound())
                .andExpect(header().string("X-Request-Id", "req-abc-123"))
                .andExpect(jsonPath("$.requestId").value("req-abc-123"));
    }

    @Test
    void aRequestIdIsGeneratedWhenMissingAndUnsafeValuesAreReplaced() throws Exception {
        String generated = mockMvc.perform(get("/api/incidents/" + UUID.randomUUID()))
                .andReturn().getResponse().getHeader("X-Request-Id");
        String replaced = mockMvc.perform(get("/api/incidents/" + UUID.randomUUID())
                        .header("X-Request-Id", "bad id\twith <script>"))
                .andReturn().getResponse().getHeader("X-Request-Id");

        assertThat(generated).isNotBlank();
        assertThat(replaced).isNotBlank().doesNotContain("script");
    }

    @Test
    void successfulResponsesAlsoCarryARequestId() throws Exception {
        mockMvc.perform(get("/actuator/health")).andExpect(header().exists("X-Request-Id"));
        mockMvc.perform(get("/api/incidents").param("service", "none-" + UUID.randomUUID()))
                .andExpect(status().isOk()).andExpect(header().exists("X-Request-Id"));
    }
}
