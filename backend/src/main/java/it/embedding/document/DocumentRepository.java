package it.embedding.document;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class DocumentRepository {

    public record Row(UUID id, UUID ownerId, String filename, String contentType, long sizeBytes, String sha256,
                      String status, String error, Integer pageCount, int chunkCount, int tokenCount,
                      String storagePath, OffsetDateTime createdAt) {
    }

    private static final String COLS = "id, owner_id, filename, content_type, size_bytes, sha256, status, error, page_count, "
            + "chunk_count, token_count, storage_path, created_at";

    private final JdbcClient jdbc;

    public DocumentRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    private static Row map(java.sql.ResultSet rs, int n) throws java.sql.SQLException {
        return new Row(rs.getObject("id", UUID.class), rs.getObject("owner_id", UUID.class), rs.getString("filename"),
                rs.getString("content_type"), rs.getLong("size_bytes"), rs.getString("sha256").strip(),
                rs.getString("status"), rs.getString("error"), (Integer) rs.getObject("page_count"),
                rs.getInt("chunk_count"), rs.getInt("token_count"), rs.getString("storage_path"),
                rs.getObject("created_at", OffsetDateTime.class));
    }

    public UUID insertStaged(UUID id, UUID ownerId, String filename, String contentType, long size, String sha256,
                             Integer pages, String storagePath) {
        jdbc.sql("""
                INSERT INTO document (id, owner_id, filename, content_type, size_bytes, sha256, status, page_count, storage_path)
                VALUES (?, ?, ?, ?, ?, ?, 'STAGED', ?, ?)""")
                .params(id, ownerId, filename, contentType, size, sha256, pages, storagePath).update();
        return id;
    }

    public Optional<Row> find(UUID ownerId, UUID id) {
        return jdbc.sql("SELECT " + COLS + " FROM document WHERE id = ? AND owner_id = ?")
                .params(id, ownerId).query(DocumentRepository::map).optional();
    }

    public Optional<Row> findByHash(UUID ownerId, String sha256) {
        return jdbc.sql("SELECT " + COLS + " FROM document WHERE owner_id = ? AND sha256 = ?")
                .params(ownerId, sha256).query(DocumentRepository::map).optional();
    }

    public List<Row> listByOwner(UUID ownerId) {
        return jdbc.sql("SELECT " + COLS + " FROM document WHERE owner_id = ? ORDER BY created_at DESC")
                .param(ownerId).query(DocumentRepository::map).list();
    }

    public void setStatus(UUID id, String status, String error) {
        jdbc.sql("UPDATE document SET status = ?, error = ?, updated_at = now() WHERE id = ?")
                .params(status, error, id).update();
    }

    public void markReady(UUID id, int chunkCount, int tokenCount) {
        jdbc.sql("""
                UPDATE document SET status = 'READY', error = NULL, chunk_count = ?, token_count = ?, updated_at = now()
                WHERE id = ?""").params(chunkCount, tokenCount, id).update();
    }

    public int delete(UUID ownerId, UUID id) {
        return jdbc.sql("DELETE FROM document WHERE id = ? AND owner_id = ?").params(id, ownerId).update();
    }

    public List<Row> staleStaged(int hours) {
        return jdbc.sql("SELECT " + COLS + " FROM document WHERE status = 'STAGED' AND created_at < now() - make_interval(hours => ?)")
                .param(hours).query(DocumentRepository::map).list();
    }

    /** Documenti rimasti in PROCESSING dopo un riavvio dell'app: vanno marcati come falliti. */
    public int failOrphans() {
        return jdbc.sql("UPDATE document SET status = 'FAILED', error = 'Elaborazione interrotta da un riavvio', updated_at = now() "
                + "WHERE status = 'PROCESSING'").update();
    }
}
