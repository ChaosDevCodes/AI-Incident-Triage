package com.incidenttriage.vector;

import java.util.List;

/**
 * Our own narrow view of "a place that stores embeddings and finds nearest neighbours".
 * Services depend on this interface, never on Spring AI directly, so unit tests can mock it
 * and the vector backend could be swapped without touching business code.
 */
public interface VectorIndex {

    /** Embeds {@code entry.content()} and stores it; inserting an existing id replaces the row. */
    void upsert(VectorEntry entry);

    /** Returns up to {@code topK} entries of the given type with similarity >= {@code minScore}, best first. */
    List<VectorMatch> search(String query, DocType type, int topK, double minScore);
}
