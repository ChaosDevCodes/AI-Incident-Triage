package com.incidenttriage.vector;

import com.incidenttriage.llm.LlmUnavailableException;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Component;

/** The only class that talks to Spring AI's {@link VectorStore} (backed by pgvector). */
@Component
public class SpringAiVectorIndex implements VectorIndex {

    private static final String TYPE = "type";
    private static final String REF_ID = "refId";

    private static final Logger log = LoggerFactory.getLogger(SpringAiVectorIndex.class);

    private final VectorStore vectorStore;
    private final KeywordSearch keywordSearch;
    private final HybridProperties hybrid;

    /** Pure vector search (no keyword side). */
    public SpringAiVectorIndex(VectorStore vectorStore) {
        this(vectorStore, null, new HybridProperties(false, 20, 0.05, 60));
    }

    @Autowired
    public SpringAiVectorIndex(VectorStore vectorStore, KeywordSearch keywordSearch, HybridProperties hybrid) {
        this.vectorStore = vectorStore;
        this.keywordSearch = keywordSearch;
        this.hybrid = hybrid;
    }

    @Override
    public void upsert(VectorEntry entry) {
        Document document = new Document(entry.id().toString(), entry.content(),
                Map.of(TYPE, entry.type().name(), REF_ID, entry.refId().toString()));
        try {
            vectorStore.add(List.of(document)); // PgVectorStore embeds the text, then INSERT ... ON CONFLICT UPDATE
        } catch (RuntimeException e) {
            throw translate(e);
        }
    }

    /**
     * With hybrid search on, candidates come from the vector index (cosine) and from a keyword index, and the two
     * rankings are merged with reciprocal rank fusion. Reported scores stay cosine similarities. Incidents just below
     * {@code minScore} are still returned when they also match on keywords (see {@link HybridProperties}).
     */
    @Override
    public List<VectorMatch> search(String query, DocType type, int topK, double minScore) {
        boolean useKeywords = hybrid.enabled() && keywordSearch != null;
        if (!useKeywords) {
            return vectorSearch(query, type, topK, minScore);
        }
        double margin = type == DocType.INCIDENT ? hybrid.rescueMargin() : 0.0;
        int pool = Math.max(hybrid.candidatePool(), topK);
        List<VectorMatch> candidates = vectorSearch(query, type, pool, Math.max(0.0, minScore - margin));
        List<UUID> keywordRanking;
        try {
            keywordRanking = keywordSearch.search(query, type, pool);
        } catch (DataAccessException e) {
            log.warn("Keyword search failed, using vector results only: {}", e.toString());
            return candidates.stream().filter(m -> m.score() >= minScore).limit(topK).toList();
        }
        Set<UUID> keywordHits = new HashSet<>(keywordRanking);
        Map<UUID, Double> fused = RankFusion.fuse(
                candidates.stream().map(VectorMatch::id).toList(), keywordRanking, hybrid.rrfK());
        return candidates.stream()
                .filter(m -> m.score() >= minScore || keywordHits.contains(m.id()))
                .sorted((a, b) -> Double.compare(fused.get(b.id()), fused.get(a.id())))
                .limit(topK)
                .toList();
    }

    private List<VectorMatch> vectorSearch(String query, DocType type, int topK, double minScore) {
        SearchRequest request = SearchRequest.builder()
                .query(query)
                .topK(topK)
                .similarityThreshold(minScore)
                .filterExpression(TYPE + " == '" + type.name() + "'")
                .build();
        List<Document> documents;
        try {
            documents = vectorStore.similaritySearch(request); // embeds the query, then runs the pgvector query
        } catch (RuntimeException e) {
            throw translate(e);
        }
        return documents.stream()
                .map(doc -> new VectorMatch(
                        UUID.fromString(doc.getId()),
                        UUID.fromString((String) doc.getMetadata().get(REF_ID)),
                        DocType.valueOf((String) doc.getMetadata().get(TYPE)),
                        doc.getText(),
                        doc.getScore()))
                .toList();
    }

    /**
     * Both calls above can fail in two different places: the embedding model (Ollama) or the database.
     * Database errors are passed through untouched; anything else is the embedding call failing, which we report as
     * "AI backend unavailable" (HTTP 503) instead of letting it become an anonymous 500.
     */
    private static RuntimeException translate(RuntimeException e) {
        if (e instanceof DataAccessException) {
            return e;
        }
        return new LlmUnavailableException("The embedding model call failed: " + e.getMessage(), e);
    }
}
