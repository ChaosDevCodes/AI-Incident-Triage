package com.incidenttriage.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ch.qos.logback.classic.spi.ILoggingEvent;
import com.incidenttriage.support.IntegrationTest;
import com.incidenttriage.support.LogCapture;
import com.incidenttriage.support.StubChatModel;
import com.jayway.jsonpath.JsonPath;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

/** Logs carry ids, counts, scores and latencies, never incident content, prompts or secrets. */
@IntegrationTest
class SensitiveDataNotLoggedIT {

    @Autowired MockMvc mockMvc;
    @Autowired StubChatModel stubChat;

    private String submit(String json) throws Exception {
        String body = mockMvc.perform(post("/api/incidents").contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.id");
    }

    @Test
    void secretsInIncidentTextNeverReachTheLogs() throws Exception {
        stubChat.reset(StubChatModel.Mode.CITE_CONTEXT);
        String secretLog = "ERROR vault handshake failed password=hunter2 api_key=sk-LIVE-SECRET-123 jwt eyJhbGciOiJIUzI1NiJ9 "
                + "zorblax quillfeather flumdinger";
        String incident = """
                {"service":"vault-client","severity":"HIGH","title":"Vault handshake failed zorblax quillfeather",
                 "logText":"%s"}""".formatted(secretLog);

        try (LogCapture logs = LogCapture.root()) {
            String past = submit(incident);
            mockMvc.perform(post("/api/incidents/" + past + "/resolution").contentType(MediaType.APPLICATION_JSON)
                    .content("{\"rootCause\":\"leaked token rotated\",\"fix\":\"rotate tokens\"}")).andExpect(status().isOk());
            String current = submit(incident);
            mockMvc.perform(post("/api/incidents/" + current + "/triage")).andExpect(status().isOk());

            List<ILoggingEvent> events = logs.events();
            assertThat(events).isNotEmpty();
            assertThat(events).allSatisfy(e -> assertThat(LogCapture.everything(e))
                    .doesNotContain("hunter2").doesNotContain("sk-LIVE-SECRET").doesNotContain("eyJhbGci")
                    .doesNotContain("flumdinger").doesNotContain("CURRENT INCIDENT").doesNotContain("leaked token rotated"));
            // ...while the useful, safe summary IS there
            assertThat(events).anyMatch(e -> e.getFormattedMessage().equals("triage completed"));
        }
    }
}
