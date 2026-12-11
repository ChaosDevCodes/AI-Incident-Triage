package com.incidenttriage.webhook;

import com.incidenttriage.domain.Incident;
import com.incidenttriage.domain.IncidentLimits;
import com.incidenttriage.llm.TriageResult;
import com.incidenttriage.service.IncidentService;
import com.incidenttriage.service.SubmitIncidentCommand;
import com.incidenttriage.service.TriageService;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Handles {@code /triage <what is happening>}. Slack wants an answer within three seconds and triage takes longer, so
 * the command is acknowledged at once and the result is posted to the channel when ready.
 */
@Service
public class SlackCommandService {

    private static final Logger log = LoggerFactory.getLogger(SlackCommandService.class);
    static final String USAGE = "Usage: `/triage <paste the error or describe what you see>`. "
            + "I will open an incident, look for similar past incidents and runbooks, and reply here.";

    private final IncidentService incidentService;
    private final TriageService triageService;
    private final SlackResponder responder;
    private final WebhookProperties properties;
    private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();

    public SlackCommandService(IncidentService incidentService, TriageService triageService,
                               SlackResponder responder, WebhookProperties properties) {
        this.incidentService = incidentService;
        this.triageService = triageService;
        this.responder = responder;
        this.properties = properties;
    }

    /** Returns the immediate reply; the real answer follows asynchronously. */
    public Map<String, Object> accept(String text, String responseUrl) {
        if (text == null || text.isBlank()) {
            return SlackMessageFormatter.message("ephemeral", USAGE);
        }
        executor.execute(() -> work(text.trim(), responseUrl));
        return SlackMessageFormatter.message("ephemeral", "Looking into it… I will reply here in a moment.");
    }

    void work(String text, String responseUrl) {
        try {
            Incident incident = incidentService.store(new SubmitIncidentCommand(null, null, titleOf(text),
                    clip(text, IncidentLimits.LOG_TEXT_MAX), null)).incident();
            TriageResult result = triageService.triage(incident.getId());
            responder.respond(responseUrl, SlackMessageFormatter.triage(result, incident.getId(), properties.publicUrl()));
        } catch (RuntimeException e) {
            log.warn("Slack triage failed: {}", e.toString());
            responder.respond(responseUrl, SlackMessageFormatter.message("ephemeral",
                    "Sorry, triage failed (" + (e.getMessage() == null ? "unknown error" : SlackMessageFormatter.escape(e.getMessage()))
                            + "). The incident may still have been saved."));
        }
    }

    static String titleOf(String text) {
        String firstLine = text.lines().findFirst().orElse(text).trim();
        return clip(firstLine, 120);
    }

    private static String clip(String text, int max) {
        return text.length() <= max ? text : text.substring(0, max);
    }
}
