package com.incidenttriage.vector;

import java.util.UUID;

/** A search hit. {@code score} is cosine similarity: 1.0 = same direction, 0 = unrelated. */
public record VectorMatch(UUID id, UUID refId, DocType type, String content, double score) {
}
