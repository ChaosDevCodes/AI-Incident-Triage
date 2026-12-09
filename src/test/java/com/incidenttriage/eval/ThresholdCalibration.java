package com.incidenttriage.eval;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.incidenttriage.domain.Incident;
import com.incidenttriage.domain.Severity;
import com.incidenttriage.eval.ThresholdSelector.Metrics;
import com.incidenttriage.eval.ThresholdSelector.ScoredPair;
import com.incidenttriage.repository.IncidentRepository;
import com.incidenttriage.repository.RunbookRepository;
import com.incidenttriage.service.IncidentService;
import com.incidenttriage.service.RunbookService;
import com.incidenttriage.service.SimilarityProperties;
import com.incidenttriage.service.SimilarityService;
import com.incidenttriage.service.SubmitIncidentCommand;
import com.incidenttriage.vector.DocType;
import com.incidenttriage.vector.VectorIndex;
import com.incidenttriage.vector.VectorMatch;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Measures how real similarity scores are distributed for pairs that are related (same failure category) and pairs
 * that are not, so the production thresholds can be chosen from data instead of guessed.
 * <p>
 * Every incident goes through the real submit path (normalize, embed, index) and every score comes from the real
 * pgvector query, exactly as in production.
 */
public class ThresholdCalibration {

    @JsonIgnoreProperties(ignoreUnknown = true)
    record CategoryIncident(String key, String category, String split, String service, String severity, String title,
                            String logText, String stackTrace) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record CategoryFixture(List<CategoryIncident> incidents) {
    }

    /** Which category has a runbook. The other categories have none, so a runbook hit for them is a false positive. */
    static final Map<String, String> RUNBOOK_FOR_CATEGORY = Map.of(
            "db-pool", "Database connection pool exhaustion",
            "kafka-lag", "Kafka consumer lag",
            "oom-heap", "JVM out of memory");

    /** All scored incident pairs, each unordered pair once, tagged with the split it belongs to. */
    public record IncidentPairs(List<ScoredPair> tune, List<ScoredPair> holdout, List<ScoredPair> all,
                                List<String> hardestUnrelated, List<String> weakestRelated,
                                List<List<ScoredPair>> perQuery) {
    }

    private final List<CategoryIncident> fixture;
    private final RetrievalFixture runbookFixture = RetrievalFixture.load();
    private final IncidentService incidentService;
    private final RunbookService runbookService;
    private final VectorIndex vectorIndex;
    private final IncidentRepository incidentRepository;
    private final RunbookRepository runbookRepository;
    private final Map<String, UUID> idsByKey = new HashMap<>();

    public ThresholdCalibration(IncidentService incidentService, RunbookService runbookService, VectorIndex vectorIndex,
                                IncidentRepository incidentRepository, RunbookRepository runbookRepository) {
        this.fixture = load();
        this.incidentService = incidentService;
        this.runbookService = runbookService;
        this.vectorIndex = vectorIndex;
        this.incidentRepository = incidentRepository;
        this.runbookRepository = runbookRepository;
    }

    private static List<CategoryIncident> load() {
        try (InputStream in = ThresholdCalibration.class.getResourceAsStream("/eval/category-fixture.json")) {
            return new ObjectMapper().readValue(in, CategoryFixture.class).incidents();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public int incidentCount() {
        return fixture.size();
    }

    public void ingest() {
        for (CategoryIncident c : fixture) {
            Incident saved = incidentService.submit(new SubmitIncidentCommand(c.service(), Severity.valueOf(c.severity()),
                    c.title(), c.logText(), c.stackTrace())).incident();
            idsByKey.put(c.key(), saved.getId());
        }
        runbookFixture.runbooks().forEach(r -> runbookService.upload(r.filename(), r.content()));
    }

    /** Scores every incident against every other one through the production similarity query (threshold 0). */
    public IncidentPairs scoreIncidentPairs() {
        SimilarityService everything = new SimilarityService(vectorIndex, incidentRepository,
                new SimilarityProperties(fixture.size(), 0.0));
        Map<UUID, CategoryIncident> byId = new HashMap<>();
        fixture.forEach(c -> byId.put(idsByKey.get(c.key()), c));

        List<ScoredPair> tune = new ArrayList<>();
        List<ScoredPair> holdout = new ArrayList<>();
        List<ScoredPair> all = new ArrayList<>();
        List<String> described = new ArrayList<>(); // "score|label|text" for the readable extremes below
        List<List<ScoredPair>> perQuery = new ArrayList<>(); // for each incident: all others, best first
        for (CategoryIncident a : fixture) {
            Incident incident = incidentRepository.findById(idsByKey.get(a.key())).orElseThrow();
            List<ScoredPair> ranked = new ArrayList<>();
            everything.findSimilar(incident).forEach(s -> {
                CategoryIncident b = byId.get(s.incident().getId());
                if (b != null) ranked.add(new ScoredPair(s.score(), a.category().equals(b.category())));
                if (b == null || a.key().compareTo(b.key()) >= 0) return; // each unordered pair once
                boolean related = a.category().equals(b.category());
                ScoredPair pair = new ScoredPair(s.score(), related);
                all.add(pair);
                if (a.split().equals("tune") && b.split().equals("tune")) tune.add(pair);
                if (a.split().equals("holdout") && b.split().equals("holdout")) holdout.add(pair);
                described.add(String.format(Locale.ROOT, "%.3f|%s|%s  <->  %s", s.score(), related ? "R" : "U",
                        a.key() + " " + abbreviate(a.title()), b.key() + " " + abbreviate(b.title())));
            });
            perQuery.add(ranked);
        }
        List<String> hardest = described.stream().filter(d -> d.contains("|U|")).sorted().toList().reversed()
                .stream().limit(12).toList();
        List<String> weakest = described.stream().filter(d -> d.contains("|R|")).sorted().limit(12).toList();
        return new IncidentPairs(tune, holdout, all, hardest, weakest, perQuery);
    }

    /** For each incident and each runbook: the best chunk score, and whether that runbook is the right one. */
    public List<ScoredPair> scoreRunbookPairs() {
        Map<UUID, String> runbookTitles = new HashMap<>();
        runbookRepository.findAll().forEach(r -> runbookTitles.put(r.getId(), r.getTitle()));
        List<ScoredPair> pairs = new ArrayList<>();
        for (CategoryIncident c : fixture) {
            Incident incident = incidentRepository.findById(idsByKey.get(c.key())).orElseThrow();
            Map<String, Double> bestPerRunbook = new HashMap<>();
            for (VectorMatch m : vectorIndex.search(incident.getNormalizedText(), DocType.RUNBOOK_CHUNK, 50, 0.0)) {
                bestPerRunbook.merge(runbookTitles.get(m.refId()), m.score(), Math::max);
            }
            String expected = RUNBOOK_FOR_CATEGORY.get(c.category());
            runbookTitles.values().forEach(title ->
                    pairs.add(new ScoredPair(bestPerRunbook.getOrDefault(title, 0.0), title.equals(expected))));
        }
        return pairs;
    }

    /** Precision and recall at a range of thresholds, tune and holdout side by side. */
    public static String sweepTable(String heading, List<ScoredPair> tune, List<ScoredPair> holdout, double from,
                                    double to, double step) {
        StringBuilder sb = new StringBuilder(String.format(Locale.ROOT, "%n%s%n", heading));
        sb.append(String.format(Locale.ROOT, "%-9s | %-26s | %-26s%n", "threshold", "tune (prec / recall)", "holdout (prec / recall)"));
        for (double t = from; t <= to + 1e-9; t += step) {
            Metrics a = ThresholdSelector.at(tune, t);
            Metrics b = ThresholdSelector.at(holdout, t);
            sb.append(String.format(Locale.ROOT, "%-9.3f | %.2f / %.2f  (fp %-3d)       | %.2f / %.2f  (fp %-3d)%n", t,
                    a.precision(), a.recall(), a.falsePositives(), b.precision(), b.recall(), b.falsePositives()));
        }
        return sb.toString();
    }

    /** What users experience at one threshold, over all incidents (shares are 0..1). */
    public record QueryMetrics(double relatedShare, double noisyShare, double emptyShare, double avgListPrecision) {
    }

    /**
     * What a user actually experiences: for every incident, the list the API would return (best {@code topK} at or above
     * the threshold). {@code relatedShare}: incidents with at least one genuinely related result. {@code noisyShare}:
     * incidents whose list contains at least one unrelated result. {@code emptyShare}: incidents with no results.
     */
    public static QueryMetrics queryMetrics(List<List<ScoredPair>> perQuery, double threshold, int topK) {
        int related = 0;
        int noisy = 0;
        int empty = 0;
        double precisionSum = 0;
        int withResults = 0;
        for (List<ScoredPair> ranked : perQuery) {
            List<ScoredPair> shown = ranked.stream().filter(p -> p.score() >= threshold).limit(topK).toList();
            if (shown.isEmpty()) {
                empty++;
                continue;
            }
            long ok = shown.stream().filter(ScoredPair::related).count();
            if (ok > 0) related++;
            if (ok < shown.size()) noisy++;
            precisionSum += ok / (double) shown.size();
            withResults++;
        }
        double n = perQuery.size();
        return new QueryMetrics(related / n, noisy / n, empty / n, withResults == 0 ? 1.0 : precisionSum / withResults);
    }

    public static String queryLevelTable(List<List<ScoredPair>> perQuery, double from, double to, double step, int topK) {
        StringBuilder sb = new StringBuilder(String.format(Locale.ROOT, "%nPer-incident view (top %d at or above the threshold)%n", topK));
        sb.append(String.format(Locale.ROOT, "%-9s | %-21s | %-23s | %-11s | %s%n", "threshold", "has related result", "has unrelated result", "empty list", "avg list precision"));
        for (double t = from; t <= to + 1e-9; t += step) {
            QueryMetrics m = queryMetrics(perQuery, t, topK);
            sb.append(String.format(Locale.ROOT, "%-9.2f | %3.0f%%                  | %3.0f%%                    | %3.0f%%        | %.2f%n", t,
                    100 * m.relatedShare(), 100 * m.noisyShare(), 100 * m.emptyShare(), m.avgListPrecision()));
        }
        return sb.toString();
    }

    /** min / quartiles / max of the scores of one group, e.g. "related pairs in the tuning split". */
    public static String distribution(String label, List<ScoredPair> pairs, boolean related) {
        double[] s = pairs.stream().filter(p -> p.related() == related).mapToDouble(ScoredPair::score).sorted().toArray();
        if (s.length == 0) return label + ": none";
        return String.format(Locale.ROOT, "%-30s n=%-4d min=%.3f p10=%.3f median=%.3f p90=%.3f max=%.3f", label, s.length,
                s[0], s[(int) (0.1 * (s.length - 1))], s[(s.length - 1) / 2], s[(int) (0.9 * (s.length - 1))], s[s.length - 1]);
    }

    private static String abbreviate(String s) {
        return s.length() <= 48 ? s : s.substring(0, 47) + "…";
    }

    /** Used by assertions: metrics of a fixed threshold on a set of pairs. */
    public static Metrics at(List<ScoredPair> pairs, double threshold) {
        return ThresholdSelector.at(pairs, threshold);
    }

}
