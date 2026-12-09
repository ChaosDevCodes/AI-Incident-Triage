package com.incidenttriage.importer;

/** The whole uploaded file cannot be used (wrong type, not valid CSV/JSON, missing columns, too many rows). HTTP 400. */
public class InvalidImportFileException extends RuntimeException {
    public InvalidImportFileException(String message) {
        super(message);
    }
}
