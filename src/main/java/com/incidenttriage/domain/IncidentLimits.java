package com.incidenttriage.domain;

/**
 * Maximum sizes of incident fields, in one place. The REST API (Bean Validation) and the file importer both use these,
 * so an incident that is rejected by one is rejected by the other. They protect the database and the embedding model.
 */
public final class IncidentLimits {

    public static final int SERVICE_MAX = 100;
    public static final int TITLE_MAX = 300;
    public static final int LOG_TEXT_MAX = 50_000;
    public static final int STACK_TRACE_MAX = 50_000;
    public static final int ROOT_CAUSE_MAX = 5_000;
    public static final int FIX_MAX = 5_000;

    private IncidentLimits() {
    }
}
