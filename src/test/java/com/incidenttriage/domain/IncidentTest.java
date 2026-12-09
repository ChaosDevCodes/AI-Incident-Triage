package com.incidenttriage.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class IncidentTest {

    private Incident open() {
        return new Incident("svc", Severity.HIGH, "title", "log", "trace", "normalized");
    }

    @Test
    void newIncidentIsOpenWithNoResolution() {
        Incident i = open();

        assertThat(i.getStatus()).isEqualTo(IncidentStatus.OPEN);
        assertThat(i.getRootCause()).isNull();
        assertThat(i.getResolutionFix()).isNull();
        assertThat(i.getResolvedAt()).isNull();
    }

    @Test
    void resolveRecordsRootCauseFixAndTimestamp() {
        Incident i = open();

        i.resolve("Slow query held connections", "Added an index");

        assertThat(i.getStatus()).isEqualTo(IncidentStatus.RESOLVED);
        assertThat(i.getRootCause()).isEqualTo("Slow query held connections");
        assertThat(i.getResolutionFix()).isEqualTo("Added an index");
        assertThat(i.getResolvedAt()).isNotNull().isAfterOrEqualTo(i.getCreatedAt());
    }

    @Test
    void resolvingTwiceIsRejected() {
        Incident i = open();
        i.resolve("a", "b");

        assertThatThrownBy(() -> i.resolve("c", "d")).isInstanceOf(IllegalStateException.class);
    }
}
