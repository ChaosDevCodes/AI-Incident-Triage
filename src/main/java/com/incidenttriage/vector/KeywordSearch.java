package com.incidenttriage.vector;

import java.util.List;
import java.util.UUID;

/** Lexical (full-text) search over the same rows as the vector index. */
public interface KeywordSearch {

    /** Ids of rows of the given type whose content matches the query, best first, at most {@code limit}. */
    List<UUID> search(String query, DocType type, int limit);
}
