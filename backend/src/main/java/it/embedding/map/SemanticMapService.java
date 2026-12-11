package it.embedding.map;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import it.embedding.ai.EmbeddingService;
import it.embedding.common.ApiException;
import it.embedding.common.Vectors;
import it.embedding.map.MapDtos.Node;
import it.embedding.map.MapService.Prepared;
import it.embedding.map.MapService.Row;
import it.embedding.map.SemanticMapDtos.AxisInfo;
import it.embedding.map.SemanticMapDtos.AxisSpec;
import it.embedding.map.SemanticMapDtos.SemanticMapData;
import org.springframework.stereotype.Service;

/**
 * Mappa "per significato" (sperimentale). Ogni asse e' definito da due poli in testo libero: se p e n sono i vettori dei poli
 * (normalizzati), la direzione e' d = (p - n)/|p - n| e la coordinata di un chunk v e' dot(v - (p + n)/2, d).
 * Quindi: 0 = a meta' tra i due poli, positivo = verso il polo positivo. Non c'e' PCA ne' simulazione a forze:
 * la posizione di un punto e' interamente determinata dai tre assi scelti.
 */
@Service
public class SemanticMapService {

    private static final int MAX_POLE_CHARS = 200;

    private final MapService maps;
    private final EmbeddingService embeddings;

    public SemanticMapService(MapService maps, EmbeddingService embeddings) {
        this.maps = maps;
        this.embeddings = embeddings;
    }

    public SemanticMapData build(UUID ownerId, List<AxisSpec> axes) {
        long t0 = System.currentTimeMillis();
        if (axes == null || axes.isEmpty() || axes.size() > 3) {
            throw ApiException.badRequest("Servono da 1 a 3 assi");
        }
        List<String> texts = new ArrayList<>();
        for (int a = 0; a < axes.size(); a++) {
            AxisSpec s = axes.get(a);
            String neg = clean(s == null ? null : s.negative());
            String pos = clean(s == null ? null : s.positive());
            if (neg.isEmpty() || pos.isEmpty()) {
                throw ApiException.badRequest("Asse " + (a + 1) + ": servono entrambi i poli");
            }
            if (neg.equalsIgnoreCase(pos)) {
                throw ApiException.badRequest("Asse " + (a + 1) + ": i due poli sono uguali");
            }
            texts.add(neg);
            texts.add(pos);
        }
        Prepared prep = maps.prepare(ownerId);
        List<Row> rows = prep.rows();
        int n = rows.size();
        if (n == 0) {
            return new SemanticMapData(List.of(), List.of(), List.of(), List.of(), List.of(), false, embeddings.modelName(),
                    System.currentTimeMillis() - t0);
        }

        List<float[]> poles = embeddings.embedBatch(ownerId, texts).stream().map(Vectors::normalize).toList();
        int dim = rows.get(0).v().length;
        int na = axes.size();

        double[][] dir = new double[na][dim];
        double[] offset = new double[na];
        double[] poleSim = new double[na];
        for (int a = 0; a < na; a++) {
            float[] neg = poles.get(2 * a);
            float[] pos = poles.get(2 * a + 1);
            double norm = 0;
            for (int j = 0; j < dim; j++) {
                dir[a][j] = pos[j] - neg[j];
                norm += dir[a][j] * dir[a][j];
            }
            norm = Math.sqrt(norm);
            if (norm < 1e-9) {
                throw ApiException.badRequest("Asse " + (a + 1) + ": per il modello i due poli coincidono, scegli testi piu' diversi");
            }
            double mid = 0;
            for (int j = 0; j < dim; j++) {
                dir[a][j] /= norm;
                mid += 0.5 * (pos[j] + neg[j]) * dir[a][j];
            }
            offset[a] = mid;
            poleSim[a] = Vectors.dot(neg, pos);
        }

        // proiezioni grezze
        double[][] raw = new double[na][n];
        for (int i = 0; i < n; i++) {
            float[] v = rows.get(i).v();
            for (int a = 0; a < na; a++) {
                double s = 0;
                for (int j = 0; j < dim; j++) {
                    s += v[j] * dir[a][j];
                }
                raw[a][i] = s - offset[a];
            }
        }

        // varianza totale dei chunk (attorno alla media) e quota spiegata da ciascun asse
        double[] mean = new double[dim];
        for (Row r : rows) {
            float[] v = r.v();
            for (int j = 0; j < dim; j++) {
                mean[j] += v[j];
            }
        }
        double total = 0;
        for (int j = 0; j < dim; j++) {
            mean[j] /= n;
        }
        for (Row r : rows) {
            float[] v = r.v();
            for (int j = 0; j < dim; j++) {
                double x = v[j] - mean[j];
                total += x * x;
            }
        }
        total /= n;

        List<AxisInfo> infos = new ArrayList<>();
        double[] scale = new double[na];
        for (int a = 0; a < na; a++) {
            double m = Arrays.stream(raw[a]).average().orElse(0);
            double var = Arrays.stream(raw[a]).map(x -> (x - m) * (x - m)).sum() / n;
            double[] abs = Arrays.stream(raw[a]).map(Math::abs).sorted().toArray();
            // scala robusta: 98o percentile del valore assoluto, cosi' pochi valori estremi non schiacciano il resto
            scale[a] = Math.max(1e-9, abs[Math.min(n - 1, (int) Math.floor(0.98 * (n - 1)))]);
            infos.add(new AxisInfo(clean(axes.get(a).negative()), clean(axes.get(a).positive()), total == 0 ? 0 : var / total,
                    poleSim[a], scale[a], Arrays.stream(raw[a]).min().orElse(0), Arrays.stream(raw[a]).max().orElse(0)));
        }

        List<Double> cosines = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        String[] names = {"X", "Y", "Z"};
        for (int a = 0; a < na; a++) {
            for (int b = a + 1; b < na; b++) {
                double c = 0;
                for (int j = 0; j < dim; j++) {
                    c += dir[a][j] * dir[b][j];
                }
                cosines.add(round(c));
                if (Math.abs(c) > 0.5) {
                    warnings.add(String.format(Locale.ITALIAN, "Gli assi %s e %s sono correlati (coseno %.2f): mostrano in gran parte la stessa informazione.",
                            names[a], names[b], c));
                }
            }
            if (poleSim[a] > 0.85) {
                warnings.add(String.format(Locale.ITALIAN, "Asse %s: i due poli sono molto simili per il modello (coseno %.2f), l'asse e' debole.",
                        names[a], poleSim[a]));
            }
        }

        List<Node> nodes = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            Row r = rows.get(i);
            double[] c = new double[3];
            for (int a = 0; a < na; a++) {
                c[a] = Math.max(-1, Math.min(1, raw[a][i] / scale[a]));
            }
            nodes.add(new Node(r.id(), r.documentId(), r.idx(), r.section(), r.page(), r.label(),
                    round(c[0]), round(c[1]), round(c[2]), prep.colors().get(i)));
        }
        return new SemanticMapData(nodes, prep.docs(), infos, cosines, warnings, prep.truncated(), embeddings.modelName(),
                System.currentTimeMillis() - t0);
    }

    private static String clean(String s) {
        if (s == null) {
            return "";
        }
        String t = s.strip().replaceAll("\\s+", " ");
        return t.length() > MAX_POLE_CHARS ? t.substring(0, MAX_POLE_CHARS) : t;
    }

    private static double round(double v) {
        return Math.round(v * 10000.0) / 10000.0;
    }
}
