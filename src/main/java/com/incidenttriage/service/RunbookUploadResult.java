package com.incidenttriage.service;

import com.incidenttriage.domain.Runbook;

public record RunbookUploadResult(Runbook runbook, int chunkCount) {
}
