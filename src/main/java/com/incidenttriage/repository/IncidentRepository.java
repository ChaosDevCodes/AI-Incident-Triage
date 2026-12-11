package com.incidenttriage.repository;

import com.incidenttriage.domain.Incident;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

/** JpaSpecificationExecutor lets us build the optional list filters as composable Specifications. */
public interface IncidentRepository extends JpaRepository<Incident, UUID>, JpaSpecificationExecutor<Incident> {

    /**
     * Used by the importer to recognise an incident that is already stored. A null argument is matched with
     * "is null", so incidents without a log or stack trace can be recognised too.
     */
    boolean existsByServiceAndTitleAndLogTextAndStackTrace(String service, String title, String logText, String stackTrace);

    List<Incident> findByCreatedAtAfterOrderByCreatedAtDesc(Instant after, org.springframework.data.domain.Pageable page);

    List<Incident> findByCreatedAtAfter(Instant after);

    boolean existsBySourceRef(String sourceRef);
}
