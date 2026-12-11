package it.embedding.map;

import java.util.List;

import it.embedding.map.MapDtos.DocInfo;
import it.embedding.map.MapDtos.Node;

public final class SemanticMapDtos {

    private SemanticMapDtos() {
    }

    /** Un asse definito da due poli in linguaggio naturale. */
    public record AxisSpec(String negative, String positive) {
    }

    public record Request(List<AxisSpec> axes) {
    }

    /**
     * Informazioni di un asse. explainedVariance: quota della varianza totale dei chunk che cade lungo l'asse.
     * poleSimilarity: coseno tra i due poli (vicino a 1 = poli quasi uguali per il modello, asse debole).
     * scale: valore grezzo (proiezione) che corrisponde al bordo della mappa. min/max: valori grezzi osservati.
     */
    public record AxisInfo(String negative, String positive, double explainedVariance, double poleSimilarity,
                           double scale, double min, double max) {
    }

    public record SemanticMapData(List<Node> nodes, List<DocInfo> documents, List<AxisInfo> axes, List<Double> axisCosines,
                                  List<String> warnings, boolean truncated, String embeddingModel, long computeMs) {
    }
}
