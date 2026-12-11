package it.embedding.vector;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import it.embedding.config.AppProperties;
import it.embedding.ingestion.ChunkRepository.ChunkVector;
import it.embedding.vector.QdrantApi.Point;
import org.springframework.stereotype.Component;

@Component
public class QdrantIndex implements VectorIndex {

    private final QdrantApi api;
    private final String collection;

    public QdrantIndex(QdrantApi api, AppProperties props) {
        this.api = api;
        this.collection = props.qdrant().collection();
    }

    public String collection() {
        return collection;
    }

    @Override
    public String name() {
        return "qdrant";
    }

    public void ensureReady() {
        api.ensureCollection(collection, 1536, List.of("ownerId", "documentId"));
    }

    @Override
    public void upsert(List<ChunkVector> chunks) {
        if (chunks.isEmpty()) {
            return;
        }
        ensureReady();
        for (int i = 0; i < chunks.size(); i += 200) {
            List<Point> batch = new ArrayList<>();
            for (ChunkVector c : chunks.subList(i, Math.min(chunks.size(), i + 200))) {
                batch.add(new Point(c.id().toString(), c.embedding(),
                        Map.of("ownerId", c.ownerId().toString(), "documentId", c.documentId().toString(),
                                "chunkIndex", c.chunkIndex())));
            }
            api.upsert(collection, batch);
        }
    }

    @Override
    public List<Scored> search(UUID ownerId, float[] query, int topK, Collection<UUID> documentIds) {
        List<Map<String, Object>> must = new ArrayList<>();
        must.add(QdrantApi.match("ownerId", ownerId.toString()));
        if (documentIds != null && !documentIds.isEmpty()) {
            must.add(QdrantApi.matchAny("documentId", documentIds.stream().map(UUID::toString).toList()));
        }
        return api.query(collection, query, topK, must, null).stream()
                .map(h -> new Scored(UUID.fromString(h.id()), h.score())).toList();
    }

    @Override
    public void deleteByDocument(UUID documentId) {
        if (api.collectionExists(collection)) {
            api.deleteByFilter(collection, List.of(QdrantApi.match("documentId", documentId.toString())));
        }
    }

    @Override
    public long count() {
        return api.collectionExists(collection) ? api.count(collection) : 0;
    }
}
