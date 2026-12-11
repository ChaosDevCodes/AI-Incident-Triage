package com.incidenttriage.repository;

import com.incidenttriage.domain.TriageRun;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface TriageRunRepository extends JpaRepository<TriageRun, UUID> {

    Optional<TriageRun> findFirstByIncidentIdOrderByCreatedAtDesc(UUID incidentId);

    List<TriageRun> findByInsufficientDataTrueOrderByCreatedAtDesc();
}
