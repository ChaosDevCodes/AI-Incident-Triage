package com.incidenttriage.eval;

import static org.assertj.core.api.Assertions.assertThat;

import com.incidenttriage.PgVectorTestContainerConfig;
import com.incidenttriage.eval.ThresholdSelector.Metrics;
import com.incidenttriage.eval.ThresholdSelector.ScoredPair;
import com.incidenttriage.repository.IncidentRepository;
import com.incidenttriage.repository.RunbookRepository;
import com.incidenttriage.service.IncidentService;
import com.incidenttriage.service.RetrievalProperties;
import com.incidenttriage.service.RunbookService;
import com.incidenttriage.service.SimilarityProperties;
import com.incidenttriage.vector.VectorIndex;
import java.util.List;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

/**
 * Calibrates the similarity thresholds against the REAL embedding model using same-category pairs (not just
 * paraphrases). Opt-in, because it needs Ollama:
 * <pre>mvn test -Dtest=ThresholdCalibrationOllamaIT -Deval.ollama=true</pre>
 * Re-run it when the embedding model, the normalizer or the runbooks change.
 */
@SpringBootTest
@Import(PgVectorTestContainerConfig.class) // real Ollama beans: no fake AI config here
@EnabledIfSystemProperty(named = "eval.ollama", matches = "true")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ThresholdCalibrationOllamaIT {

    @Autowired IncidentService incidentService;
    @Autowired RunbookService runbookService;
    @Autowired VectorIndex vectorIndex;
    @Autowired IncidentRepository incidentRepository;
    @Autowired RunbookRepository runbookRepository;
    @Autowired SimilarityProperties similarityProperties;
    @Autowired RetrievalProperties retrievalProperties;

    ThresholdCalibration calibration;

    @BeforeAll
    void ingest() {
        calibration = new ThresholdCalibration(incidentService, runbookService, vectorIndex, incidentRepository, runbookRepository);
        calibration.ingest();
    }

    @Test
    void reportIncidentScoreDistributionsAndTheBestThreshold() {
        ThresholdCalibration.IncidentPairs p = calibration.scoreIncidentPairs();
        StringBuilder out = new StringBuilder("\n=== INCIDENT SIMILARITY (real nomic-embed-text) ===\n");
        out.append(ThresholdCalibration.distribution("related   (tune)", p.tune(), true)).append('\n');
        out.append(ThresholdCalibration.distribution("unrelated (tune)", p.tune(), false)).append('\n');
        out.append(ThresholdCalibration.distribution("related   (holdout)", p.holdout(), true)).append('\n');
        out.append(ThresholdCalibration.distribution("unrelated (holdout)", p.holdout(), false)).append('\n');
        out.append(ThresholdCalibration.sweepTable("Sweep", p.tune(), p.holdout(), 0.40, 0.90, 0.02));
        for (double floor : List.of(0.95, 0.90, 0.85, 0.80)) {
            ThresholdSelector.choose(p.tune(), floor).ifPresentOrElse(
                    m -> out.append(String.format("%nprecision floor %.2f on tune -> threshold %.3f | tune p=%.2f r=%.2f | holdout p=%.2f r=%.2f",
                            floor, m.threshold(), m.precision(), m.recall(),
                            ThresholdSelector.at(p.holdout(), m.threshold()).precision(),
                            ThresholdSelector.at(p.holdout(), m.threshold()).recall())),
                    () -> out.append(String.format("%nprecision floor %.2f: no threshold achieves it", floor)));
        }
        out.append(String.format("%n%nAUC (can ANY threshold separate related from unrelated? 1.0 = perfectly, 0.5 = not at all): tune %.3f, holdout %.3f, all pairs %.3f%n",
                ThresholdSelector.auc(p.tune()), ThresholdSelector.auc(p.holdout()), ThresholdSelector.auc(p.all())));
        for (double floor : List.of(0.90, 0.85, 0.80, 0.70)) {
            ThresholdSelector.choose(p.all(), floor).ifPresentOrElse(
                    m -> out.append(String.format("all pairs, precision floor %.2f -> threshold %.3f (precision %.2f, recall %.2f)%n", floor, m.threshold(), m.precision(), m.recall())),
                    () -> out.append(String.format("all pairs, precision floor %.2f: no threshold achieves it%n", floor)));
        }
        out.append(ThresholdCalibration.queryLevelTable(p.perQuery(), 0.56, 0.78, 0.02, 5));
        out.append("\n\nHighest-scoring UNRELATED pairs (what a lower threshold would wrongly let through):\n");
        p.hardestUnrelated().forEach(l -> out.append("  ").append(l).append('\n'));
        out.append("\nLowest-scoring RELATED pairs (what a higher threshold would wrongly hide):\n");
        p.weakestRelated().forEach(l -> out.append("  ").append(l).append('\n'));
        System.out.println(out);
        assertThat(p.all()).hasSize(calibration.incidentCount() * (calibration.incidentCount() - 1) / 2);
    }

    @Test
    void reportRunbookScoreDistributionsAndTheBestThreshold() {
        List<ScoredPair> pairs = calibration.scoreRunbookPairs();
        StringBuilder out = new StringBuilder("\n=== RUNBOOK SIMILARITY (incident vs each runbook, best chunk) ===\n");
        out.append(ThresholdCalibration.distribution("right runbook", pairs, true)).append('\n');
        out.append(ThresholdCalibration.distribution("wrong / no runbook", pairs, false)).append('\n');
        out.append(ThresholdCalibration.sweepTable("Sweep (same pairs in both columns)", pairs, pairs, 0.66, 0.72, 0.005));
        for (double floor : List.of(0.95, 0.90, 0.85)) {
            ThresholdSelector.choose(pairs, floor).ifPresent(m -> out.append(String.format(
                    "%nprecision floor %.2f -> threshold %.3f (precision %.2f, recall %.2f)", floor, m.threshold(), m.precision(), m.recall())));
        }
        System.out.println(out);
        Metrics sanity = ThresholdSelector.at(pairs, 0.0);
        assertThat(sanity.recall()).isEqualTo(1.0);
    }

    /**
     * The calibration targets, checked against the thresholds that are actually configured in application.yml.
     * Chosen from the per-incident table above: the knee of the curve. Lower thresholds add almost no coverage but
     * double the noise; higher ones empty most lists.
     */
    @Test
    void configuredIncidentThresholdMeetsTheTargets() {
        double t = similarityProperties.minScore();
        ThresholdCalibration.QueryMetrics m = ThresholdCalibration.queryMetrics(
                calibration.scoreIncidentPairs().perQuery(), t, similarityProperties.topK());
        assertThat(m.relatedShare()).as("incidents that get at least one related result at %.2f", t).isGreaterThanOrEqualTo(0.80);
        assertThat(m.noisyShare()).as("incidents whose list contains an unrelated result at %.2f", t).isLessThanOrEqualTo(0.25);
        assertThat(m.avgListPrecision()).as("average precision of the lists at %.2f", t).isGreaterThanOrEqualTo(0.88);
    }

    @Test
    void configuredRunbookThresholdMeetsTheTargets() {
        double t = retrievalProperties.runbookMinScore();
        Metrics m = ThresholdSelector.at(calibration.scoreRunbookPairs(), t);
        assertThat(m.precision()).as("runbook precision at %.2f", t).isGreaterThanOrEqualTo(0.90);
        // Recall is only 15 right-runbook pairs, so one pair is 7 points; and just below 0.70 precision falls off a cliff
        // (three wrong runbooks get through at 0.69). Precision is the priority, so recall may be modest.
        assertThat(m.recall()).as("runbook recall at %.2f", t).isGreaterThanOrEqualTo(0.75);
    }
}
