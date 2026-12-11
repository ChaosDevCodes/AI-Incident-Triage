package com.incidenttriage.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.incidenttriage.support.IntegrationTest;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.context.TestPropertySource;

/** Migration V6: the idempotency key is unique while the incident is open and is released on resolution. */
@IntegrationTest
@TestPropertySource(properties = "triage.test.database=source-ref")
class SourceRefIT {

    @Autowired IncidentService incidentService;

    private SubmitIncidentCommand command(String ref) {
        return new SubmitIncidentCommand("src-svc", null, "Ibex tunnel flapping", "ibex tunnel flapping on link nine", null, ref);
    }

    @Test
    void aSecondOpenIncidentWithTheSameKeyIsRejectedByTheDatabase() {
        String ref = "alertmanager:" + UUID.randomUUID();
        incidentService.store(command(ref));

        assertThat(incidentService.existsBySourceRef(ref)).isTrue();
        assertThatThrownBy(() -> incidentService.store(command(ref))).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void resolvingTheIncidentFreesTheKeyForALaterFiring() {
        String ref = "alertmanager:" + UUID.randomUUID();
        UUID id = incidentService.store(command(ref)).incident().getId();

        incidentService.resolve(id, "link flapped", "replaced optics");

        assertThat(incidentService.existsBySourceRef(ref)).isFalse();
        incidentService.store(command(ref)); // no exception: a new firing is a new incident
    }

    @Test
    void incidentsWithoutAKeyNeverConflict() {
        incidentService.store(command(null));
        incidentService.store(command(null));

        assertThat(incidentService.existsBySourceRef(null)).isFalse();
    }
}
