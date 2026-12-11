package com.incidenttriage.webhook;

import static org.hamcrest.Matchers.hasSize;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.incidenttriage.domain.Incident;
import com.incidenttriage.service.IncidentService;
import com.incidenttriage.service.StoredIncident;
import com.incidenttriage.service.SubmitIncidentCommand;
import com.incidenttriage.service.TriageService;
import java.time.Instant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/** Webhook endpoints without a database: a standalone MockMvc around the controllers with a mocked service. */
@ExtendWith(MockitoExtension.class)
class WebhookControllerTest {

    @Mock IncidentService incidentService;
    @Mock SlackCommandService slackCommands;

    private MockMvc mvc(String token, String slackSecret) {
        var props = new WebhookProperties(token, slackSecret, "http://x");
        return MockMvcBuilders.standaloneSetup(new WebhookController(incidentService, props),
                new SlackController(slackCommands, props)).build();
    }

    private static final String ALERTS = """
            {"status":"firing","alerts":[
              {"status":"firing","labels":{"alertname":"A","service":"orders"},"annotations":{"summary":"s"},"fingerprint":"1"},
              {"status":"resolved","labels":{"alertname":"B"},"annotations":{}},
              {"status":"firing","labels":{"alertname":"C"},"annotations":{}}]}""";

    @BeforeEach
    void stub() {
        org.mockito.Mockito.lenient().when(incidentService.store(any(SubmitIncidentCommand.class)))
                .thenAnswer(i -> new StoredIncident(new Incident(null, null, "t", "l", null, "n"), true));
    }

    @Test
    void disabledUntilATokenIsConfigured() throws Exception {
        mvc("", "").perform(post("/api/webhooks/alertmanager").contentType(MediaType.APPLICATION_JSON).content(ALERTS))
                .andExpect(status().isForbidden());
        verify(incidentService, never()).store(any());
    }

    @Test
    void rejectsAMissingOrWrongToken() throws Exception {
        MockMvc mvc = mvc("t0ken", "");
        mvc.perform(post("/api/webhooks/alertmanager").contentType(MediaType.APPLICATION_JSON).content(ALERTS))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/api/webhooks/alertmanager").header("X-Webhook-Token", "nope")
                .contentType(MediaType.APPLICATION_JSON).content(ALERTS)).andExpect(status().isUnauthorized());
    }

    @Test
    void createsAnIncidentPerFiringAlertAndSkipsResolvedOnes() throws Exception {
        mvc("t0ken", "").perform(post("/api/webhooks/alertmanager").header("X-Webhook-Token", "t0ken")
                        .contentType(MediaType.APPLICATION_JSON).content(ALERTS))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.created").value(2))
                .andExpect(jsonPath("$.skipped").value(1))
                .andExpect(jsonPath("$.incidentIds", hasSize(2)));
        verify(incidentService, times(2)).store(any());
    }

    @Test
    void genericPayloadNeedsATitle() throws Exception {
        MockMvc mvc = mvc("t0ken", "");
        mvc.perform(post("/api/webhooks/generic").header("X-Webhook-Token", "t0ken")
                .contentType(MediaType.APPLICATION_JSON).content("{\"title\":\"\"}")).andExpect(status().isBadRequest());
        mvc.perform(post("/api/webhooks/generic").header("X-Webhook-Token", "t0ken")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"Disk full\",\"severity\":\"HIGH\",\"service\":\"db\",\"logText\":\"no space\"}"))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.created").value(1));
    }

    @Test
    void slackIsDisabledWithoutASecretAndRejectsBadSignatures() throws Exception {
        mvc("", "").perform(post("/api/webhooks/slack").contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .content("text=hi")).andExpect(status().isForbidden());
        mvc("", "s3cret").perform(post("/api/webhooks/slack").contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .header("X-Slack-Request-Timestamp", String.valueOf(Instant.now().getEpochSecond()))
                .header("X-Slack-Signature", "v0=bad").content("text=hi")).andExpect(status().isUnauthorized());
    }

    @Test
    void slackAcceptsASignedCommandAndAcknowledgesIt() throws Exception {
        String ts = String.valueOf(Instant.now().getEpochSecond());
        String body = "text=checkout+failing&response_url=https%3A%2F%2Fhooks.slack.com%2Fx";
        String sig = new SlackSignatureVerifier("s3cret").sign(ts, body);
        when(slackCommands.accept("checkout failing", "https://hooks.slack.com/x"))
                .thenReturn(SlackMessageFormatter.message("ephemeral", "Looking into it"));

        mvc("", "s3cret").perform(post("/api/webhooks/slack").contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .header("X-Slack-Request-Timestamp", ts).header("X-Slack-Signature", sig).content(body))
                .andExpect(status().isOk()).andExpect(jsonPath("$.text").value("Looking into it"));
    }

    @Test
    void aRedeliveredAlertWithTheSameFingerprintDoesNotCreateAnotherIncident() throws Exception {
        when(incidentService.existsBySourceRef("alertmanager:1")).thenReturn(true);

        mvc("t0ken", "").perform(post("/api/webhooks/alertmanager").header("X-Webhook-Token", "t0ken")
                        .contentType(MediaType.APPLICATION_JSON).content(ALERTS))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.created").value(1))   // only alert C (no fingerprint) is new
                .andExpect(jsonPath("$.skipped").value(2));  // resolved B + duplicate A
    }

    @Test
    void aConcurrentDuplicateRejectedByTheDatabaseIsSkippedNotAnError() throws Exception {
        when(incidentService.store(org.mockito.ArgumentMatchers.argThat(c -> "alertmanager:1".equals(c.sourceRef()))))
                .thenThrow(new org.springframework.dao.DataIntegrityViolationException("duplicate key"));

        mvc("t0ken", "").perform(post("/api/webhooks/alertmanager").header("X-Webhook-Token", "t0ken")
                        .contentType(MediaType.APPLICATION_JSON).content(ALERTS))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.created").value(1))
                .andExpect(jsonPath("$.skipped").value(2));
    }
}
