package com.incidenttriage.service;

import com.incidenttriage.domain.Incident;
import com.incidenttriage.domain.IncidentStatus;
import com.incidenttriage.repository.IncidentRepository;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.TemporalAdjusters;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Aggregates incidents into trends: volume per service and week, time to resolve, and recurring root causes. */
@Service
public class TrendService {

    static final int MAX_DAYS = 365;
    private static final String UNCLASSIFIED = "(unclassified)";

    private final IncidentRepository repository;

    public TrendService(IncidentRepository repository) {
        this.repository = repository;
    }

    @Transactional(readOnly = true)
    public TrendReport report(int days) {
        int window = Math.max(1, Math.min(days, MAX_DAYS));
        Instant since = Instant.now().minus(Duration.ofDays(window));
        return build(window, repository.findByCreatedAtAfter(since));
    }

    static TrendReport build(int days, List<Incident> incidents) {
        List<Incident> resolved = incidents.stream().filter(i -> i.getStatus() == IncidentStatus.RESOLVED).toList();

        List<TrendReport.ServiceCount> byService = incidents.stream()
                .collect(Collectors.groupingBy(i -> i.getService() == null ? UNCLASSIFIED : i.getService(),
                        Collectors.counting()))
                .entrySet().stream()
                .map(e -> new TrendReport.ServiceCount(e.getKey(), e.getValue().intValue()))
                .sorted(Comparator.comparingInt(TrendReport.ServiceCount::incidents).reversed()
                        .thenComparing(TrendReport.ServiceCount::service))
                .toList();

        Map<LocalDate, List<Incident>> createdByWeek = new TreeMap<>(
                incidents.stream().collect(Collectors.groupingBy(i -> weekStart(i.getCreatedAt()))));
        List<TrendReport.Week> weekly = createdByWeek.entrySet().stream().map(e -> {
            List<Incident> done = e.getValue().stream().filter(i -> i.getStatus() == IncidentStatus.RESOLVED).toList();
            return new TrendReport.Week(e.getKey(), e.getValue().size(), done.size(), averageHours(done));
        }).toList();

        Map<String, List<Incident>> byCause = resolved.stream()
                .filter(i -> i.getRootCause() != null && !i.getRootCause().isBlank())
                .collect(Collectors.groupingBy(i -> normalizeCause(i.getRootCause())));
        List<TrendReport.RecurringCause> recurring = byCause.values().stream()
                .filter(group -> group.size() >= 2)
                .map(group -> new TrendReport.RecurringCause(group.get(0).getRootCause().trim(), group.size(),
                        group.stream().map(i -> i.getService() == null ? UNCLASSIFIED : i.getService())
                                .distinct().sorted().toList()))
                .sorted(Comparator.comparingInt(TrendReport.RecurringCause::occurrences).reversed()
                        .thenComparing(TrendReport.RecurringCause::rootCause))
                .limit(10)
                .toList();

        return new TrendReport(days, incidents.size(), incidents.size() - resolved.size(), resolved.size(),
                averageHours(resolved), byService, weekly, recurring);
    }

    private static LocalDate weekStart(Instant instant) {
        return instant.atZone(ZoneOffset.UTC).toLocalDate().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
    }

    private static Double averageHours(List<Incident> resolved) {
        List<Incident> timed = resolved.stream().filter(i -> i.getResolvedAt() != null).toList();
        if (timed.isEmpty()) {
            return null;
        }
        return timed.stream().mapToDouble(i -> Duration.between(i.getCreatedAt(), i.getResolvedAt()).toMinutes() / 60.0)
                .average().orElse(0);
    }

    /** Lower case, punctuation removed, spaces collapsed: "Pool exhausted." and "pool  exhausted" are the same cause. */
    static String normalizeCause(String cause) {
        return cause.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9 ]", " ").replaceAll("\\s+", " ").trim();
    }
}
