package com.incidenttriage.eval;

import com.incidenttriage.PgVectorTestContainerConfig;
import com.incidenttriage.repository.IncidentRepository;
import com.incidenttriage.repository.RunbookRepository;
import com.incidenttriage.service.IncidentService;
import com.incidenttriage.service.RunbookService;
import com.incidenttriage.vector.HybridProperties;
import com.incidenttriage.vector.KeywordSearch;
import com.incidenttriage.vector.SpringAiVectorIndex;
import com.incidenttriage.vector.VectorIndex;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

/**
 * Benchmark for the README: pure vector search against hybrid (vector + full-text) search on the labelled corpus, with
 * the REAL embedding model. It asserts nothing; it prints two Markdown table rows to paste into the README.
 * <pre>
 *   ollama pull nomic-embed-text
 *   mvn test -Dtest=HybridBenchmarkOllamaIT -Deval.ollama=true
 * </pre>
 * Latency is the median of repeated incident searches (one embedding call plus one or two database queries).
 */
@SpringBootTest
@Import(PgVectorTestContainerConfig.class)
@EnabledIfSystemProperty(named = "eval.ollama", matches = "true")
class HybridBenchmarkOllamaIT {

    private static final int REPEATS = 5;

    @Autowired IncidentService incidentService;
    @Autowired RunbookService runbookService;
    @Autowired VectorIndex configuredIndex;
    @Autowired VectorStore vectorStore;
    @Autowired KeywordSearch keywordSearch;
    @Autowired IncidentRepository incidentRepository;
    @Autowired RunbookRepository runbookRepository;
    @Value("${spring.ai.ollama.embedding.options.model}") String embeddingModel;

    @Test
    void printsPureVectorAndHybridRows() {
        RetrievalEvaluator ingested = new RetrievalEvaluator(incidentService, runbookService, configuredIndex,
                incidentRepository, runbookRepository);
        ingested.ingest();

        VectorIndex pure = new SpringAiVectorIndex(vectorStore);
        VectorIndex hybrid = new SpringAiVectorIndex(vectorStore, keywordSearch, new HybridProperties(true, 20, 0.05, 60));

        System.out.println("\n| Embedding model | Search | recall@3 | MRR | median search ms |");
        System.out.println("|---|---|---|---|---|");
        System.out.println(row("pure vector", ingested.searchingWith(pure)));
        System.out.println(row("hybrid (vector + full-text)", ingested.searchingWith(hybrid)));
    }

    private String row(String label, RetrievalEvaluator evaluator) {
        List<Long> millis = new ArrayList<>();
        RetrievalEvaluator.Report report = null;
        for (int i = 0; i < REPEATS; i++) {
            long start = System.nanoTime();
            report = evaluator.evaluateIncidentRetrieval(3);
            millis.add((System.nanoTime() - start) / 1_000_000 / evaluator.fixture().incidents().size());
        }
        Collections.sort(millis);
        return "| %s | %s | %.2f | %.2f | %d |".formatted(embeddingModel, label, report.recallAtK(),
                report.meanReciprocalRank(), millis.get(millis.size() / 2));
    }
}
