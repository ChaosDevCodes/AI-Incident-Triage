package com.incidenttriage.vector;

import com.incidenttriage.llm.LlmUnavailableException;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Component;

/** The only class that talks to Spring AI's {@link VectorStore} (backed by pgvector). */
@Component
public class SpringAiVectorIndex implements VectorIndex {

    private static final String TYPE = "type";
    private static final String REF_ID = "refId";

    private final VectorStore vectorStore;

    public SpringAiVectorIndex(VectorStore vectorStore) {
        this.vectorStore = vectorStore;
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

    @Override
    public List<VectorMatch> search(String query, DocType type, int topK, double minScore) {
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
