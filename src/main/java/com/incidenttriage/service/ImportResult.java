package com.incidenttriage.service;

import java.util.List;

/**
 * What an import did. {@code imported + duplicates + skipped == totalRows}. In a dry run nothing is written and
 * {@code imported}/{@code resolved} mean "would be".
 *
 * @param duplicates already in the database, or repeated within the file
 * @param skipped    rows that were invalid or could not be saved
 * @param notIndexed imported but not embedded (Ollama failed mid-import); POST /api/admin/reindex repairs them
 * @param errors     the first problems found, with row numbers (capped; {@code skipped} has the true count)
 */
public record ImportResult(boolean dryRun, int totalRows, int imported, int resolved, int duplicates, int skipped,
                           int notIndexed, List<RowError> errors) {

    /** @param row 1-based data row, the header line is not counted */
    public record RowError(int row, String message) {
    }
}
