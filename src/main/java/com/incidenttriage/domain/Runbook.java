package com.incidenttriage.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/** Metadata of an uploaded runbook. Its text lives in the vector index as chunks pointing back to this id. */
@Entity
@Table(name = "runbooks")
public class Runbook {

    @Id
    private UUID id;

    @Column(nullable = false)
    private String title;

    @Column(nullable = false)
    private String filename;

    @Column(nullable = false)
    private Instant createdAt;

    protected Runbook() {
        // required by JPA
    }

    public Runbook(String title, String filename) {
        this.id = UUID.randomUUID();
        this.title = title;
        this.filename = filename;
        this.createdAt = Instant.now();
    }

    public UUID getId() { return id; }
    public String getTitle() { return title; }
    public String getFilename() { return filename; }
    public Instant getCreatedAt() { return createdAt; }
}
