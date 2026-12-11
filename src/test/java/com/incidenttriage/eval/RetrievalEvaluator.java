package com.incidenttriage.eval;

import com.incidenttriage.domain.Incident;
import com.incidenttriage.domain.RetrievalResult;
import com.incidenttriage.domain.Severity;
import com.incidenttriage.domain.SimilarIncident;
import com.incidenttriage.eval.RetrievalFixture.IncidentCase;
import com.incidenttriage.eval.RetrievalFixture.RunbookQuery;
import com.incidenttriage.repository.IncidentRepository;
import com.incidenttriage.repository.RunbookRepository;
import com.incidenttriage.service.IncidentService;
import com.incidenttriage.service.RetrievalProperties;
import com.incidenttriage.service.RetrievalService;
import com.incidenttriage.service.RunbookService;
import com.incidenttriage.service.SimilarityProperties;
import com.incidenttriage.service.SimilarityService;
import com.incidenttriage.service.SubmitIncidentCommand;
import com.incidenttriage.vector.VectorIndex;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Runs the retrieval evaluation: ingests the labelled fixture through the real services, then asks "which past
 * incidents are most similar?" for each incident and checks whether its known partner is among the top-k.
 * <p>
 * The similarity threshold is set to 0 here on purpose: we want to evaluate RANKING quality. Choosing the
 * production threshold is a separate decision made by looking at the score table this prints.
 */
public class RetrievalEvaluator {

    public record Case(String key, String partner, int rank, double partnerScore, double bestOtherScore) {
        boolean hit(int k) {
            return rank > 0 && rank <= k;
        }
    }

    public record Report(List<Case> cases, int k) {
        public double recallAtK() {
            return cases.stream().filter(c -> c.hit(k)).count() / (double) cases.size();
        }

        public double meanReciprocalRank() {
            return cases.stream().mapToDouble(c -> c.rank() > 0 ? 1.0 / c.rank() : 0.0).average().orElse(0);
        }

        public String table() {
            StringBuilder sb = new StringBuilder(String.format(Locale.ROOT,
                    "%nRetrieval evaluation: recall@%d=%.2f  MRR=%.2f%n", k, recallAtK(), meanReciprocalRank()));
            sb.append(String.format(Locale.ROOT, "%-4s %-8s %-5s %-14s %s%n", "case", "partner", "rank", "partnerScore", "bestOtherScore"));
            cases.forEach(c -> sb.append(String.format(Locale.ROOT, "%-4s %-8s %-5s %-14.3f %.3f%n",
                    c.key(), c.partner(), c.rank() > 0 ? c.rank() : "miss", c.partnerScore(), c.bestOtherScore())));
            return sb.toString();
        }
    }

    private final RetrievalFixture fixture = RetrievalFixture.load();
    private final IncidentService incidentService;
    private final RunbookService runbookService;
    private final IncidentRepository incidentRepository;
    private final SimilarityService rankAllOthers;
    private final RetrievalService rankingOnlyRetrieval;
    private final Map<String, UUID> idsByKey;
    private final RunbookRepository runbookRepository;

    public RetrievalEvaluator(IncidentService incidentService, RunbookService runbookService, VectorIndex vectorIndex,
                              IncidentRepository incidentRepository, RunbookRepository runbookRepository) {
        this(incidentService, runbookService, vectorIndex, incidentRepository, runbookRepository, new HashMap<>());
    }

    private RetrievalEvaluator(IncidentService incidentService, RunbookService runbookService, VectorIndex vectorIndex,
                               IncidentRepository incidentRepository, RunbookRepository runbookRepository,
                               Map<String, UUID> idsByKey) {
        this.idsByKey = idsByKey;
        this.runbookRepository = runbookRepository;
        this.incidentService = incidentService;
        this.runbookService = runbookService;
        this.incidentRepository = incidentRepository;
        // topK = whole corpus and threshold 0: return every other incident, ranked, so the partner's true rank shows.
        this.rankAllOthers = new SimilarityService(vectorIndex, incidentRepository,
                new SimilarityProperties(fixture.incidents().size(), 0.0));
        this.rankingOnlyRetrieval = new RetrievalService(
                new SimilarityService(vectorIndex, incidentRepository, new SimilarityProperties(3, 0.0)),
                vectorIndex, runbookRepository, new RetrievalProperties(3, 0.0));
    }

    /** The same ingested corpus, searched through a different index (e.g. pure vector vs hybrid). No re-ingest. */
    public RetrievalEvaluator searchingWith(VectorIndex other) {
        return new RetrievalEvaluator(incidentService, runbookService, other, incidentRepository, runbookRepository, idsByKey);
    }

    public RetrievalFixture fixture() {
        return fixture;
    }

    /** Ingest the corpus through the real submit path (normalize -> embed -> index). */
    public void ingest() {
        for (IncidentCase c : fixture.incidents()) {
            Incident saved = incidentService.submit(new SubmitIncidentCommand(
                    c.service(), Severity.valueOf(c.severity()), c.title(), c.logText(), c.stackTrace())).incident();
            idsByKey.put(c.key(), saved.getId());
        }
        fixture.runbooks().forEach(r -> runbookService.upload(r.filename(), r.content()));
    }

    /** For each incident: rank of its known partner among ALL other incidents (not just top-k), by similarity. */
    public Report evaluateIncidentRetrieval(int k) {
        List<Case> cases = new ArrayList<>();
        for (IncidentCase c : fixture.incidents()) {
            Incident incident = incidentRepository.findById(idsByKey.get(c.key())).orElseThrow();
            List<SimilarIncident> ranked = rankAllOthers.findSimilar(incident);
            String partner = fixture.partnerOf(c.key());
            UUID partnerId = idsByKey.get(partner);
            int rank = 0;
            double partnerScore = 0;
            double bestOther = 0;
            for (int i = 0; i < ranked.size(); i++) {
                SimilarIncident s = ranked.get(i);
                if (s.incident().getId().equals(partnerId)) {
                    rank = i + 1;
                    partnerScore = s.score();
                } else if (idsByKey.containsValue(s.incident().getId())) {
                    bestOther = Math.max(bestOther, s.score());
                }
            }
            cases.add(new Case(c.key(), partner, rank, partnerScore, bestOther));
        }
        return new Report(cases, k);
    }

    /** Title of the runbook ranked first for the query, or null if none. */
    public String topRunbookTitle(RunbookQuery query) {
        RetrievalResult result = retrieveRunbooks(query);
        return result.runbookHits().isEmpty() ? null : result.runbookHits().get(0).title();
    }

    private RetrievalResult retrieveRunbooks(RunbookQuery query) {
        Incident probe = new Incident("eval", Severity.LOW, query.title(), query.logText(), null,
                query.title() + "\n" + query.logText());
        return rankingOnlyRetrieval.retrieve(probe);
    }

    /** Scores of the top runbook hits per query: the data for choosing triage.retrieval.runbook-min-score. */
    public String runbookTable() {
        StringBuilder sb = new StringBuilder(String.format(Locale.ROOT, "%nRunbook retrieval (top hit per query)%n"));
        for (RunbookQuery q : fixture.runbookQueries()) {
            var hits = retrieveRunbooks(q).runbookHits();
            sb.append(String.format(Locale.ROOT, "expected=%-34s got=%-34s score=%.3f%n", q.expectedRunbook(),
                    hits.isEmpty() ? "none" : hits.get(0).title(), hits.isEmpty() ? 0.0 : hits.get(0).score()));
        }
        return sb.toString();
    }
}
