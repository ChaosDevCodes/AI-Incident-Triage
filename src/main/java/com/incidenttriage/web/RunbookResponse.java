package com.incidenttriage.web;

import com.incidenttriage.service.RunbookUploadResult;
import java.time.Instant;
import java.util.UUID;

public record RunbookResponse(UUID id, String title, String filename, int chunkCount, Instant createdAt) {

    public static RunbookResponse from(RunbookUploadResult r) {
        var rb = r.runbook();
        return new RunbookResponse(rb.getId(), rb.getTitle(), rb.getFilename(), r.chunkCount(), rb.getCreatedAt());
    }
}
