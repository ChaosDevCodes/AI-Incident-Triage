package com.incidenttriage.chunk;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Bound from {@code triage.chunking.*}.
 * 800 characters is roughly 200 tokens: big enough to hold one procedure step with context,
 * small enough that its embedding stays about a single topic.
 */
@ConfigurationProperties(prefix = "triage.chunking")
public record ChunkingProperties(@DefaultValue("800") int maxChars, @DefaultValue("100") int overlapChars) {

    public ChunkingProperties {
        if (maxChars <= 0) {
            throw new IllegalArgumentException("maxChars must be positive");
        }
        // overlap >= max would make the sliding window stand still forever
        if (overlapChars < 0 || overlapChars >= maxChars) {
            throw new IllegalArgumentException("overlapChars must be in [0, maxChars)");
        }
    }
}
