package com.incidenttriage.webhook;

import com.incidenttriage.domain.IncidentLimits;
import com.incidenttriage.domain.Severity;
import com.incidenttriage.service.SubmitIncidentCommand;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

/** Turns monitoring alerts into incident submissions. Pure functions, no I/O. */
final class AlertMapper {

    /** One alert of an Alertmanager webhook payload (only the fields we use). */
    record Alert(String status, Map<String, String> labels, Map<String, String> annotations, String fingerprint) {
    }

    private static final List<String> SERVICE_LABELS = List.of("service", "app", "job", "namespace");

    private AlertMapper() {
    }

    static boolean isFiring(Alert alert) {
        return alert.status() == null || "firing".equalsIgnoreCase(alert.status());
    }

    static SubmitIncidentCommand toCommand(Alert alert) {
        Map<String, String> labels = alert.labels() == null ? Map.of() : alert.labels();
        Map<String, String> notes = alert.annotations() == null ? Map.of() : alert.annotations();
        String name = labels.getOrDefault("alertname", "Alert");
        String summary = notes.getOrDefault("summary", notes.getOrDefault("message", ""));
        String title = summary.isBlank() ? name : name + ": " + summary;

        StringBuilder log = new StringBuilder("alert ").append(name);
        notes.forEach((k, v) -> log.append('\n').append(k).append(": ").append(v));
        log.append("\nlabels: ").append(labels.entrySet().stream().sorted(Map.Entry.comparingByKey())
                .map(e -> e.getKey() + "=" + e.getValue()).collect(Collectors.joining(", ")));

        return new SubmitIncidentCommand(
                clip(service(labels).orElse(null), IncidentLimits.SERVICE_MAX),
                severity(labels.get("severity")).orElse(null),
                clip(title, IncidentLimits.TITLE_MAX),
                clip(log.toString(), IncidentLimits.LOG_TEXT_MAX), null, sourceRef(alert.fingerprint()));
    }

    /** The Alertmanager fingerprint, namespaced so keys from different tools can never collide. */
    static String sourceRef(String fingerprint) {
        return fingerprint == null || fingerprint.isBlank() ? null : clip("alertmanager:" + fingerprint.trim(), 200);
    }

    static Optional<String> service(Map<String, String> labels) {
        return SERVICE_LABELS.stream().map(labels::get).filter(v -> v != null && !v.isBlank()).findFirst();
    }

    /** critical/page -> CRITICAL, high/error -> HIGH, warning/medium -> MEDIUM, info/low -> LOW; anything else unknown. */
    static Optional<Severity> severity(String label) {
        if (label == null) {
            return Optional.empty();
        }
        return switch (label.trim().toLowerCase(Locale.ROOT)) {
            case "critical", "page", "p1", "sev1", "fatal" -> Optional.of(Severity.CRITICAL);
            case "high", "error", "p2", "sev2" -> Optional.of(Severity.HIGH);
            case "warning", "warn", "medium", "p3", "sev3" -> Optional.of(Severity.MEDIUM);
            case "info", "low", "p4", "sev4", "none" -> Optional.of(Severity.LOW);
            default -> Optional.empty();
        };
    }

    static String clip(String text, int max) {
        if (text == null) {
            return null;
        }
        return text.length() <= max ? text : text.substring(0, max);
    }
}
