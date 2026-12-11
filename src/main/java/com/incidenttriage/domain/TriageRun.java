package com.incidenttriage.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/** A recorded triage answer, later rated by an engineer and compared with the real root cause. */
@Entity
@Table(name = "triage_runs")
public class TriageRun {

    @Id
    private UUID id;

    @Column(nullable = false)
    private UUID incidentId;

    private String service;

    @Column(nullable = false)
    private String likelyRootCause;

    @Column(nullable = false)
    private String confidence;

    @Column(nullable = false)
    private boolean insufficientData;

    @Enumerated(EnumType.STRING)
    private TriageVerdict verdict;

    private String feedbackComment;

    private Double rootCauseOverlap;

    @Column(nullable = false)
    private Instant createdAt;

    private Instant feedbackAt;

    protected TriageRun() {
        // required by JPA
    }

    public TriageRun(UUID incidentId, String service, String likelyRootCause, String confidence,
                     boolean insufficientData) {
        this.id = UUID.randomUUID();
        this.incidentId = incidentId;
        this.service = service;
        this.likelyRootCause = likelyRootCause;
        this.confidence = confidence;
        this.insufficientData = insufficientData;
        this.createdAt = Instant.now();
    }

    public void rate(TriageVerdict verdict, String comment) {
        this.verdict = verdict;
        this.feedbackComment = comment;
        this.feedbackAt = Instant.now();
    }

    public void recordOverlap(double overlap) {
        this.rootCauseOverlap = overlap;
    }

    public UUID getId() { return id; }
    public UUID getIncidentId() { return incidentId; }
    public String getService() { return service; }
    public String getLikelyRootCause() { return likelyRootCause; }
    public String getConfidence() { return confidence; }
    public boolean isInsufficientData() { return insufficientData; }
    public TriageVerdict getVerdict() { return verdict; }
    public String getFeedbackComment() { return feedbackComment; }
    public Double getRootCauseOverlap() { return rootCauseOverlap; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getFeedbackAt() { return feedbackAt; }
}
