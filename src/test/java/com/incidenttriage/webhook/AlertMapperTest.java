package com.incidenttriage.webhook;

import static org.assertj.core.api.Assertions.assertThat;

import com.incidenttriage.domain.Severity;
import com.incidenttriage.service.SubmitIncidentCommand;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class AlertMapperTest {

    @Test
    void mapsAnAlertmanagerAlertToAnIncident() {
        var alert = new AlertMapper.Alert("firing",
                Map.of("alertname", "HighErrorRate", "service", "orders-api", "severity", "critical", "env", "prod"),
                Map.of("summary", "5xx above 5%", "description", "orders-api returns errors"), "abc");

        SubmitIncidentCommand c = AlertMapper.toCommand(alert);

        assertThat(c.service()).isEqualTo("orders-api");
        assertThat(c.severity()).isEqualTo(Severity.CRITICAL);
        assertThat(c.title()).isEqualTo("HighErrorRate: 5xx above 5%");
        assertThat(c.logText()).contains("alert HighErrorRate", "description: orders-api returns errors",
                "labels: alertname=HighErrorRate, env=prod, service=orders-api, severity=critical");
    }

    @Test
    void fallsBackToJobAndLeavesUnknownThingsEmpty() {
        var alert = new AlertMapper.Alert(null, Map.of("job", "node-exporter", "severity", "weird"), null, null);

        SubmitIncidentCommand c = AlertMapper.toCommand(alert);

        assertThat(c.service()).isEqualTo("node-exporter");
        assertThat(c.severity()).isNull();
        assertThat(c.title()).isEqualTo("Alert");
        assertThat(AlertMapper.isFiring(alert)).isTrue();
    }

    @Test
    void resolvedAlertsAreNotFiring() {
        assertThat(AlertMapper.isFiring(new AlertMapper.Alert("resolved", Map.of(), Map.of(), null))).isFalse();
    }

    @ParameterizedTest
    @CsvSource({"critical,CRITICAL", "PAGE,CRITICAL", "error,HIGH", "warning,MEDIUM", "info,LOW", "P3,MEDIUM"})
    void mapsCommonSeverityLabels(String label, Severity expected) {
        assertThat(AlertMapper.severity(label)).contains(expected);
    }

    @Test
    void clipsOversizedFieldsToTheLimits() {
        var alert = new AlertMapper.Alert("firing", Map.of("alertname", "x".repeat(1000)), Map.of(), null);

        assertThat(AlertMapper.toCommand(alert).title()).hasSize(300);
    }

    @Test
    void theFingerprintBecomesANamespacedIdempotencyKey() {
        assertThat(AlertMapper.toCommand(new AlertMapper.Alert("firing", Map.of(), Map.of(), " abc ")).sourceRef())
                .isEqualTo("alertmanager:abc");
        assertThat(AlertMapper.toCommand(new AlertMapper.Alert("firing", Map.of(), Map.of(), " ")).sourceRef()).isNull();
    }
}
