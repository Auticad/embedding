package it.embedding.chat;

import java.util.List;
import java.util.UUID;

public final class ChatDtos {

    private ChatDtos() {
    }

    public record ChatRequest(UUID sessionId, String message) {
    }

    /** Una fonte interna citata o consultata: rimanda al passaggio esatto (documento, sezione, pagina). */
    public record Source(int n, UUID chunkId, UUID documentId, String filename, String section, Integer page,
                         double score, String snippet, boolean cited) {
    }

    /**
     * Card di risposta. externalSources e' sempre vuoto: il progetto non usa fonti esterne per scelta
     * (il campo resta nel contratto per un'eventuale estensione futura).
     */
    public record Card(String title, String answer, boolean grounded, List<Source> internalSources,
                       List<Object> externalSources, List<String> tools) {
    }

    public record SessionSummary(UUID id, String title, String createdAt) {
    }

    public record MessageView(UUID id, String role, String content, Card card, String createdAt) {
    }
}
