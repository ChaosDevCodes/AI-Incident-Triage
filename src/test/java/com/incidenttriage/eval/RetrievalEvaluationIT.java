package com.incidenttriage.eval;

import static org.assertj.core.api.Assertions.assertThat;

import com.incidenttriage.repository.IncidentRepository;
import com.incidenttriage.repository.RunbookRepository;
import com.incidenttriage.service.IncidentService;
import com.incidenttriage.service.RunbookService;
import com.incidenttriage.support.IntegrationTest;
import com.incidenttriage.vector.VectorIndex;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;

/**
 * Retrieval quality as a regression test.
 * <p>
 * An LLM's answer is not deterministic, so we do not assert on its wording. We assert on what we CAN fix: given a
 * labelled set (incidents with known similar partners), does retrieval rank the right partner in the top-k?
 * Retrieval decides what the model gets to see, so bad retrieval means bad triage no matter how good the model is.
 * <p>
 * This version uses the deterministic fake embedding, so it guards the whole pipeline (normalize -> embed -> store ->
 * search -> rank) against regressions. Judging a real embedding model is {@link RetrievalEvaluationOllamaIT}.
 * The isolated property gives this class its own empty database so other tests' rows cannot affect the ranking.
 */
@IntegrationTest
@TestPropertySource(properties = "triage.test.database=retrieval-evaluation")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class RetrievalEvaluationIT {

    @Autowired IncidentService incidentService;
    @Autowired RunbookService runbookService;
    @Autowired VectorIndex vectorIndex;
    @Autowired IncidentRepository incidentRepository;
    @Autowired RunbookRepository runbookRepository;

    RetrievalEvaluator evaluator;

    @BeforeAll
    void ingestFixture() {
        evaluator = new RetrievalEvaluator(incidentService, runbookService, vectorIndex, incidentRepository, runbookRepository);
        evaluator.ingest();
    }

    @Test
    void everyIncidentsKnownSimilarPartnerIsInTheTopThree() {
        RetrievalEvaluator.Report report = evaluator.evaluateIncidentRetrieval(3);
        System.out.println(report.table());
        System.out.println(evaluator.runbookTable()); // visible in the surefire output: the score table used to tune thresholds

        assertThat(report.cases()).hasSize(10);
        assertThat(report.recallAtK()).as("recall@3").isEqualTo(1.0);
        assertThat(report.meanReciprocalRank()).as("MRR").isGreaterThanOrEqualTo(0.9);
    }

    @Test
    void partnersScoreClearlyHigherThanTheBestNonPartner() {
        RetrievalEvaluator.Report report = evaluator.evaluateIncidentRetrieval(3);

        assertThat(report.cases()).allSatisfy(c -> assertThat(c.partnerScore())
                .as("%s: partner %s should beat the best non-partner", c.key(), c.partner())
                .isGreaterThan(c.bestOtherScore()));
    }

    @Test
    void theRightRunbookIsRankedFirstForEachSymptomDescription() {
        assertThat(evaluator.fixture().runbookQueries()).hasSize(3).allSatisfy(q ->
                assertThat(evaluator.topRunbookTitle(q)).as(q.title()).isEqualTo(q.expectedRunbook()));
    }
}
