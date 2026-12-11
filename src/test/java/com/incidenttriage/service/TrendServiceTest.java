package com.incidenttriage.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.incidenttriage.domain.Incident;
import com.incidenttriage.domain.Severity;
import java.lang.reflect.Field;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class TrendServiceTest {

    private static Incident incident(String service, String createdAt, String resolvedAt, String cause) throws Exception {
        Incident i = new Incident(service, Severity.HIGH, "t", "l", null, "n");
        set(i, "createdAt", Instant.parse(createdAt));
        if (cause != null) {
            i.resolve(cause, "fix");
            set(i, "resolvedAt", Instant.parse(resolvedAt));
        }
        return i;
    }

    private static void set(Incident i, String field, Object value) throws Exception {
        Field f = Incident.class.getDeclaredField(field);
        f.setAccessible(true);
        f.set(i, value);
    }

    @Test
    void countsAveragesAndGroupsByWeekAndService() throws Exception {
        List<Incident> incidents = List.of(
                incident("orders", "2026-12-07T10:00:00Z", "2026-12-07T12:00:00Z", "Pool exhausted."),   // Monday, 2h
                incident("orders", "2026-12-09T10:00:00Z", "2026-12-09T14:00:00Z", "pool  exhausted"),    // same week, 4h
                incident("billing", "2026-12-15T10:00:00Z", null, null));                                  // next week, open

        TrendReport report = TrendService.build(30, incidents);

        assertThat(report.total()).isEqualTo(3);
        assertThat(report.resolved()).isEqualTo(2);
        assertThat(report.open()).isEqualTo(1);
        assertThat(report.averageResolutionHours()).isEqualTo(3.0);
        assertThat(report.byService()).extracting(TrendReport.ServiceCount::service, TrendReport.ServiceCount::incidents)
                .containsExactly(org.assertj.core.groups.Tuple.tuple("orders", 2), org.assertj.core.groups.Tuple.tuple("billing", 1));
        assertThat(report.weekly()).extracting(TrendReport.Week::weekStart)
                .containsExactly(LocalDate.parse("2026-12-07"), LocalDate.parse("2026-12-14"));
        assertThat(report.weekly().get(0).created()).isEqualTo(2);
        assertThat(report.weekly().get(1).averageResolutionHours()).isNull();
    }

    @Test
    void sameRootCauseWrittenDifferentlyIsOneRecurringCause() throws Exception {
        List<Incident> incidents = List.of(
                incident("orders", "2026-12-07T10:00:00Z", "2026-12-07T12:00:00Z", "Pool exhausted."),
                incident("billing", "2026-12-08T10:00:00Z", "2026-12-08T12:00:00Z", "pool  exhausted"),
                incident("orders", "2026-12-09T10:00:00Z", "2026-12-09T12:00:00Z", "expired certificate"));

        TrendReport report = TrendService.build(30, incidents);

        assertThat(report.recurringCauses()).singleElement().satisfies(c -> {
            assertThat(c.occurrences()).isEqualTo(2);
            assertThat(c.services()).containsExactly("billing", "orders");
        });
    }

    @Test
    void emptyInputGivesAnEmptyButValidReport() {
        TrendReport report = TrendService.build(30, List.of());

        assertThat(report.total()).isZero();
        assertThat(report.averageResolutionHours()).isNull();
        assertThat(report.weekly()).isEmpty();
    }
}
