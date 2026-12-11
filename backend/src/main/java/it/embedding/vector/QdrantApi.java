package it.embedding.vector;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import it.embedding.config.AppProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/**
 * Client minimale per l'API REST di Qdrant (porta 6333). Per imparare Qdrant e' volutamente esplicito:
 * ogni metodo corrisponde a una chiamata documentata (collections, points, query).
 */
@Component
public class QdrantApi {

    private static final Logger log = LoggerFactory.getLogger(QdrantApi.class);
    private static final ParameterizedTypeReference<Map<String, Object>> MAP = new ParameterizedTypeReference<>() {
    };

    private final RestClient http;

    public QdrantApi(AppProperties props) {
        var factory = new JdkClientHttpRequestFactory(HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build());
        factory.setReadTimeout(Duration.ofSeconds(30));
        RestClient.Builder b = RestClient.builder().baseUrl(props.qdrant().baseUrl()).requestFactory(factory);
        String key = props.qdrant().apiKey();
        if (key != null && !key.isBlank()) {
            b.defaultHeader("api-key", key);
        }
        this.http = b.build();
    }

    public boolean available() {
        try {
            http.get().uri("/collections").retrieve().toBodilessEntity();
            return true;
        } catch (RuntimeException e) {
            log.debug("Qdrant non raggiungibile: {}", e.getMessage());
            return false;
        }
    }

    public boolean collectionExists(String name) {
        try {
            http.get().uri("/collections/{n}", name).retrieve().toBodilessEntity();
            return true;
        } catch (org.springframework.web.client.HttpClientErrorException.NotFound e) {
            return false;
        }
    }

    /** Crea la collezione (coseno, 1536 dimensioni) e gli indici sul payload usati dai filtri. */
    public void ensureCollection(String name, int dims, List<String> keywordIndexes) {
        if (!collectionExists(name)) {
            http.put().uri("/collections/{n}", name)
                    .body(Map.of("vectors", Map.of("size", dims, "distance", "Cosine")))
                    .retrieve().toBodilessEntity();
            for (String field : keywordIndexes) {
                http.put().uri("/collections/{n}/index?wait=true", name)
                        .body(Map.of("field_name", field, "field_schema", "keyword"))
                        .retrieve().toBodilessEntity();
            }
            log.info("Collezione Qdrant '{}' creata", name);
        }
    }

    public void dropCollection(String name) {
        try {
            http.delete().uri("/collections/{n}", name).retrieve().toBodilessEntity();
        } catch (org.springframework.web.client.HttpClientErrorException.NotFound ignored) {
            // gia' assente
        }
    }

    public record Point(String id, float[] vector, Map<String, Object> payload) {
    }

    public void upsert(String collection, List<Point> points) {
        List<Map<String, Object>> body = new ArrayList<>();
        for (Point p : points) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", p.id());
            m.put("vector", p.vector());
            m.put("payload", p.payload() == null ? Map.of() : p.payload());
            body.add(m);
        }
        http.put().uri("/collections/{n}/points?wait=true", collection).body(Map.of("points", body))
                .retrieve().toBodilessEntity();
    }

    public record Hit(String id, double score) {
    }

    /** Ricerca per vettore con filtro opzionale (lista di condizioni "must"). Il punteggio coseno e' una similarita'. */
    @SuppressWarnings("unchecked")
    public List<Hit> query(String collection, float[] vector, int limit, List<Map<String, Object>> must, Integer hnswEf) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("query", vector);
        body.put("limit", limit);
        body.put("with_payload", false);
        if (must != null && !must.isEmpty()) {
            body.put("filter", Map.of("must", must));
        }
        if (hnswEf != null) {
            body.put("params", Map.of("hnsw_ef", hnswEf));
        }
        Map<String, Object> res = http.post().uri("/collections/{n}/points/query", collection).body(body)
                .retrieve().body(MAP);
        Map<String, Object> result = (Map<String, Object>) res.get("result");
        List<Map<String, Object>> points = (List<Map<String, Object>>) result.get("points");
        List<Hit> out = new ArrayList<>();
        for (Map<String, Object> p : points) {
            out.add(new Hit(String.valueOf(p.get("id")), ((Number) p.get("score")).doubleValue()));
        }
        return out;
    }

    public void deleteByFilter(String collection, List<Map<String, Object>> must) {
        http.post().uri("/collections/{n}/points/delete?wait=true", collection)
                .body(Map.of("filter", Map.of("must", must))).retrieve().toBodilessEntity();
    }

    @SuppressWarnings("unchecked")
    public long count(String collection) {
        Map<String, Object> res = http.post().uri("/collections/{n}/points/count", collection)
                .body(Map.of("exact", true)).retrieve().body(MAP);
        return ((Number) ((Map<String, Object>) res.get("result")).get("count")).longValue();
    }

    public static Map<String, Object> match(String key, Object value) {
        return Map.of("key", key, "match", Map.of("value", value));
    }

    public static Map<String, Object> matchAny(String key, List<?> values) {
        return Map.of("key", key, "match", Map.of("any", values));
    }

    public static String id(UUID uuid) {
        return uuid.toString();
    }
}
