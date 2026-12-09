package com.incidenttriage.eval;

import static org.assertj.core.api.Assertions.assertThat;

import com.incidenttriage.PgVectorTestContainerConfig;
import com.incidenttriage.repository.IncidentRepository;
import com.incidenttriage.repository.RunbookRepository;
import com.incidenttriage.service.IncidentService;
import com.incidenttriage.service.RunbookService;
import com.incidenttriage.vector.VectorIndex;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

/**
 * The same evaluation against the REAL embedding model. Skipped unless explicitly enabled, because it needs Ollama:
 * <pre>
 *   ollama pull nomic-embed-text
 *   mvn test -Dtest=RetrievalEvaluationOllamaIT -Deval.ollama=true
 * </pre>
 * Run it when changing the embedding model, the normalizer, the chunk size or the similarity threshold. The printed
 * table shows the real partner and non-partner scores, which is the data for choosing triage.similarity.min-score.
 */
@SpringBootTest
@Import(PgVectorTestContainerConfig.class) // real Ollama beans: no fake AI config here
@EnabledIfSystemProperty(named = "eval.ollama", matches = "true")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class RetrievalEvaluationOllamaIT {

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
    void realEmbeddingsRankKnownPartnersInTheTopThree() {
        RetrievalEvaluator.Report report = evaluator.evaluateIncidentRetrieval(3);
        System.out.println(report.table());
        System.out.println(evaluator.runbookTable());

        // Looser than the fake-embedding test: a real model may legitimately miss a paraphrase now and then.
        assertThat(report.recallAtK()).as("recall@3").isGreaterThanOrEqualTo(0.8);
    }

    @Test
    void realEmbeddingsRankTheRightRunbookFirst() {
        long correct = evaluator.fixture().runbookQueries().stream()
                .filter(q -> q.expectedRunbook().equals(evaluator.topRunbookTitle(q))).count();

        assertThat(correct).isGreaterThanOrEqualTo(2);
    }
}
