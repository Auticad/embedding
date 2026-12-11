package it.embedding.map;

import java.util.List;
import java.util.UUID;

public final class MapDtos {

    private MapDtos() {
    }

    /** Un punto della mappa: un chunk. x,y,z sono la posizione iniziale (PCA) normalizzata in [-1, 1]. */
    public record Node(UUID id, UUID documentId, int chunkIndex, String section, Integer page, String label,
                       double x, double y, double z, String color) {
    }

    /** Un collegamento tra due chunk: similarita' coseno reale (non la distanza 3D, che e' distorta). */
    public record Edge(UUID a, UUID b, double similarity) {
    }

    public record DocInfo(UUID id, String filename, String color, int chunks) {
    }

    public record MapData(List<Node> nodes, List<Edge> edges, List<DocInfo> documents, boolean truncated, int neighbours,
                          double explainedVariance, long computeMs) {
    }
}
