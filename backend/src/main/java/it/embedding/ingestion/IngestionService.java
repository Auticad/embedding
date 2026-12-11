package it.embedding.ingestion;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import it.embedding.ai.EmbeddingService;
import it.embedding.common.Vectors;
import it.embedding.config.AppProperties;
import it.embedding.document.DocumentRepository;
import it.embedding.document.chunk.Chunker;
import it.embedding.document.chunk.TextChunk;
import it.embedding.document.parse.DocType;
import it.embedding.document.parse.DocumentParser;
import it.embedding.document.parse.ParsedDocument;
import it.embedding.ingestion.ChunkRepository.ChunkVector;
import it.embedding.vector.VectorRouter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Pipeline di ingestione: parsing, chunking, embeddings (a lotti), salvataggio in pgvector.
 * Ogni passaggio pubblica eventi in tempo reale. Gli embeddings si calcolano tutti prima di scrivere:
 * il salvataggio e' un'unica transazione, quindi un errore a meta' non lascia chunk parziali.
 */
@Service
public class IngestionService implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(IngestionService.class);

    private final DocumentRepository documents;
    private final ChunkRepository chunks;
    private final DocumentParser parser;
    private final Chunker chunker;
    private final EmbeddingService embeddings;
    private final IngestionEventBus bus;
    private final VectorRouter router;
    private final AppProperties props;
    private final TransactionTemplate tx;
    private final JdbcClient jdbc;

    public IngestionService(DocumentRepository documents, ChunkRepository chunks, DocumentParser parser, Chunker chunker,
                            EmbeddingService embeddings, IngestionEventBus bus, VectorRouter router, AppProperties props,
                            TransactionTemplate tx, JdbcClient jdbc) {
        this.documents = documents;
        this.chunks = chunks;
        this.parser = parser;
        this.chunker = chunker;
        this.embeddings = embeddings;
        this.bus = bus;
        this.router = router;
        this.props = props;
        this.tx = tx;
        this.jdbc = jdbc;
    }

    @Override
    public void run(ApplicationArguments args) {
        int n = documents.failOrphans();
        if (n > 0) {
            log.warn("{} documenti in elaborazione al riavvio sono stati marcati come FAILED", n);
        }
    }

    /** Avvia l'elaborazione in background. Il chiamante ha gia' portato il documento in PROCESSING. */
    @Async("ingestionExecutor")
    public void process(UUID documentId, UUID ownerId) {
        long t0 = System.currentTimeMillis();
        var doc = documents.find(ownerId, documentId).orElse(null);
        if (doc == null) {
            return;
        }
        UUID jobId = jdbc.sql("INSERT INTO ingestion_job (document_id, phase) VALUES (?, 'PARSING') RETURNING id")
                .param(documentId).query(UUID.class).single();
        try {
            // 1. parsing
            bus.publish(documentId, IngestionEvent.of("phase", "phase", "PARSING", "message", "Lettura del documento"));
            Path file = Path.of(doc.storagePath());
            DocType type = parser.sniff(file, doc.filename());
            ParsedDocument parsed = parser.parse(file, type);
            bus.publish(documentId, IngestionEvent.of("parsed", "sections", parsed.sections().size(),
                    "pages", parsed.pageCount() == null ? 0 : parsed.pageCount(), "type", type.name()));

            // 2. chunking
            bus.publish(documentId, IngestionEvent.of("phase", "phase", "CHUNKING", "message", "Suddivisione in chunk"));
            var cfg = props.ingestion();
            List<TextChunk> list = chunker.chunk(parsed.sections(), cfg.chunkTokens(), cfg.overlapTokens());
            if (list.isEmpty()) {
                throw new IllegalStateException("Nessun chunk prodotto dal documento");
            }
            int totalTokens = list.stream().mapToInt(TextChunk::tokens).sum();
            for (TextChunk c : list) {
                String text = c.text();
                bus.publish(documentId, IngestionEvent.of("chunk", "index", c.index(), "total", list.size(),
                        "tokens", c.tokens(), "section", c.section() == null ? "" : c.section(),
                        "page", c.page() == null ? 0 : c.page(),
                        "text", text.length() > 240 ? text.substring(0, 240) + "..." : text));
            }
            bus.publish(documentId, IngestionEvent.of("chunked", "chunks", list.size(), "tokens", totalTokens));

            // 3. embeddings a lotti
            bus.publish(documentId, IngestionEvent.of("phase", "phase", "EMBEDDING",
                    "message", "Calcolo degli embeddings (" + embeddings.modelName() + ")"));
            List<float[]> vectors = new ArrayList<>();
            int batch = Math.max(1, cfg.embedBatchSize());
            for (int from = 0; from < list.size(); from += batch) {
                int to = Math.min(list.size(), from + batch);
                long b0 = System.currentTimeMillis();
                List<String> texts = list.subList(from, to).stream().map(TextChunk::embeddingText).toList();
                List<float[]> got = embeddings.embedBatch(ownerId, texts);
                vectors.addAll(got);
                List<Map<String, Object>> previews = new ArrayList<>();
                for (int i = 0; i < got.size(); i++) {
                    previews.add(Map.of("index", from + i, "norm", Math.round(Vectors.norm(got.get(i)) * 1000) / 1000.0,
                            "head", Vectors.head(got.get(i), 6)));
                }
                bus.publish(documentId, IngestionEvent.of("embedded", "from", from, "to", to - 1, "total", list.size(),
                        "ms", System.currentTimeMillis() - b0, "vectors", previews));
            }

            // 4. salvataggio atomico
            bus.publish(documentId, IngestionEvent.of("phase", "phase", "STORING", "message", "Salvataggio in pgvector"));
            final int tokensSaved = totalTokens;
            List<UUID> ids = tx.execute(status -> {
                chunks.deleteByDocument(documentId);
                List<UUID> created = chunks.insertAll(documentId, ownerId, list, vectors, embeddings.modelName(),
                        props.ai().embeddingVersion());
                documents.markReady(documentId, list.size(), tokensSaved);
                return created;
            });

            // 5. indice secondario (solo se la doppia scrittura e' attiva)
            List<ChunkVector> cv = new ArrayList<>();
            for (int i = 0; i < ids.size(); i++) {
                cv.add(new ChunkVector(ids.get(i), ownerId, documentId, i, vectors.get(i)));
            }
            String warning = router.afterIngestion(cv);
            long ms = System.currentTimeMillis() - t0;
            jdbc.sql("UPDATE ingestion_job SET phase = 'DONE', finished_at = now(), duration_ms = ?, embedding_tokens = ? WHERE id = ?")
                    .params(ms, totalTokens, jobId).update();
            bus.publish(documentId, IngestionEvent.of("done", "chunks", list.size(), "tokens", totalTokens,
                    "durationMs", ms, "warning", warning == null ? "" : warning));
        } catch (Exception e) {
            log.error("Ingestione fallita per il documento {}", documentId, e);
            String msg = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            documents.setStatus(documentId, "FAILED", msg);
            jdbc.sql("UPDATE ingestion_job SET phase = 'FAILED', finished_at = now(), duration_ms = ?, error = ? WHERE id = ?")
                    .params(System.currentTimeMillis() - t0, msg, jobId).update();
            bus.publish(documentId, IngestionEvent.of("error", "message", msg));
        }
    }
}
