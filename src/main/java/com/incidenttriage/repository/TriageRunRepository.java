package com.incidenttriage.repository;

import com.incidenttriage.domain.TriageRun;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface TriageRunRepository extends JpaRepository<TriageRun, UUID> {

    Optional<TriageRun> findFirstByIncidentIdOrderByCreatedAtDesc(UUID incidentId);

    /** For each incident whose MOST RECENT triage had no context: that run. One query, newest first. */
    @org.springframework.data.jpa.repository.Query("""
            select r from TriageRun r
            where r.insufficientData = true
              and r.createdAt = (select max(r2.createdAt) from TriageRun r2 where r2.incidentId = r.incidentId)
            order by r.createdAt desc""")
    List<TriageRun> findLatestRunsWithoutContext();
}
