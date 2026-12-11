package it.embedding.vector;

import java.util.List;

import it.embedding.ingestion.ChunkRepository;
import it.embedding.ingestion.ChunkRepository.ChunkVector;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

/**
 * Decide quale indice risponde alle ricerche (switch pgvector/Qdrant) e se le scritture vanno anche su Qdrant.
 * pgvector resta sempre la fonte di verita': se Qdrant non e' raggiungibile si torna a pgvector.
 */
@Service
public class VectorRouter {

    private static final Logger log = LoggerFactory.getLogger(VectorRouter.class);

    public record Status(String requested, String effective, boolean dualWrite, boolean qdrantAvailable,
                         long pgvectorCount, Long qdrantCount, boolean fallback) {
    }

    private final JdbcClient jdbc;
    private final PgVectorIndex pg;
    private final QdrantIndex qdrant;
    private final QdrantApi qdrantApi;
    private final ChunkRepository chunks;

    public VectorRouter(JdbcClient jdbc, PgVectorIndex pg, QdrantIndex qdrant, QdrantApi qdrantApi, ChunkRepository chunks) {
        this.jdbc = jdbc;
        this.pg = pg;
        this.qdrant = qdrant;
        this.qdrantApi = qdrantApi;
        this.chunks = chunks;
    }

    private String setting(String key) {
        return jdbc.sql("SELECT value FROM app_setting WHERE key = ?").param(key).query(String.class).optional().orElse("");
    }

    private void put(String key, String value) {
        jdbc.sql("INSERT INTO app_setting (key, value) VALUES (?, ?) ON CONFLICT (key) DO UPDATE SET value = EXCLUDED.value")
                .params(key, value).update();
    }

    public VectorIndex active() {
        if ("qdrant".equals(setting("vector.active"))) {
            if (qdrantApi.available()) {
                return qdrant;
            }
            log.warn("Qdrant richiesto ma non raggiungibile: uso pgvector");
        }
        return pg;
    }

    public boolean dualWrite() {
        return Boolean.parseBoolean(setting("vector.qdrant.dual_write"));
    }

    public void configure(String active, Boolean dualWrite) {
        if (active != null) {
            if (!List.of("pgvector", "qdrant").contains(active)) {
                throw it.embedding.common.ApiException.badRequest("Indice sconosciuto: " + active);
            }
            if ("qdrant".equals(active) && !qdrantApi.available()) {
                throw it.embedding.common.ApiException.conflict("Qdrant non e' raggiungibile: avvia il container e riprova");
            }
            put("vector.active", active);
        }
        if (dualWrite != null) {
            put("vector.qdrant.dual_write", String.valueOf(dualWrite));
        }
    }

    public Status status() {
        String requested = setting("vector.active");
        boolean available = qdrantApi.available();
        Long qc = null;
        if (available) {
            try {
                qc = qdrant.count();
            } catch (RuntimeException e) {
                log.debug("Conteggio Qdrant non disponibile: {}", e.getMessage());
            }
        }
        boolean fallback = "qdrant".equals(requested) && !available;
        return new Status(requested, fallback ? "pgvector" : requested, dualWrite(), available, pg.count(), qc, fallback);
    }

    /** Dopo l'ingestione: scrive su Qdrant se la doppia scrittura e' attiva. Un errore non annulla l'ingestione. */
    public String afterIngestion(List<ChunkVector> vectors) {
        if (!dualWrite()) {
            return null;
        }
        try {
            qdrant.upsert(vectors);
            return null;
        } catch (RuntimeException e) {
            log.warn("Scrittura su Qdrant fallita: {}", e.getMessage());
            return "Scrittura su Qdrant non riuscita (pgvector e' aggiornato): " + e.getMessage();
        }
    }

    public void afterDelete(java.util.UUID documentId) {
        if (!qdrantApi.available()) {
            return;
        }
        try {
            qdrant.deleteByDocument(documentId);
        } catch (RuntimeException e) {
            log.warn("Cancellazione su Qdrant fallita per {}: {}", documentId, e.getMessage());
        }
    }

    /** Ricostruisce l'intera collezione Qdrant a partire da pgvector. Restituisce il numero di vettori scritti. */
    public long reindexQdrant() {
        if (!qdrantApi.available()) {
            throw it.embedding.common.ApiException.conflict("Qdrant non e' raggiungibile");
        }
        qdrantApi.dropCollection(qdrant.collection());
        qdrant.ensureReady();
        long total = 0;
        java.util.UUID after = null;
        while (true) {
            List<ChunkVector> page = chunks.vectorsAfter(after, 500);
            if (page.isEmpty()) {
                break;
            }
            qdrant.upsert(page);
            total += page.size();
            after = page.get(page.size() - 1).id();
        }
        return total;
    }
}
