package com.incidenttriage.vector;

import static org.assertj.core.api.Assertions.assertThat;

import com.incidenttriage.support.IntegrationTest;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;

/** Exercises migration V4 and the full-text SQL against a real pgvector Postgres. */
@IntegrationTest
@TestPropertySource(properties = "triage.test.database=keyword-search")
class KeywordSearchIT {

    @Autowired VectorIndex vectorIndex;
    @Autowired KeywordSearch keywordSearch;

    @Test
    void findsRowsByExactIdentifierAndRespectsTheDocType() {
        UUID exact = UUID.randomUUID();
        UUID other = UUID.randomUUID();
        UUID runbook = UUID.randomUUID();
        vectorIndex.upsert(new VectorEntry(exact, DocType.INCIDENT, exact, "deadlock ORA_00054 resource busy on orders"));
        vectorIndex.upsert(new VectorEntry(other, DocType.INCIDENT, other, "connection pool exhausted on checkout"));
        vectorIndex.upsert(new VectorEntry(runbook, DocType.RUNBOOK_CHUNK, runbook, "ORA_00054 means a row lock is held"));

        List<UUID> hits = keywordSearch.search("failure ORA_00054 at OrderService", DocType.INCIDENT, 5);

        assertThat(hits).containsExactly(exact);
    }

    @Test
    void textWithNoUsableTokensReturnsNothing() {
        assertThat(keywordSearch.search("<NUM> <IP>", DocType.INCIDENT, 5)).isEmpty();
    }
}
