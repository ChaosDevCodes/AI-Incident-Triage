package com.incidenttriage.service;

import java.time.LocalDate;
import java.util.List;

/** Incident trends over the last {@code days}. Times are UTC; weeks start on Monday. */
public record TrendReport(int days, int total, int open, int resolved, Double averageResolutionHours,
                          List<ServiceCount> byService, List<Week> weekly, List<RecurringCause> recurringCauses) {

    public record ServiceCount(String service, int incidents) {
    }

    public record Week(LocalDate weekStart, int created, int resolved, Double averageResolutionHours) {
    }

    /** The same recorded root cause on several resolved incidents: a problem that keeps coming back. */
    public record RecurringCause(String rootCause, int occurrences, List<String> services) {
    }
}
