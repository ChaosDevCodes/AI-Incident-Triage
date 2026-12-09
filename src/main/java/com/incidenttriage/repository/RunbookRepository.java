package com.incidenttriage.repository;

import com.incidenttriage.domain.Runbook;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface RunbookRepository extends JpaRepository<Runbook, UUID> {
}
