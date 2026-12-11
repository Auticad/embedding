package it.embedding.map;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.IntStream;

import it.embedding.common.Vectors;
import it.embedding.config.AppProperties;
import it.embedding.map.MapDtos.DocInfo;
import it.embedding.map.MapDtos.Edge;
import it.embedding.map.MapDtos.MapData;
import it.embedding.map.MapDtos.Node;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

/**
 * Mappa 3D dei chunk. Posizioni iniziali: PCA (3 componenti principali, iterazione di potenza senza matrici dense).
 * Collegamenti: k vicini piu' simili per similarita' coseno, calcolati in modo ESATTO e solo tra i chunk
 * dell'utente (nessuna fuga di dati tra utenti, nessuna approssimazione dell'indice).
 * Il frontend rifinisce il layout con una simulazione a forze usando gli stessi collegamenti.
 */
@Service
public class MapService {

    private record Cached(String signature, MapData data) {
    }

    private final JdbcClient jdbc;
    private final int maxNodes;
    private final Map<String, Cached> cache = new ConcurrentHashMap<>();

    public MapService(JdbcClient jdbc, AppProperties props) {
        this.jdbc = jdbc;
        this.maxNodes = props.map().maxNodes();
    }

    record Row(UUID id, UUID documentId, String filename, int idx, String section, Integer page, String label, float[] v) {
    }

    public MapData build(UUID ownerId, int k) {
        int neighbours = Math.max(1, Math.min(10, k));
        String signature = jdbc.sql("SELECT count(*) || ':' || coalesce(max(created_at)::text, '') FROM document_chunk WHERE owner_id = ?")
                .param(ownerId).query(String.class).single() + ":" + maxNodes;
        String key = ownerId + ":" + neighbours;
        Cached c = cache.get(key);
        if (c != null && c.signature().equals(signature)) {
            return c.data();
        }
        MapData data = compute(ownerId, neighbours);
        cache.put(key, new Cached(signature, data));
        return data;
    }

    /** Chunk dell'utente con colori per documento (angolo aureo) e tono per chunk; condiviso con la mappa semantica. */
    record Prepared(List<Row> rows, boolean truncated, List<DocInfo> docs, List<String> colors) {
    }

    Prepared prepare(UUID ownerId) {
        List<Row> rows = new ArrayList<>(jdbc.sql("""
                SELECT c.id, c.document_id, d.filename, c.chunk_index, c.section, c.page,
                       left(regexp_replace(c.content, '\\s+', ' ', 'g'), 140), c.embedding::text
                FROM document_chunk c JOIN document d ON d.id = c.document_id
                WHERE c.owner_id = ? ORDER BY d.created_at, c.document_id, c.chunk_index LIMIT ?""")
                .params(ownerId, maxNodes + 1)
                .query((rs, n) -> new Row(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getString(3), rs.getInt(4),
                        rs.getString(5), (Integer) rs.getObject(6), rs.getString(7), Vectors.normalize(Vectors.parse(rs.getString(8)))))
                .list());
        boolean truncated = rows.size() > maxNodes;
        if (truncated) {
            rows = rows.subList(0, maxNodes);
        }
        Map<UUID, int[]> perDoc = new LinkedHashMap<>();
        Map<UUID, String> filenames = new HashMap<>();
        for (Row r : rows) {
            perDoc.computeIfAbsent(r.documentId(), d -> new int[]{perDoc.size(), 0})[1]++;
            filenames.put(r.documentId(), r.filename());
        }
        List<DocInfo> docs = new ArrayList<>();
        for (var e : perDoc.entrySet()) {
            docs.add(new DocInfo(e.getKey(), filenames.get(e.getKey()), hsl(e.getValue()[0] * 137.508 % 360, 0.65, 0.5), e.getValue()[1]));
        }
        List<String> colors = new ArrayList<>(rows.size());
        for (Row r : rows) {
            int[] info = perDoc.get(r.documentId());
            double tone = info[1] <= 1 ? 0.5 : (double) r.idx() / (info[1] - 1);
            colors.add(hsl(info[0] * 137.508 % 360, 0.65, 0.36 + 0.34 * tone));
        }
        return new Prepared(rows, truncated, docs, colors);
    }

    private MapData compute(UUID ownerId, int k) {
        long t0 = System.currentTimeMillis();
        Prepared prep = prepare(ownerId);
        List<Row> rows = prep.rows();
        boolean truncated = prep.truncated();
        int n = rows.size();
        if (n == 0) {
            return new MapData(List.of(), List.of(), List.of(), false, k, 0, System.currentTimeMillis() - t0);
        }
        List<DocInfo> docs = prep.docs();

        double[][] pos = new double[n][3];
        double explained = pca(rows, pos);

        List<Node> nodes = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            Row r = rows.get(i);
            nodes.add(new Node(r.id(), r.documentId(), r.idx(), r.section(), r.page(), r.label(),
                    round(pos[i][0]), round(pos[i][1]), round(pos[i][2]), prep.colors().get(i)));
        }

        List<Edge> edges = knnEdges(rows, k);
        return new MapData(nodes, edges, docs, truncated, k, explained, System.currentTimeMillis() - t0);
    }

    /** Similarita' coseno esatta (vettori gia' normalizzati): per ogni nodo i k piu' simili, archi deduplicati. */
    private static List<Edge> knnEdges(List<Row> rows, int k) {
        int n = rows.size();
        int kk = Math.min(k, n - 1);
        if (kk <= 0) {
            return List.of();
        }
        int[][] best = new int[n][];
        double[][] bestSim = new double[n][];
        IntStream.range(0, n).parallel().forEach(i -> {
            float[] a = rows.get(i).v();
            // heap semplice di dimensione kk mantenuto ordinato (kk <= 10)
            int[] idx = new int[kk];
            double[] sim = new double[kk];
            java.util.Arrays.fill(idx, -1);
            java.util.Arrays.fill(sim, -2);
            for (int j = 0; j < n; j++) {
                if (j == i) {
                    continue;
                }
                double s = Vectors.dot(a, rows.get(j).v());
                if (s > sim[kk - 1]) {
                    int p = kk - 1;
                    while (p > 0 && sim[p - 1] < s) {
                        sim[p] = sim[p - 1];
                        idx[p] = idx[p - 1];
                        p--;
                    }
                    sim[p] = s;
                    idx[p] = j;
                }
            }
            best[i] = idx;
            bestSim[i] = sim;
        });
        Map<Long, Edge> unique = new LinkedHashMap<>();
        for (int i = 0; i < n; i++) {
            for (int p = 0; p < kk; p++) {
                int j = best[i][p];
                if (j < 0) {
                    continue;
                }
                long key = (long) Math.min(i, j) * n + Math.max(i, j);
                unique.putIfAbsent(key, new Edge(rows.get(Math.min(i, j)).id(), rows.get(Math.max(i, j)).id(), round(bestSim[i][p])));
            }
        }
        List<Edge> out = new ArrayList<>(unique.values());
        out.sort(Comparator.comparingDouble(Edge::similarity).reversed());
        return out;
    }

    /** PCA con iterazione di potenza e deflazione. Scrive in pos le 3 coordinate normalizzate; restituisce la varianza spiegata. */
    private static double pca(List<Row> rows, double[][] pos) {
        int n = rows.size();
        int d = rows.get(0).v().length;
        double[] mean = new double[d];
        for (Row r : rows) {
            float[] v = r.v();
            for (int j = 0; j < d; j++) {
                mean[j] += v[j];
            }
        }
        for (int j = 0; j < d; j++) {
            mean[j] /= n;
        }
        double[] total = new double[1];
        for (Row r : rows) {
            float[] v = r.v();
            for (int j = 0; j < d; j++) {
                double x = v[j] - mean[j];
                total[0] += x * x;
            }
        }
        double[][] comps = new double[3][];
        double[] eig = new double[3];
        Random rnd = new Random(42);
        for (int c = 0; c < 3; c++) {
            double[] w = new double[d];
            for (int j = 0; j < d; j++) {
                w[j] = rnd.nextGaussian();
            }
            normalize(w);
            double lambda = 0;
            for (int it = 0; it < 60; it++) {
                double[] t = new double[n];
                final double[] wf = w;
                IntStream.range(0, n).parallel().forEach(i -> {
                    float[] v = rows.get(i).v();
                    double s = 0;
                    for (int j = 0; j < d; j++) {
                        s += (v[j] - mean[j]) * wf[j];
                    }
                    t[i] = s;
                });
                double[] next = new double[d];
                for (int i = 0; i < n; i++) {
                    float[] v = rows.get(i).v();
                    double ti = t[i];
                    for (int j = 0; j < d; j++) {
                        next[j] += (v[j] - mean[j]) * ti;
                    }
                }
                for (int p = 0; p < c; p++) {
                    double dot = 0;
                    for (int j = 0; j < d; j++) {
                        dot += next[j] * comps[p][j];
                    }
                    for (int j = 0; j < d; j++) {
                        next[j] -= dot * comps[p][j];
                    }
                }
                double nn = normalize(next);
                double diff = 0;
                for (int j = 0; j < d; j++) {
                    diff += Math.abs(next[j] - w[j]);
                }
                w = next;
                lambda = nn;
                if (diff < 1e-6) {
                    break;
                }
            }
            comps[c] = w;
            eig[c] = lambda;
        }
        double max = 1e-12;
        for (int i = 0; i < n; i++) {
            float[] v = rows.get(i).v();
            for (int c = 0; c < 3; c++) {
                double s = 0;
                for (int j = 0; j < d; j++) {
                    s += (v[j] - mean[j]) * comps[c][j];
                }
                pos[i][c] = s;
                max = Math.max(max, Math.abs(s));
            }
        }
        for (double[] p : pos) {
            for (int c = 0; c < 3; c++) {
                p[c] /= max;
            }
        }
        return total[0] == 0 ? 0 : (eig[0] + eig[1] + eig[2]) / total[0];
    }

    private static double normalize(double[] v) {
        double s = 0;
        for (double x : v) {
            s += x * x;
        }
        s = Math.sqrt(s);
        if (s > 0) {
            for (int i = 0; i < v.length; i++) {
                v[i] /= s;
            }
        }
        return s;
    }

    private static double round(double v) {
        return Math.round(v * 10000.0) / 10000.0;
    }

    static String hsl(double h, double s, double l) {
        double c = (1 - Math.abs(2 * l - 1)) * s;
        double x = c * (1 - Math.abs((h / 60) % 2 - 1));
        double m = l - c / 2;
        double r, g, b;
        int sector = (int) (h / 60) % 6;
        switch (sector) {
            case 0 -> { r = c; g = x; b = 0; }
            case 1 -> { r = x; g = c; b = 0; }
            case 2 -> { r = 0; g = c; b = x; }
            case 3 -> { r = 0; g = x; b = c; }
            case 4 -> { r = x; g = 0; b = c; }
            default -> { r = c; g = 0; b = x; }
        }
        return String.format("#%02x%02x%02x", Math.round((r + m) * 255), Math.round((g + m) * 255), Math.round((b + m) * 255));
    }
}
