package com.incidenttriage.vector;

import java.util.UUID;

/**
 * One row to put in the vector index. {@code id} is the row's own id (re-using it overwrites the row);
 * {@code refId} points back to the incident or runbook the text came from.
 */
public record VectorEntry(UUID id, DocType type, UUID refId, String content) {
}
