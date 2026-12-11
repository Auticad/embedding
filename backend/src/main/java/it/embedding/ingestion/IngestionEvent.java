package it.embedding.ingestion;

import java.util.LinkedHashMap;
import java.util.Map;

/** Evento di avanzamento inviato in tempo reale al frontend (SSE). */
public record IngestionEvent(String type, long ts, Map<String, Object> data) {

    public static IngestionEvent of(String type, Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i + 1 < kv.length; i += 2) {
            m.put(String.valueOf(kv[i]), kv[i + 1]);
        }
        return new IngestionEvent(type, System.currentTimeMillis(), m);
    }

    public boolean terminal() {
        return "done".equals(type) || "error".equals(type);
    }
}
