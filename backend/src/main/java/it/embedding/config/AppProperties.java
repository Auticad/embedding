package it.embedding.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "app")
public record AppProperties(
        Ai ai,
        Storage storage,
        Ingestion ingestion,
        Retrieval retrieval,
        Pgvector pgvector,
        Qdrant qdrant,
        Bootstrap bootstrap,
        Security security,
        Map map) {

    public record Ai(String mode, String embeddingModel, int embeddingVersion, double embeddingPricePerMillionTokens) {
        public boolean fake() {
            return "fake".equalsIgnoreCase(mode);
        }
    }

    public record Storage(String path) {
    }

    public record Ingestion(int chunkTokens, int overlapTokens, int embedBatchSize, int stagedTtlHours) {
    }

    public record Retrieval(int topK, double minScore, int historyMessages) {
    }

    public record Pgvector(boolean iterativeScan, int efSearch) {
    }

    public record Qdrant(String baseUrl, String collection, String apiKey) {
    }

    public record Bootstrap(String adminUsername, String adminPassword, String userUsername, String userPassword) {
    }

    public record Security(int loginMaxAttempts, int loginWindowMinutes, int chatPerMinute, int uploadPerMinute) {
    }

    public record Map(int maxNodes) {
    }
}
