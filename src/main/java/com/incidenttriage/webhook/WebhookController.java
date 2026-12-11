package com.incidenttriage.webhook;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.incidenttriage.domain.IncidentLimits;
import com.incidenttriage.domain.Severity;
import com.incidenttriage.service.IncidentService;
import com.incidenttriage.service.SubmitIncidentCommand;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * Lets monitoring tools open incidents. {@code /alertmanager} accepts a Prometheus Alertmanager webhook (only firing
 * alerts create incidents); {@code /generic} accepts one simple JSON incident for anything else (PagerDuty rules,
 * Sentry, Grafana, scripts). Protected by {@code X-Webhook-Token}; disabled until a token is configured.
 */
@RestController
@RequestMapping("/api/webhooks")
public class WebhookController {

    static final int MAX_ALERTS = 50;

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record AlertmanagerPayload(List<AlertmanagerAlert> alerts) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record AlertmanagerAlert(String status, Map<String, String> labels, Map<String, String> annotations,
                                    String fingerprint) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record GenericPayload(@Size(max = IncidentLimits.SERVICE_MAX) String service, Severity severity,
                                 @NotBlank @Size(max = IncidentLimits.TITLE_MAX) String title,
                                 @Size(max = IncidentLimits.LOG_TEXT_MAX) String logText,
                                 @Size(max = IncidentLimits.STACK_TRACE_MAX) String stackTrace) {
    }

    public record WebhookResult(int created, int skipped, List<UUID> incidentIds) {
    }

    private final IncidentService incidentService;
    private final WebhookProperties properties;

    public WebhookController(IncidentService incidentService, WebhookProperties properties) {
        this.incidentService = incidentService;
        this.properties = properties;
    }

    @PostMapping("/alertmanager")
    @ResponseStatus(HttpStatus.CREATED)
    public WebhookResult alertmanager(@RequestHeader(value = "X-Webhook-Token", required = false) String token,
                                      @RequestBody AlertmanagerPayload payload) {
        authorize(token);
        List<AlertmanagerAlert> alerts = payload.alerts() == null ? List.of() : payload.alerts();
        if (alerts.size() > MAX_ALERTS) {
            throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE, "At most " + MAX_ALERTS + " alerts per call");
        }
        List<UUID> ids = new ArrayList<>();
        int skipped = 0;
        for (AlertmanagerAlert a : alerts) {
            AlertMapper.Alert alert = new AlertMapper.Alert(a.status(), a.labels(), a.annotations(), a.fingerprint());
            if (!AlertMapper.isFiring(alert)) {
                skipped++;
                continue;
            }
            SubmitIncidentCommand command = AlertMapper.toCommand(alert);
            // Alertmanager redelivers on retries: while the incident is open, its fingerprint makes a repeat a no-op.
            if (incidentService.existsBySourceRef(command.sourceRef())) {
                skipped++;
                continue;
            }
            try {
                // store(): save and index, without a similarity search per alert (a storm would double the embeddings)
                ids.add(incidentService.store(command).incident().getId());
            } catch (DataIntegrityViolationException duplicate) {
                skipped++; // a concurrent delivery of the same alert won the race
            }
        }
        return new WebhookResult(ids.size(), skipped, ids);
    }

    @PostMapping("/generic")
    @ResponseStatus(HttpStatus.CREATED)
    public WebhookResult generic(@RequestHeader(value = "X-Webhook-Token", required = false) String token,
                                 @Valid @RequestBody GenericPayload payload) {
        authorize(token);
        UUID id = incidentService.store(new SubmitIncidentCommand(
                payload.service(), payload.severity(), payload.title(), payload.logText(), payload.stackTrace()))
                .incident().getId();
        return new WebhookResult(1, 0, List.of(id));
    }

    private void authorize(String supplied) {
        String expected = properties.token();
        if (expected.isBlank()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Webhooks are disabled: set triage.webhooks.token");
        }
        if (supplied == null || !MessageDigest.isEqual(supplied.getBytes(StandardCharsets.UTF_8),
                expected.getBytes(StandardCharsets.UTF_8))) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Missing or wrong X-Webhook-Token");
        }
    }
}
