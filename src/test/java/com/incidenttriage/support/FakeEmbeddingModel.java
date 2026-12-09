package com.incidenttriage.support;

import java.util.ArrayList;
import java.util.List;
import org.springframework.ai.document.Document;
import org.springframework.ai.embedding.Embedding;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.embedding.EmbeddingRequest;
import org.springframework.ai.embedding.EmbeddingResponse;

/**
 * Deterministic stand-in for a real embedding model, so tests need no Ollama and no network.
 * <p>
 * "Hashed bag of words": each word is hashed to {@value #SLOTS_PER_TOKEN} of the 768 slots and counted, then the
 * vector is scaled to length 1. Using several slots per word means one accidental hash collision between two
 * unrelated words only nudges the similarity slightly instead of making unrelated texts look related. Texts that share words point in similar directions (high cosine similarity); texts with no
 * shared words are close to orthogonal. It is crude next to a neural model, but it behaves the same way
 * every run, which is what a test needs.
 */
public class FakeEmbeddingModel implements EmbeddingModel {

    public static final int DIMENSIONS = 768;
    private static final int SLOTS_PER_TOKEN = 3;

    @Override
    public EmbeddingResponse call(EmbeddingRequest request) {
        List<Embedding> embeddings = new ArrayList<>();
        List<String> texts = request.getInstructions();
        for (int i = 0; i < texts.size(); i++) {
            embeddings.add(new Embedding(vectorize(texts.get(i)), i));
        }
        return new EmbeddingResponse(embeddings);
    }

    @Override
    public float[] embed(Document document) {
        return vectorize(document.getText());
    }

    @Override
    public float[] embed(String text) {
        return vectorize(text);
    }

    @Override
    public int dimensions() {
        return DIMENSIONS;
    }

    private static float[] vectorize(String text) {
        float[] vector = new float[DIMENSIONS];
        for (String token : text.toLowerCase().split("[^a-z]+")) {
            if (!token.isEmpty()) {
                for (int k = 0; k < SLOTS_PER_TOKEN; k++) {
                    // String.hashCode is specified by the JLS, so it is identical on every JVM and run.
                    vector[Math.floorMod((token + "#" + k).hashCode(), DIMENSIONS)] += 1f;
                }
            }
        }
        double norm = 0;
        for (float v : vector) {
            norm += v * v;
        }
        if (norm == 0) {
            vector[0] = 1f; // empty text: a fixed unit vector avoids NaN in cosine distance
            return vector;
        }
        float scale = (float) (1.0 / Math.sqrt(norm));
        for (int i = 0; i < vector.length; i++) {
            vector[i] *= scale;
        }
        return vector;
    }
}
