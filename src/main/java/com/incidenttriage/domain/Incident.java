package com.incidenttriage.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/**
 * An incident as reported by an engineer. {@code logText} and {@code stackTrace} are kept raw for humans;
 * {@code normalizedText} is the noise-stripped version that gets embedded for similarity search.
 */
@Entity
@Table(name = "incidents")
public class Incident {

    @Id
    private UUID id;

    /** Null until set: imported raw logs often carry neither service nor severity (see {@link #classify}). */
    private String service;

    @Enumerated(EnumType.STRING)
    private Severity severity;

    @Column(nullable = false)
    private String title;

    private String logText;

    private String stackTrace;

    @Column(nullable = false)
    private String normalizedText;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private IncidentStatus status;

    @Column(nullable = false)
    private Instant createdAt;

    private String rootCause;

    private String resolutionFix;

    private Instant resolvedAt;

    /** Idempotency key for incidents opened by a tool; null for incidents entered by hand. */
    private String sourceRef;

    protected Incident() {
        // required by JPA
    }

    public Incident(String service, Severity severity, String title,
                    String logText, String stackTrace, String normalizedText) {
        this.id = UUID.randomUUID();
        this.service = service;
        this.severity = severity;
        this.title = title;
        this.logText = logText;
        this.stackTrace = stackTrace;
        this.normalizedText = normalizedText;
        this.status = IncidentStatus.OPEN;
        this.createdAt = Instant.now();
    }

    /** Sets service and/or severity after the fact. A null argument means "leave that one as it is". */
    public void classify(String service, Severity severity) {
        if (service != null) this.service = service;
        if (severity != null) this.severity = severity;
    }

    /** Records the actual root cause and fix. Future triage of similar incidents will cite them. */
    public void resolve(String rootCause, String resolutionFix) {
        if (status == IncidentStatus.RESOLVED) {
            throw new IllegalStateException("Incident " + id + " is already resolved");
        }
        this.rootCause = rootCause;
        this.resolutionFix = resolutionFix;
        this.status = IncidentStatus.RESOLVED;
        this.resolvedAt = Instant.now();
        this.sourceRef = null; // the key only dedupes while the incident is open: a later firing is a new incident
    }

    public void setSourceRef(String sourceRef) { this.sourceRef = sourceRef; }
    public String getSourceRef() { return sourceRef; }

    public UUID getId() { return id; }
    public String getService() { return service; }
    public Severity getSeverity() { return severity; }
    public String getTitle() { return title; }
    public String getLogText() { return logText; }
    public String getStackTrace() { return stackTrace; }
    public String getNormalizedText() { return normalizedText; }
    public IncidentStatus getStatus() { return status; }
    public Instant getCreatedAt() { return createdAt; }
    public String getRootCause() { return rootCause; }
    public String getResolutionFix() { return resolutionFix; }
    public Instant getResolvedAt() { return resolvedAt; }
}
