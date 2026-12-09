package com.incidenttriage.importer;

/**
 * One row of an uploaded file, exactly as written (trimmed, blank = null). It is NOT yet validated: the parser only
 * reads the file, and the import service decides whether the values are acceptable.
 *
 * @param row        1-based position among the data rows (the header line is not counted), used in error messages
 * @param parseError set when the row could not even be read (for example a nested JSON value); such a row is skipped
 */
public record ImportRecord(int row, String service, String severity, String title, String logText, String stackTrace,
                           String rootCause, String fix, String parseError) {

    public static ImportRecord unreadable(int row, String reason) {
        return new ImportRecord(row, null, null, null, null, null, null, null, reason);
    }
}
