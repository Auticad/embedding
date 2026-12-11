package it.embedding.retrieval;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import it.embedding.ai.EmbeddingService;
import it.embedding.ingestion.ChunkRepository;
import it.embedding.ingestion.ChunkRepository.ChunkView;
import it.embedding.vector.VectorIndex;
import it.embedding.vector.VectorRouter;
import org.springframework.stereotype.Service;

@Service
public class RetrievalService {

    public record Hit(UUID chunkId, UUID documentId, String filename, int chunkIndex, String section, Integer page,
                      String content, double score) {
    }

    private final EmbeddingService embeddings;
    private final VectorRouter router;
    private final ChunkRepository chunks;

    public RetrievalService(EmbeddingService embeddings, VectorRouter router, ChunkRepository chunks) {
        this.embeddings = embeddings;
        this.router = router;
        this.chunks = chunks;
    }

    public List<Hit> search(UUID ownerId, String query, int topK, Collection<UUID> documentIds) {
        float[] q = embeddings.embedQuery(ownerId, query);
        return searchByVector(ownerId, q, topK, documentIds, router.active());
    }

    /** Il filtro per proprietario e' applicato dentro l'indice E ripetuto quando si rileggono i chunk dal database. */
    public List<Hit> searchByVector(UUID ownerId, float[] q, int topK, Collection<UUID> documentIds, VectorIndex index) {
        List<VectorIndex.Scored> scored = index.search(ownerId, q, topK, documentIds);
        Map<UUID, ChunkView> byId = chunks.findByIds(ownerId, scored.stream().map(VectorIndex.Scored::chunkId).toList())
                .stream().collect(Collectors.toMap(ChunkView::id, Function.identity()));
        List<Hit> out = new ArrayList<>();
        for (var s : scored) {
            ChunkView c = byId.get(s.chunkId());
            if (c != null) {
                out.add(new Hit(c.id(), c.documentId(), c.filename(), c.chunkIndex(), c.section(), c.page(), c.content(), s.score()));
            }
        }
        return out;
    }
}
