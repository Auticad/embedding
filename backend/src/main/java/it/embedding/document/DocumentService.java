package it.embedding.document;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import it.embedding.common.ApiException;
import it.embedding.common.RateLimiter;
import it.embedding.common.Tokens;
import it.embedding.config.AppProperties;
import it.embedding.document.chunk.Chunker;
import it.embedding.document.chunk.TextChunk;
import it.embedding.document.parse.DocType;
import it.embedding.document.parse.DocumentParser;
import it.embedding.document.parse.ParsedDocument;
import it.embedding.ingestion.ChunkRepository;
import it.embedding.ingestion.IngestionEventBus;
import it.embedding.ingestion.IngestionService;
import it.embedding.vector.VectorRouter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

@Service
public class DocumentService {

    private static final Logger log = LoggerFactory.getLogger(DocumentService.class);

    public record ChunkPreview(int index, String section, Integer page, int tokens, String text) {
    }

    public record StagePreview(UUID id, String filename, String type, long sizeBytes, Integer pageCount, int sections,
                               int estimatedChunks, int estimatedTokens, double estimatedCostUsd, String embeddingModel,
                               String textPreview, List<String> outline, List<ChunkPreview> firstChunks) {
    }

    public record DocumentSummary(UUID id, String filename, String type, long sizeBytes, String status, String error,
                                  Integer pageCount, int chunkCount, int tokenCount, String createdAt,
                                  List<String> outline, String preview) {
    }

    private final DocumentRepository documents;
    private final ChunkRepository chunks;
    private final DocumentParser parser;
    private final Chunker chunker;
    private final IngestionService ingestion;
    private final IngestionEventBus bus;
    private final VectorRouter router;
    private final AppProperties props;
    private final JdbcClient jdbc;
    private final RateLimiter uploadLimiter;

    public DocumentService(DocumentRepository documents, ChunkRepository chunks, DocumentParser parser, Chunker chunker,
                           IngestionService ingestion, IngestionEventBus bus, VectorRouter router, AppProperties props,
                           JdbcClient jdbc) {
        this.documents = documents;
        this.chunks = chunks;
        this.parser = parser;
        this.chunker = chunker;
        this.ingestion = ingestion;
        this.bus = bus;
        this.router = router;
        this.props = props;
        this.jdbc = jdbc;
        this.uploadLimiter = new RateLimiter(props.security().uploadPerMinute(), Duration.ofMinutes(1));
    }

    /** Passo 1: salva il file in staging, lo analizza e restituisce l'anteprima. Nessun embedding, nessun costo. */
    public StagePreview stage(UUID ownerId, MultipartFile upload) {
        if (!uploadLimiter.tryAcquire(ownerId.toString())) {
            throw ApiException.tooMany("Troppi caricamenti: riprova tra un minuto");
        }
        if (upload == null || upload.isEmpty()) {
            throw ApiException.badRequest("Nessun file ricevuto");
        }
        String filename = sanitize(upload.getOriginalFilename());
        UUID id = UUID.randomUUID();
        Path dir = Path.of(props.storage().path(), ownerId.toString());
        Path tmp = null;
        try {
            Files.createDirectories(dir);
            tmp = Files.createTempFile(dir, "upload-", ".part");
            MessageDigest sha = MessageDigest.getInstance("SHA-256");
            try (InputStream in = new DigestInputStream(upload.getInputStream(), sha)) {
                Files.copy(in, tmp, StandardCopyOption.REPLACE_EXISTING);
            }
            String hash = HexFormat.of().formatHex(sha.digest());
            var dup = documents.findByHash(ownerId, hash);
            if (dup.isPresent()) {
                String st = dup.get().status();
                if ("STAGED".equals(st) || "FAILED".equals(st)) {
                    // anteprima abbandonata o elaborazione fallita: si riparte da zero invece di bloccare il ricaricamento
                    delete(ownerId, dup.get().id());
                } else {
                    throw ApiException.conflict("Questo file e' gia' stato caricato come \"" + dup.get().filename() + "\"");
                }
            }
            DocType type = parser.sniff(tmp, filename);
            ParsedDocument parsed = parser.parse(tmp, type);
            var cfg = props.ingestion();
            List<TextChunk> list = chunker.chunk(parsed.sections(), cfg.chunkTokens(), cfg.overlapTokens());
            int tokens = list.stream().mapToInt(TextChunk::tokens).sum();

            Path target = dir.resolve(id + "." + type.extension());
            Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
            tmp = null;
            documents.insertStaged(id, ownerId, filename, type.contentType(), Files.size(target), hash,
                    parsed.pageCount(), target.toString());

            String full = parsed.fullText();
            List<String> outline = parsed.sections().stream().map(s -> s.title() != null ? s.title()
                    : "Pagina " + s.page()).distinct().limit(15).toList();
            List<ChunkPreview> first = list.stream().limit(3)
                    .map(c -> new ChunkPreview(c.index(), c.section(), c.page(), c.tokens(), cut(c.text(), 400))).toList();
            double cost = tokens * props.ai().embeddingPricePerMillionTokens() / 1_000_000.0;
            return new StagePreview(id, filename, type.name(), Files.size(target), parsed.pageCount(),
                    parsed.sections().size(), list.size(), tokens, cost, props.ai().embeddingModel(),
                    cut(full, 1200), outline, first);
        } catch (IOException | java.security.NoSuchAlgorithmException e) {
            throw ApiException.badRequest("Impossibile salvare il file: " + e.getMessage());
        } finally {
            if (tmp != null) {
                try {
                    Files.deleteIfExists(tmp);
                } catch (IOException ignored) {
                    // file temporaneo: sara' ripulito dal job di pulizia
                }
            }
        }
    }

    /** Passo 2: conferma. Da qui parte l'ingestione (e si pagano gli embeddings). Vale anche per riprovare dopo un errore. */
    public void confirm(UUID ownerId, UUID documentId) {
        var doc = documents.find(ownerId, documentId).orElseThrow(() -> ApiException.notFound("Documento"));
        if (!List.of("STAGED", "FAILED").contains(doc.status())) {
            throw ApiException.conflict("Il documento e' gia' in stato " + doc.status());
        }
        documents.setStatus(documentId, "PROCESSING", null);
        bus.start(documentId);
        ingestion.process(documentId, ownerId);
    }

    public void delete(UUID ownerId, UUID documentId) {
        var doc = documents.find(ownerId, documentId).orElseThrow(() -> ApiException.notFound("Documento"));
        if ("PROCESSING".equals(doc.status())) {
            throw ApiException.conflict("Il documento e' in elaborazione: attendi la fine");
        }
        documents.delete(ownerId, documentId);
        router.afterDelete(documentId);
        try {
            Files.deleteIfExists(Path.of(doc.storagePath()));
        } catch (IOException e) {
            log.warn("File non cancellato: {}", doc.storagePath());
        }
    }

    public List<DocumentSummary> list(UUID ownerId) {
        List<DocumentSummary> out = new ArrayList<>();
        for (var d : documents.listByOwner(ownerId)) {
            List<String> outline = List.of();
            String preview = null;
            if ("READY".equals(d.status())) {
                outline = jdbc.sql("""
                        SELECT section FROM document_chunk WHERE document_id = ? AND section IS NOT NULL
                        GROUP BY section ORDER BY min(chunk_index) LIMIT 5""").param(d.id()).query(String.class).list();
                preview = jdbc.sql("SELECT content FROM document_chunk WHERE document_id = ? ORDER BY chunk_index LIMIT 1")
                        .param(d.id()).query(String.class).optional().map(t -> cut(t, 260)).orElse(null);
            }
            out.add(new DocumentSummary(d.id(), d.filename(), typeOf(d.contentType()), d.sizeBytes(), d.status(),
                    d.error(), d.pageCount(), d.chunkCount(), d.tokenCount(), d.createdAt().toString(), outline, preview));
        }
        return out;
    }

    public List<ChunkRepository.ChunkView> chunksOf(UUID ownerId, UUID documentId, int offset, int limit) {
        documents.find(ownerId, documentId).orElseThrow(() -> ApiException.notFound("Documento"));
        return chunks.listByDocument(ownerId, documentId, Math.max(0, offset), Math.max(1, Math.min(200, limit)));
    }

    public ChunkRepository.ChunkView chunk(UUID ownerId, UUID chunkId) {
        return chunks.findByIds(ownerId, List.of(chunkId)).stream().findFirst()
                .orElseThrow(() -> ApiException.notFound("Chunk"));
    }

    public Map<String, Object> ensureOwned(UUID ownerId, UUID documentId) {
        var d = documents.find(ownerId, documentId).orElseThrow(() -> ApiException.notFound("Documento"));
        return Map.of("id", d.id(), "status", d.status());
    }

    /** Ripulisce i file in staging mai confermati. */
    @Scheduled(fixedDelay = 3_600_000, initialDelay = 60_000)
    void cleanupStaged() {
        for (var d : documents.staleStaged(props.ingestion().stagedTtlHours())) {
            try {
                documents.delete(d.ownerId(), d.id());
                Files.deleteIfExists(Path.of(d.storagePath()));
                log.info("Documento in staging scaduto rimosso: {}", d.filename());
            } catch (IOException | RuntimeException e) {
                log.warn("Pulizia staging fallita per {}: {}", d.id(), e.getMessage());
            }
        }
    }

    private static String typeOf(String contentType) {
        if (contentType.contains("pdf")) {
            return "PDF";
        }
        if (contentType.contains("wordprocessingml")) {
            return "DOCX";
        }
        return "HTML";
    }

    private static String sanitize(String name) {
        String n = name == null ? "documento" : name.replace('\\', '/');
        n = n.substring(n.lastIndexOf('/') + 1).replaceAll("[\\p{Cntrl}]", "").strip();
        if (n.isEmpty()) {
            n = "documento";
        }
        return n.length() > 200 ? n.substring(n.length() - 200) : n;
    }

    private static String cut(String s, int max) {
        String t = s.strip();
        return t.length() <= max ? t : t.substring(0, max).strip() + "...";
    }

    /** Usato dai test e dalla stima: conteggio dei token di un testo. */
    static int tokens(String s) {
        return Tokens.count(s);
    }
}
