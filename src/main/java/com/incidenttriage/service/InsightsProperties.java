package com.incidenttriage.service;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * @param clusterThreshold   cosine similarity at or above which two open incidents count as the same outage
 * @param clusterWindowHours how far back open incidents are considered for clustering
 * @param clusterMaxIncidents cap on incidents examined (each costs one similarity search)
 */
@ConfigurationProperties(prefix = "triage.insights")
public record InsightsProperties(@DefaultValue("0.85") double clusterThreshold,
                                 @DefaultValue("24") int clusterWindowHours,
                                 @DefaultValue("100") int clusterMaxIncidents) {
}
