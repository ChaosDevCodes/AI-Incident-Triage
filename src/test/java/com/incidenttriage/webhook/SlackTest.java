package com.incidenttriage.webhook;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.incidenttriage.domain.Incident;
import com.incidenttriage.domain.Severity;
import com.incidenttriage.llm.Confidence;
import com.incidenttriage.llm.LlmUnavailableException;
import com.incidenttriage.llm.TriageResult;
import com.incidenttriage.service.IncidentService;
import com.incidenttriage.service.StoredIncident;
import com.incidenttriage.service.SubmitIncidentCommand;
import com.incidenttriage.service.TriageService;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class SlackTest {

    @Mock IncidentService incidentService;
    @Mock TriageService triageService;
    @Mock SlackResponder responder;

    private final WebhookProperties props = new WebhookProperties("", "secret", "https://triage.example/");

    // ---- signature ----

    @Test
    void acceptsTheExampleRequestFromSlacksDocumentation() {
        var verifier = new SlackSignatureVerifier("8f742231b10e8888abcd99yyyzzz85a5");
        String body = "token=xyzz0WbapA4vBCDEFasx0q6G&team_id=T1DC2JH3J&team_domain=testteamnow&channel_id=G8PSS9T3V"
                + "&channel_name=foobar&user_id=U2CERLKJA&user_name=roadrunner&command=%2Fwebhook-collect&text="
                + "&response_url=https%3A%2F%2Fhooks.slack.com%2Fcommands%2FT1DC2JH3J%2F397700885554%2F96rGlfmibIGlgcZRskXaIFfN"
                + "&trigger_id=398738663015.47445629121.803a0bc887a14d10d2c447fce8b6703c";

        assertThat(verifier.verify("1531420618",
                "v0=a2114d57b48eac39b9ad189dd8316235a7b4a8d21a10bd27519666489c69b503", body,
                Instant.ofEpochSecond(1531420618 + 30))).isTrue();
    }

    @Test
    void rejectsTamperedBodiesStaleTimestampsAndMissingHeaders() {
        var verifier = new SlackSignatureVerifier("secret");
        long now = 1_700_000_000L;
        String sig = verifier.sign(String.valueOf(now), "text=hi");

        assertThat(verifier.verify(String.valueOf(now), sig, "text=hi", Instant.ofEpochSecond(now))).isTrue();
        assertThat(verifier.verify(String.valueOf(now), sig, "text=hacked", Instant.ofEpochSecond(now))).isFalse();
        assertThat(verifier.verify(String.valueOf(now), sig, "text=hi", Instant.ofEpochSecond(now + 600))).isFalse();
        assertThat(verifier.verify(null, sig, "text=hi", Instant.ofEpochSecond(now))).isFalse();
        assertThat(verifier.verify("abc", sig, "text=hi", Instant.ofEpochSecond(now))).isFalse();
    }

    // ---- response_url ----

    @Test
    void onlyHttpsSlackHooksUrlsAreAllowedAsResponseUrl() {
        assertThat(HttpSlackResponder.isAllowed("https://hooks.slack.com/commands/T1/2/3")).isTrue();
        assertThat(HttpSlackResponder.isAllowed("http://hooks.slack.com/commands/T1/2/3")).isFalse();
        assertThat(HttpSlackResponder.isAllowed("https://hooks.slack.com.evil.example/x")).isFalse();
        assertThat(HttpSlackResponder.isAllowed("https://evil@hooks.slack.com/x")).isFalse();
        assertThat(HttpSlackResponder.isAllowed("http://169.254.169.254/latest")).isFalse();
        assertThat(HttpSlackResponder.isAllowed("not a url")).isFalse();
    }

    // ---- message ----

    @Test
    void formatsAnAnswerWithEscapedTextAndALink() {
        Incident incident = new Incident(null, null, "t", "l", null, "n");
        var result = new TriageResult("Pool <@channel> exhausted & stuck", List.of("Raise the pool"), Confidence.HIGH,
                List.of(new TriageResult.Reference(incident.getId(), null, "s")));

        Map<String, Object> message = SlackMessageFormatter.triage(result, incident.getId(), "https://triage.example/");

        assertThat(message.get("response_type")).isEqualTo("in_channel");
        String text = (String) message.get("text");
        assertThat(text).contains("confidence HIGH", "Pool &lt;@channel&gt; exhausted &amp; stuck", "1. Raise the pool",
                "https://triage.example/incidents/" + incident.getId());
        assertThat(text).doesNotContain("<@channel>");
    }

    @Test
    void saysSoWhenThereWasNotEnoughData() {
        Map<String, Object> message = SlackMessageFormatter.triage(TriageResult.insufficientData(),
                new Incident(null, null, "t", "l", null, "n").getId(), "https://x");

        assertThat((String) message.get("text")).contains("Not enough data");
    }

    // ---- command ----

    @Test
    void anEmptyCommandGetsUsageHelpAndStartsNothing() {
        var service = new SlackCommandService(incidentService, triageService, responder, props);

        assertThat((String) service.accept("  ", "https://hooks.slack.com/x").get("text")).contains("Usage");
        org.mockito.Mockito.verifyNoInteractions(incidentService, triageService);
    }

    @Test
    void workStoresTheIncidentTriagesItAndPostsTheAnswer() {
        var service = new SlackCommandService(incidentService, triageService, responder, props);
        Incident incident = new Incident(null, null, "t", "l", null, "n");
        when(incidentService.store(any(SubmitIncidentCommand.class))).thenReturn(new StoredIncident(incident, true));
        when(triageService.triage(incident.getId())).thenReturn(TriageResult.insufficientData());

        service.work("checkout is failing\nHikariPool timeout", "https://hooks.slack.com/x");

        ArgumentCaptor<SubmitIncidentCommand> command = ArgumentCaptor.forClass(SubmitIncidentCommand.class);
        verify(incidentService).store(command.capture());
        assertThat(command.getValue().title()).isEqualTo("checkout is failing");
        assertThat(command.getValue().logText()).contains("HikariPool timeout");
        verify(responder).respond(eq("https://hooks.slack.com/x"), any());
    }

    @Test
    void aFailureIsReportedBackInsteadOfBeingSwallowed() {
        var service = new SlackCommandService(incidentService, triageService, responder, props);
        Incident incident = new Incident(null, Severity.LOW, "t", "l", null, "n");
        when(incidentService.store(any())).thenReturn(new StoredIncident(incident, true));
        when(triageService.triage(incident.getId())).thenThrow(new LlmUnavailableException("model <down>", null));

        service.work("x", "https://hooks.slack.com/x");

        ArgumentCaptor<Map<String, Object>> message = ArgumentCaptor.forClass(Map.class);
        verify(responder).respond(eq("https://hooks.slack.com/x"), message.capture());
        assertThat((String) message.getValue().get("text")).contains("triage failed", "model &lt;down&gt;");
    }

    @Test
    void parsesFormBodies() {
        assertThat(SlackController.parse("text=hello+world%21&response_url=https%3A%2F%2Fhooks.slack.com%2Fx"))
                .containsEntry("text", "hello world!").containsEntry("response_url", "https://hooks.slack.com/x");
    }
}
