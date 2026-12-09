package com.incidenttriage.service;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/** Bound from {@code triage.similarity.*} in application.yml. */
@ConfigurationProperties(prefix = "triage.similarity")
public record SimilarityProperties(@DefaultValue("5") int topK, @DefaultValue("0.68") double minScore) {
}
