package it.embedding.ai;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import it.embedding.common.Tokens;
import it.embedding.config.AppProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

/** Strato sottile sul modello di embedding: batch, nuovi tentativi con attesa crescente, registro d'uso. */
@Service
public class EmbeddingService {

    private static final Logger log = LoggerFactory.getLogger(EmbeddingService.class);

    private final EmbeddingModel model;
    private final AppProperties props;
    private final JdbcClient jdbc;

    public EmbeddingService(EmbeddingModel model, AppProperties props, JdbcClient jdbc) {
        this.model = model;
        this.props = props;
        this.jdbc = jdbc;
    }

    public String modelName() {
        return props.ai().embeddingModel();
    }

    public float[] embedQuery(UUID ownerId, String text) {
        List<float[]> v = embedBatch(ownerId, List.of(text));
        return v.get(0);
    }

    public List<float[]> embedBatch(UUID ownerId, List<String> texts) {
        int tokens = texts.stream().mapToInt(Tokens::count).sum();
        List<float[]> result = withRetry(() -> model.embed(texts));
        if (result.size() != texts.size()) {
            throw new IllegalStateException("Il modello ha restituito " + result.size() + " vettori per " + texts.size() + " testi");
        }
        for (float[] v : result) {
            if (v.length != 1536) {
                throw new IllegalStateException("Dimensione inattesa del vettore: " + v.length + " (schema: 1536)");
            }
        }
        jdbc.sql("INSERT INTO usage_log (owner_id, kind, model, tokens_in) VALUES (?, 'embedding', ?, ?)")
                .params(ownerId, modelName(), tokens).update();
        return new ArrayList<>(result);
    }

    private <T> T withRetry(java.util.function.Supplier<T> call) {
        RuntimeException last = null;
        long wait = 500;
        for (int attempt = 1; attempt <= 4; attempt++) {
            try {
                return call.get();
            } catch (RuntimeException e) {
                last = e;
                log.warn("Embedding fallito (tentativo {}/4): {}", attempt, e.getMessage());
                try {
                    Thread.sleep(wait);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    throw e;
                }
                wait *= 3;
            }
        }
        throw last;
    }
}
