package com.incidenttriage.service;

import java.util.List;

/**
 * Accuracy of triage answers.
 *
 * @param accuracy             (correct + 0.5 * partial) / rated, or null before any rating
 * @param averageOverlap       mean wording overlap with the real root cause over runs whose incident was resolved
 * @param insufficientDataRate share of runs where retrieval found nothing and no guess was made
 */
public record TriageStats(int totalRuns, int insufficientData, Double insufficientDataRate, int rated, int correct,
                          int partial, int incorrect, Double accuracy, int comparedWithResolution,
                          Double averageOverlap, List<ServiceStats> byService) {

    public record ServiceStats(String service, int runs, int rated, Double accuracy) {
    }
}
