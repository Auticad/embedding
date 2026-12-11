package it.embedding.ingestion;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

import it.embedding.common.Vectors;
import it.embedding.document.chunk.TextChunk;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class ChunkRepository {

    /** Un chunk letto dal database (senza il vettore), con i dati del documento di origine. */
    public record ChunkView(UUID id, UUID documentId, String filename, int chunkIndex, String section, Integer page,
                            String content, int tokens) {
    }

    /** Chunk con vettore, usato per la scrittura verso gli indici secondari. */
    public record ChunkVector(UUID id, UUID ownerId, UUID documentId, int chunkIndex, float[] embedding) {
    }

    private final JdbcTemplate jdbcTemplate;
    private final JdbcClient jdbc;

    public ChunkRepository(JdbcTemplate jdbcTemplate, JdbcClient jdbc) {
        this.jdbcTemplate = jdbcTemplate;
        this.jdbc = jdbc;
    }

    /** Inserisce tutti i chunk di un documento (fonte di verita': pgvector). Restituisce gli id generati. */
    public List<UUID> insertAll(UUID documentId, UUID ownerId, List<TextChunk> chunks, List<float[]> embeddings,
                                String model, int version) {
        List<UUID> ids = chunks.stream().map(c -> UUID.randomUUID()).toList();
        jdbcTemplate.batchUpdate("""
                INSERT INTO document_chunk (id, document_id, owner_id, chunk_index, section, page, content, token_count,
                                            embedding, embedding_model, embedding_version)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?::vector, ?, ?)""", chunks, 200, (ps, c) -> {
            int i = c.index();
            ps.setObject(1, ids.get(i));
            ps.setObject(2, documentId);
            ps.setObject(3, ownerId);
            ps.setInt(4, i);
            ps.setString(5, c.section());
            if (c.page() == null) {
                ps.setNull(6, java.sql.Types.INTEGER);
            } else {
                ps.setInt(6, c.page());
            }
            ps.setString(7, c.text());
            ps.setInt(8, c.tokens());
            ps.setString(9, Vectors.toLiteral(embeddings.get(i)));
            ps.setString(10, model);
            ps.setInt(11, version);
        });
        return ids;
    }

    public void deleteByDocument(UUID documentId) {
        jdbc.sql("DELETE FROM document_chunk WHERE document_id = ?").param(documentId).update();
    }

    /** Legge i chunk per id, SEMPRE filtrando per proprietario (difesa in profondita' oltre al filtro nell'indice). */
    public List<ChunkView> findByIds(UUID ownerId, Collection<UUID> ids) {
        if (ids.isEmpty()) {
            return List.of();
        }
        return jdbc.sql("""
                SELECT c.id, c.document_id, d.filename, c.chunk_index, c.section, c.page, c.content, c.token_count
                FROM document_chunk c JOIN document d ON d.id = c.document_id
                WHERE c.owner_id = :owner AND c.id IN (:ids)""")
                .param("owner", ownerId).param("ids", ids)
                .query((rs, n) -> new ChunkView(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getString(3),
                        rs.getInt(4), rs.getString(5), (Integer) rs.getObject(6), rs.getString(7), rs.getInt(8)))
                .list();
    }

    public List<ChunkView> listByDocument(UUID ownerId, UUID documentId, int offset, int limit) {
        return jdbc.sql("""
                SELECT c.id, c.document_id, d.filename, c.chunk_index, c.section, c.page, c.content, c.token_count
                FROM document_chunk c JOIN document d ON d.id = c.document_id
                WHERE c.owner_id = ? AND c.document_id = ? ORDER BY c.chunk_index OFFSET ? LIMIT ?""")
                .params(ownerId, documentId, offset, limit)
                .query((rs, n) -> new ChunkView(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getString(3),
                        rs.getInt(4), rs.getString(5), (Integer) rs.getObject(6), rs.getString(7), rs.getInt(8)))
                .list();
    }

    public long countAll() {
        return jdbc.sql("SELECT count(*) FROM document_chunk").query(Long.class).single();
    }

    public long countByOwner(UUID ownerId) {
        return jdbc.sql("SELECT count(*) FROM document_chunk WHERE owner_id = ?").param(ownerId).query(Long.class).single();
    }

    /** Pagina di vettori in ordine di id (keyset), per ricostruire un indice secondario dal database. */
    public List<ChunkVector> vectorsAfter(UUID afterId, int limit) {
        String sql = afterId == null
                ? "SELECT id, owner_id, document_id, chunk_index, embedding::text FROM document_chunk ORDER BY id LIMIT ?"
                : "SELECT id, owner_id, document_id, chunk_index, embedding::text FROM document_chunk WHERE id > ? ORDER BY id LIMIT ?";
        var spec = afterId == null ? jdbc.sql(sql).param(limit) : jdbc.sql(sql).params(afterId, limit);
        return spec.query((rs, n) -> new ChunkVector(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class),
                rs.getObject(3, UUID.class), rs.getInt(4), Vectors.parse(rs.getString(5)))).list();
    }
}
