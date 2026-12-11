package it.embedding.vector;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

import it.embedding.common.Vectors;
import it.embedding.config.AppProperties;
import it.embedding.ingestion.ChunkRepository;
import it.embedding.ingestion.ChunkRepository.ChunkVector;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

@Component
public class PgVectorIndex implements VectorIndex {

    private final JdbcClient jdbc;
    private final TransactionTemplate tx;
    private final AppProperties props;
    private final ChunkRepository chunks;

    public PgVectorIndex(JdbcClient jdbc, TransactionTemplate tx, AppProperties props, ChunkRepository chunks) {
        this.jdbc = jdbc;
        this.tx = tx;
        this.props = props;
        this.chunks = chunks;
    }

    @Override
    public String name() {
        return "pgvector";
    }

    @Override
    public void upsert(List<ChunkVector> ignored) {
        // le righe sono gia' state scritte da IngestionService: pgvector e' la fonte di verita'
    }

    @Override
    public List<Scored> search(UUID ownerId, float[] query, int topK, Collection<UUID> documentIds) {
        String literal = Vectors.toLiteral(query);
        boolean filterDocs = documentIds != null && !documentIds.isEmpty();
        return tx.execute(status -> {
            applySearchSettings();
            String sql = """
                    SELECT id, 1 - (embedding <=> CAST(:q AS vector)) AS score
                    FROM document_chunk
                    WHERE owner_id = :owner""" + (filterDocs ? " AND document_id IN (:docs)" : "") + """

                    ORDER BY embedding <=> CAST(:q AS vector)
                    LIMIT :k""";
            var spec = jdbc.sql(sql).param("q", literal).param("owner", ownerId).param("k", topK);
            if (filterDocs) {
                spec = spec.param("docs", documentIds);
            }
            return spec.query((rs, n) -> new Scored(rs.getObject(1, UUID.class), rs.getDouble(2))).list();
        });
    }

    /** ef_search piu' alto = piu' recall e piu' tempo; la scansione iterativa (pgvector >= 0.8) evita risultati incompleti con i filtri. */
    private void applySearchSettings() {
        jdbc.sql("SET LOCAL hnsw.ef_search = " + Math.max(10, Math.min(1000, props.pgvector().efSearch()))).update();
        if (props.pgvector().iterativeScan()) {
            jdbc.sql("SET LOCAL hnsw.iterative_scan = relaxed_order").update();
        }
    }

    @Override
    public void deleteByDocument(UUID documentId) {
        // le righe dei chunk si cancellano con il documento (ON DELETE CASCADE)
    }

    @Override
    public long count() {
        return chunks.countAll();
    }
}
