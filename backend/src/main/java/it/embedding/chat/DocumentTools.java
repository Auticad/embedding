package it.embedding.chat;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import it.embedding.document.DocumentRepository;
import it.embedding.ingestion.ChunkRepository;
import it.embedding.retrieval.RetrievalService;
import it.embedding.retrieval.RetrievalService.Hit;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Strumenti a disposizione del modello. Tutti di SOLA LETTURA e tutti limitati ai documenti dell'utente:
 * l'identita' arriva dal ToolContext (lato server) e non e' mai un parametro che il modello puo' scegliere.
 * Ogni chiamata e' registrata in tool_call_log.
 */
public class DocumentTools {

    private static final int MAX_QUERY = 500;
    private static final int SNIPPET = 900;

    private final RetrievalService retrieval;
    private final DocumentRepository documents;
    private final ChunkRepository chunks;
    private final JdbcClient jdbc;

    public DocumentTools(RetrievalService retrieval, DocumentRepository documents, ChunkRepository chunks, JdbcClient jdbc) {
        this.retrieval = retrieval;
        this.documents = documents;
        this.chunks = chunks;
        this.jdbc = jdbc;
    }

    @Tool(description = "Cerca nei documenti caricati i passaggi piu' pertinenti a un testo. Usalo per approfondire o per "
            + "cercare un argomento diverso da quello della domanda iniziale. Restituisce passaggi numerati da citare con [n].")
    public String searchDocuments(
            @ToolParam(description = "Testo da cercare, in italiano") String query,
            @ToolParam(description = "Quanti passaggi restituire, da 1 a 8", required = false) Integer topK,
            ToolContext ctx) {
        return run("searchDocuments", ctx, query, () -> {
            TurnContext turn = turn(ctx);
            int k = clamp(topK, 1, 8, 4);
            return format(turn, retrieval.search(turn.ownerId(), limit(query), k, null));
        });
    }

    @Tool(description = "Elenca i documenti caricati e pronti all'uso, con identificativo, nome, pagine e numero di chunk.")
    public String listDocuments(ToolContext ctx) {
        return run("listDocuments", ctx, "", () -> {
            var list = documents.listByOwner(turn(ctx).ownerId()).stream().filter(d -> "READY".equals(d.status())).toList();
            if (list.isEmpty()) {
                return "Nessun documento pronto.";
            }
            StringBuilder sb = new StringBuilder();
            for (var d : list) {
                sb.append("- ").append(d.id()).append(" | ").append(d.filename()).append(" | pagine: ")
                        .append(d.pageCount() == null ? "n/d" : d.pageCount()).append(" | chunk: ").append(d.chunkCount()).append('\n');
            }
            return sb.toString();
        });
    }

    @Tool(description = "Restituisce la struttura (titoli delle sezioni) di un documento e il suo primo passaggio. "
            + "Il documento si indica con l'identificativo o con parte del nome del file.")
    public String getDocumentOutline(
            @ToolParam(description = "Identificativo o parte del nome del file") String document, ToolContext ctx) {
        return run("getDocumentOutline", ctx, document, () -> {
            TurnContext turn = turn(ctx);
            var found = resolve(turn.ownerId(), document);
            if (found.error() != null) {
                return found.error();
            }
            var doc = found.doc();
            List<String> sections = jdbc.sql("""
                    SELECT section FROM document_chunk WHERE document_id = ? AND section IS NOT NULL
                    GROUP BY section ORDER BY min(chunk_index) LIMIT 40""").param(doc.id()).query(String.class).list();
            var first = chunks.listByDocument(turn.ownerId(), doc.id(), 0, 1);
            StringBuilder sb = new StringBuilder("Documento: " + doc.filename() + "\nSezioni:\n");
            sections.forEach(s -> sb.append("- ").append(s).append('\n'));
            if (!first.isEmpty()) {
                var c = first.get(0);
                int n = turn.register(new Hit(c.id(), c.documentId(), c.filename(), c.chunkIndex(), c.section(), c.page(),
                        c.content(), 0));
                sb.append("\nPrimo passaggio:\n[").append(n).append("] ").append(cut(c.content())).append('\n');
            }
            return sb.toString();
        });
    }

    @Tool(description = "Confronta due documenti su un argomento: restituisce i passaggi piu' pertinenti di ciascuno, "
            + "numerati, per poterli citare.")
    public String compareDocuments(
            @ToolParam(description = "Primo documento: identificativo o parte del nome") String documentA,
            @ToolParam(description = "Secondo documento: identificativo o parte del nome") String documentB,
            @ToolParam(description = "Argomento del confronto") String topic, ToolContext ctx) {
        return run("compareDocuments", ctx, documentA + " | " + documentB + " | " + topic, () -> {
            TurnContext turn = turn(ctx);
            var a = resolve(turn.ownerId(), documentA);
            if (a.error() != null) {
                return a.error();
            }
            var b = resolve(turn.ownerId(), documentB);
            if (b.error() != null) {
                return b.error();
            }
            String q = limit(topic);
            return "DOCUMENTO A: " + a.doc().filename() + "\n"
                    + format(turn, retrieval.search(turn.ownerId(), q, 3, List.of(a.doc().id())))
                    + "\nDOCUMENTO B: " + b.doc().filename() + "\n"
                    + format(turn, retrieval.search(turn.ownerId(), q, 3, List.of(b.doc().id())));
        });
    }

    // ---------------------------------------------------------------- supporto

    private record Resolved(DocumentRepository.Row doc, String error) {
    }

    private Resolved resolve(UUID owner, String ref) {
        String r = ref == null ? "" : ref.strip();
        if (r.isEmpty()) {
            return new Resolved(null, "Indica un documento (usa listDocuments per vedere l'elenco).");
        }
        try {
            Optional<DocumentRepository.Row> byId = documents.find(owner, UUID.fromString(r));
            if (byId.isPresent() && "READY".equals(byId.get().status())) {
                return new Resolved(byId.get(), null);
            }
        } catch (IllegalArgumentException ignored) {
            // non e' un UUID: si cerca per nome
        }
        String needle = r.toLowerCase();
        var matches = documents.listByOwner(owner).stream()
                .filter(d -> "READY".equals(d.status()) && d.filename().toLowerCase().contains(needle)).toList();
        if (matches.size() == 1) {
            return new Resolved(matches.get(0), null);
        }
        if (matches.isEmpty()) {
            return new Resolved(null, "Nessun documento corrisponde a \"" + r + "\".");
        }
        return new Resolved(null, "Piu' documenti corrispondono a \"" + r + "\": "
                + String.join("; ", matches.stream().map(DocumentRepository.Row::filename).toList()));
    }

    private String format(TurnContext turn, List<Hit> hits) {
        if (hits.isEmpty()) {
            return "Nessun passaggio trovato.\n";
        }
        StringBuilder sb = new StringBuilder();
        for (Hit h : hits) {
            int n = turn.register(h);
            sb.append('[').append(n).append("] (").append(h.filename())
                    .append(h.section() != null ? " - " + h.section() : "")
                    .append(h.page() != null ? " - p." + h.page() : "").append(")\n")
                    .append(cut(h.content())).append("\n\n");
        }
        return sb.toString();
    }

    private String run(String name, ToolContext ctx, String args, java.util.function.Supplier<String> body) {
        long t0 = System.currentTimeMillis();
        TurnContext turn = turn(ctx);
        turn.toolUsed(name);
        String result;
        try {
            result = body.get();
        } catch (RuntimeException e) {
            result = "Errore nello strumento: " + e.getMessage();
        }
        jdbc.sql("INSERT INTO tool_call_log (owner_id, tool, args, result_size, duration_ms) VALUES (?, ?, ?, ?, ?)")
                .params(turn.ownerId(), name, cutArgs(args), result.length(), System.currentTimeMillis() - t0).update();
        return result;
    }

    private static TurnContext turn(ToolContext ctx) {
        Object t = ctx.getContext().get("turn");
        if (!(t instanceof TurnContext tc)) {
            throw new IllegalStateException("Contesto del turno mancante");
        }
        return tc;
    }

    private static int clamp(Integer v, int min, int max, int def) {
        return v == null ? def : Math.max(min, Math.min(max, v));
    }

    private static String limit(String q) {
        String s = q == null ? "" : q.strip();
        return s.length() > MAX_QUERY ? s.substring(0, MAX_QUERY) : s;
    }

    private static String cut(String s) {
        return s.length() <= SNIPPET ? s : s.substring(0, SNIPPET) + "...";
    }

    private static String cutArgs(String s) {
        return s == null ? "" : (s.length() > 300 ? s.substring(0, 300) : s);
    }
}
