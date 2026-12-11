package it.embedding.bench;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.IntFunction;
import java.util.stream.IntStream;

import it.embedding.bench.BenchmarkDtos.Concurrent;
import it.embedding.bench.BenchmarkDtos.EngineResult;
import it.embedding.bench.BenchmarkDtos.Job;
import it.embedding.bench.BenchmarkDtos.Latency;
import it.embedding.bench.BenchmarkDtos.Point;
import it.embedding.bench.BenchmarkDtos.Request;
import it.embedding.bench.BenchmarkDtos.Result;
import it.embedding.common.ApiException;
import it.embedding.common.Vectors;
import it.embedding.config.AppProperties;
import it.embedding.vector.QdrantApi;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

/**
 * Benchmark pgvector (HNSW) contro Qdrant. Regole di equita': stesso corpus, stessi vettori, stesse query, stesso top-k;
 * il recall e' misurato contro la ricerca ESATTA (prodotto scalare in memoria su vettori normalizzati);
 * la latenza e' misurata lato applicazione (include rete locale e serializzazione, come in un uso reale).
 * Un solo benchmark alla volta, in un thread dedicato; l'ultimo risultato e' salvato in app_setting.
 */
@Service
public class BenchmarkService {

    private static final Logger log = LoggerFactory.getLogger(BenchmarkService.class);
    private static final int DIMS = 1536;
    private static final String BENCH_COLLECTION = "bench";
    private static final String LAST_KEY = "bench.last";

    private final JdbcClient jdbc;
    private final JdbcTemplate jdbcTemplate;
    private final TransactionTemplate tx;
    private final QdrantApi qdrant;
    private final AppProperties props;
    private final JsonMapper json;
    private final ExecutorService runner = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "benchmark");
        t.setDaemon(true);
        return t;
    });
    private final AtomicReference<Job> current = new AtomicReference<>();

    public BenchmarkService(JdbcClient jdbc, JdbcTemplate jdbcTemplate, TransactionTemplate tx, QdrantApi qdrant,
                            AppProperties props, JsonMapper json) {
        this.jdbc = jdbc;
        this.jdbcTemplate = jdbcTemplate;
        this.tx = tx;
        this.qdrant = qdrant;
        this.props = props;
        this.json = json;
    }

    public synchronized Job start(UUID ownerId, Request req) {
        Job running = current.get();
        if (running != null && "RUNNING".equals(running.status())) {
            throw ApiException.conflict("Un benchmark e' gia' in corso");
        }
        Request r = normalize(req);
        Job job = new Job(UUID.randomUUID().toString(), "RUNNING", 0, "Avvio", r, null, null, Instant.now().toString(), null);
        current.set(job);
        runner.submit(() -> execute(job, ownerId));
        return job;
    }

    public Job latest() {
        Job j = current.get();
        if (j != null) {
            return j;
        }
        String saved = jdbc.sql("SELECT value FROM app_setting WHERE key = ?").param(LAST_KEY).query(String.class).optional().orElse(null);
        return saved == null ? null : json.readValue(saved, Job.class);
    }

    private Request normalize(Request r) {
        String dataset = r == null || r.dataset() == null ? "synthetic" : r.dataset();
        if (!List.of("synthetic", "real").contains(dataset)) {
            throw ApiException.badRequest("dataset deve essere 'synthetic' o 'real'");
        }
        int size = clamp(r == null ? null : r.size(), 500, 20000, 5000);
        int queries = clamp(r == null ? null : r.queries(), 10, 500, 100);
        int k = clamp(r == null ? null : r.k(), 1, 50, 10);
        int conc = clamp(r == null ? null : r.concurrency(), 1, 8, 4);
        List<Integer> sweep = r == null || r.efSweep() == null || r.efSweep().isEmpty() ? List.of(20, 40, 80, 160, 320)
                : r.efSweep().stream().map(v -> clamp(v, 10, 1000, 80)).distinct().sorted().limit(8).toList();
        return new Request(dataset, size, queries, k, conc, sweep);
    }

    private static int clamp(Integer v, int min, int max, int def) {
        return v == null ? def : Math.max(min, Math.min(max, v));
    }

    private void progress(Job job, int percent, String message) {
        Job cur = current.get();
        if (cur != null && cur.id().equals(job.id())) {
            current.set(new Job(cur.id(), "RUNNING", percent, message, cur.request(), null, null, cur.startedAt(), null));
        }
    }

    private void execute(Job job, UUID ownerId) {
        try {
            Result result = "real".equals(job.request().dataset()) ? runReal(job, ownerId) : runSynthetic(job);
            Job done = new Job(job.id(), "DONE", 100, "Completato", job.request(), result, null, job.startedAt(), Instant.now().toString());
            current.set(done);
            persist(done);
        } catch (Exception e) {
            log.error("Benchmark fallito", e);
            Job failed = new Job(job.id(), "FAILED", 100, "Errore", job.request(), null,
                    e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage(), job.startedAt(), Instant.now().toString());
            current.set(failed);
        }
    }

    private void persist(Job job) {
        jdbc.sql("INSERT INTO app_setting (key, value) VALUES (?, ?) ON CONFLICT (key) DO UPDATE SET value = EXCLUDED.value")
                .params(LAST_KEY, json.writeValueAsString(job)).update();
    }

    // ------------------------------------------------------------------ dati sintetici

    private Result runSynthetic(Job job) {
        Request r = job.request();
        int n = r.size();
        Random rnd = new Random(7);
        progress(job, 2, "Genero " + n + " vettori sintetici");
        int clusters = Math.max(10, n / 200);
        float[][] centers = new float[clusters][];
        for (int c = 0; c < clusters; c++) {
            centers[c] = gaussian(rnd, 1.0);
        }
        float[][] data = new float[n][];
        for (int i = 0; i < n; i++) {
            data[i] = noisy(centers[rnd.nextInt(clusters)], rnd, 0.8);
        }
        float[][] queries = new float[r.queries()][];
        for (int i = 0; i < queries.length; i++) {
            queries[i] = noisy(data[rnd.nextInt(n)], rnd, 0.3);
        }

        progress(job, 10, "Carico pgvector e costruisco l'indice HNSW");
        long pgBuild = loadBenchPg(data);
        List<EngineResult> engines = new ArrayList<>();

        int[][] truth = exactTruth(data, queries, r.k(), null, job);
        long exactNs = lastExactNs;

        IntFunction<Integer> noSelf = i -> null;
        engines.add(measure(job, "pgvector (HNSW)", pgBuild, r, queries, truth, noSelf,
                (q, ef) -> pgSearchBench(q, r.k(), ef), 35, 60, null));

        if (qdrant.available()) {
            progress(job, 62, "Carico Qdrant");
            long t0 = System.nanoTime();
            loadBenchQdrant(data);
            long qBuild = (System.nanoTime() - t0) / 1_000_000;
            engines.add(measure(job, "Qdrant (HNSW)", qBuild, r, queries, truth, noSelf,
                    (q, ef) -> qdrantSearch(BENCH_COLLECTION, q, r.k(), ef, null), 65, 95, null));
            qdrant.dropCollection(BENCH_COLLECTION);
        } else {
            engines.add(new EngineResult("Qdrant (HNSW)", false, "Qdrant non raggiungibile: avvia il container (docker compose up -d qdrant)",
                    null, List.of(), null));
        }
        return new Result("synthetic", n, DIMS, queries.length, r.k(), exactNs / 1_000_000 == 0 ? 0 : exactNs / 1_000_000, engines,
                "Vettori sintetici clusterizzati (" + clusters + " cluster), query = punti del dataset con rumore. "
                        + "Il recall e' relativo alla ricerca esatta. La latenza include la rete locale e il client HTTP/JDBC.");
    }

    private long loadBenchPg(float[][] data) {
        long t0 = System.nanoTime();
        jdbc.sql("DROP INDEX IF EXISTS bench_vector_hnsw").update();
        jdbc.sql("TRUNCATE bench_vector RESTART IDENTITY").update();
        List<Integer> indexes = IntStream.range(0, data.length).boxed().toList();
        jdbcTemplate.batchUpdate("INSERT INTO bench_vector (id, embedding) VALUES (?, ?::vector)", indexes, 200, (ps, i) -> {
            ps.setLong(1, i + 1L);
            ps.setString(2, Vectors.toLiteral(data[i]));
        });
        jdbc.sql("SELECT setval(pg_get_serial_sequence('bench_vector', 'id'), (SELECT max(id) FROM bench_vector))").query().singleValue();
        jdbc.sql("CREATE INDEX bench_vector_hnsw ON bench_vector USING hnsw (embedding vector_cosine_ops) WITH (m = 16, ef_construction = 64)").update();
        jdbc.sql("ANALYZE bench_vector").update();
        return (System.nanoTime() - t0) / 1_000_000;
    }

    private void loadBenchQdrant(float[][] data) {
        qdrant.dropCollection(BENCH_COLLECTION);
        qdrant.ensureCollection(BENCH_COLLECTION, DIMS, List.of());
        List<QdrantApi.Point> batch = new ArrayList<>();
        for (int i = 0; i < data.length; i++) {
            batch.add(new QdrantApi.Point(new UUID(0, i + 1L).toString(), data[i], null));
            if (batch.size() == 200) {
                qdrant.upsert(BENCH_COLLECTION, batch);
                batch.clear();
            }
        }
        if (!batch.isEmpty()) {
            qdrant.upsert(BENCH_COLLECTION, batch);
        }
    }

    // ------------------------------------------------------------------ dati reali

    private Result runReal(Job job, UUID ownerId) {
        Request r = job.request();
        progress(job, 3, "Leggo i chunk reali");
        List<UUID> ids = new ArrayList<>();
        List<float[]> vecs = new ArrayList<>();
        jdbc.sql("SELECT id, embedding::text FROM document_chunk WHERE owner_id = ? ORDER BY id LIMIT 20000").param(ownerId)
                .query((rs, i) -> {
                    ids.add(rs.getObject(1, UUID.class));
                    vecs.add(Vectors.normalize(Vectors.parse(rs.getString(2))));
                    return null;
                }).list();
        int n = vecs.size();
        if (n < 20) {
            throw ApiException.badRequest("Servono almeno 20 chunk caricati per un benchmark sui dati reali (ne hai " + n + ")");
        }
        float[][] data = vecs.toArray(new float[0][]);
        realIndexMap.clear();
        for (int i = 0; i < ids.size(); i++) {
            realIndexMap.put(ids.get(i), i);
        }
        Random rnd = new Random(11);
        int q = Math.min(r.queries(), n);
        int[] picks = rnd.ints(0, n).distinct().limit(q).toArray();
        float[][] queries = new float[q][];
        for (int i = 0; i < q; i++) {
            queries[i] = data[picks[i]];
        }
        int[][] truth = exactTruth(data, queries, r.k(), picks, job);
        long exactNs = lastExactNs;
        List<EngineResult> engines = new ArrayList<>();
        IntFunction<Integer> self = i -> picks[i];

        engines.add(measure(job, "pgvector (HNSW, filtro owner)", null, r, queries, truth, self,
                (qv, ef) -> pgSearchReal(ownerId, qv, r.k() + 1, ef, ids), 35, 60, ids));
        boolean hasCollection = qdrant.available() && qdrant.collectionExists(props.qdrant().collection());
        if (hasCollection) {
            engines.add(measure(job, "Qdrant (HNSW, filtro owner)", null, r, queries, truth, self,
                    (qv, ef) -> qdrantSearch(props.qdrant().collection(), qv, r.k() + 1, ef, ownerId), 65, 95, ids));
        } else {
            engines.add(new EngineResult("Qdrant (HNSW, filtro owner)", false,
                    "Collezione non disponibile: avvia Qdrant, attiva la doppia scrittura e ricostruisci l'indice dalla pagina Admin",
                    null, List.of(), null));
        }
        return new Result("real", n, DIMS, q, r.k(), exactNs / 1_000_000, engines,
                "Chunk reali dell'utente; ogni query e' un chunk del corpus (escluso se stesso dai risultati). "
                        + "Con un corpus piccolo l'HNSW e' quasi sempre esatto: le differenze emergono con il dataset sintetico grande.");
    }

    // ------------------------------------------------------------------ misure

    private interface Searcher {
        /** Restituisce gli indici (0-based, nel dataset) dei risultati in ordine. */
        int[] search(float[] q, int ef);
    }

    private EngineResult measure(Job job, String name, Long buildMs, Request r, float[][] queries, int[][] truth,
                                 IntFunction<Integer> selfOf, Searcher searcher, int from, int to, List<UUID> realIds) {
        List<Point> sweep = new ArrayList<>();
        int steps = r.efSweep().size() + 1;
        int step = 0;
        for (int ef : r.efSweep()) {
            progress(job, from + (to - from) * step++ / steps, name + ": ef=" + ef);
            warmup(queries, searcher, ef);
            long[] lat = new long[queries.length];
            double recall = 0;
            for (int i = 0; i < queries.length; i++) {
                long t0 = System.nanoTime();
                int[] got = searcher.search(queries[i], ef);
                lat[i] = System.nanoTime() - t0;
                recall += recallAt(got, truth[i], r.k(), selfOf.apply(i));
            }
            sweep.add(new Point(ef, round(recall / queries.length), latency(lat)));
        }
        progress(job, from + (to - from) * step / steps, name + ": concorrenza");
        int ef = r.efSweep().contains(80) ? 80 : r.efSweep().get(r.efSweep().size() / 2);
        Concurrent conc = concurrent(r.concurrency(), queries, searcher, ef);
        return new EngineResult(name, true, "ef del test di concorrenza: " + ef, buildMs, sweep, conc);
    }

    private void warmup(float[][] queries, Searcher s, int ef) {
        for (int i = 0; i < Math.min(5, queries.length); i++) {
            s.search(queries[i], ef);
        }
    }

    private Concurrent concurrent(int clients, float[][] queries, Searcher s, int ef) {
        ExecutorService pool = Executors.newFixedThreadPool(clients);
        long[] lat = new long[queries.length];
        long t0 = System.nanoTime();
        try {
            List<java.util.concurrent.Future<?>> fs = new ArrayList<>();
            for (int i = 0; i < queries.length; i++) {
                final int idx = i;
                fs.add(pool.submit(() -> {
                    long a = System.nanoTime();
                    s.search(queries[idx], ef);
                    lat[idx] = System.nanoTime() - a;
                }));
            }
            for (var f : fs) {
                f.get();
            }
        } catch (Exception e) {
            throw new IllegalStateException("Errore nel test di concorrenza: " + e.getMessage(), e);
        } finally {
            pool.shutdown();
        }
        double secs = (System.nanoTime() - t0) / 1e9;
        return new Concurrent(clients, round(queries.length / secs), latency(lat));
    }

    private static double recallAt(int[] got, int[] truth, int k, Integer self) {
        java.util.Set<Integer> expected = new java.util.HashSet<>();
        for (int t : truth) {
            expected.add(t);
        }
        int hits = 0;
        int counted = 0;
        for (int g : got) {
            if (self != null && g == self) {
                continue;
            }
            if (counted++ >= k) {
                break;
            }
            if (expected.contains(g)) {
                hits++;
            }
        }
        return (double) hits / k;
    }

    private long lastExactNs;

    /** Ground truth esatto: k vicini per prodotto scalare (vettori normalizzati). selfIdx esclude il punto di partenza. */
    private int[][] exactTruth(float[][] data, float[][] queries, int k, int[] selfIdx, Job job) {
        progress(job, 8, "Calcolo la ricerca esatta (riferimento per il recall)");
        float[][] norm = new float[data.length][];
        IntStream.range(0, data.length).parallel().forEach(i -> norm[i] = Vectors.normalize(data[i]));
        int[][] out = new int[queries.length][];
        long t0 = System.nanoTime();
        for (int qi = 0; qi < queries.length; qi++) {
            float[] q = Vectors.normalize(queries[qi]);
            double[] sims = new double[data.length];
            IntStream.range(0, data.length).parallel().forEach(i -> sims[i] = Vectors.dot(q, norm[i]));
            int self = selfIdx == null ? -1 : selfIdx[qi];
            out[qi] = IntStream.range(0, data.length).filter(i -> i != self).boxed()
                    .sorted((a, b) -> Double.compare(sims[b], sims[a])).limit(k).mapToInt(Integer::intValue).toArray();
        }
        lastExactNs = (System.nanoTime() - t0) / Math.max(1, queries.length);
        return out;
    }

    // ------------------------------------------------------------------ ricerca per motore

    private int[] pgSearchBench(float[] q, int k, int ef) {
        String lit = Vectors.toLiteral(q);
        List<Long> ids = tx.execute(s -> {
            jdbc.sql("SET LOCAL hnsw.ef_search = " + ef).update();
            return jdbc.sql("SELECT id FROM bench_vector ORDER BY embedding <=> CAST(? AS vector) LIMIT ?").params(lit, k)
                    .query(Long.class).list();
        });
        return ids.stream().mapToInt(v -> (int) (v - 1)).toArray();
    }

    private int[] pgSearchReal(UUID owner, float[] q, int k, int ef, List<UUID> ids) {
        String lit = Vectors.toLiteral(q);
        List<UUID> found = tx.execute(s -> {
            jdbc.sql("SET LOCAL hnsw.ef_search = " + ef).update();
            if (props.pgvector().iterativeScan()) {
                jdbc.sql("SET LOCAL hnsw.iterative_scan = relaxed_order").update();
            }
            return jdbc.sql("SELECT id FROM document_chunk WHERE owner_id = ? ORDER BY embedding <=> CAST(? AS vector) LIMIT ?")
                    .params(owner, lit, k).query(UUID.class).list();
        });
        return toIndexes(found, ids);
    }

    private int[] qdrantSearch(String collection, float[] q, int k, int ef, UUID ownerFilter) {
        List<java.util.Map<String, Object>> must = ownerFilter == null ? null : List.of(QdrantApi.match("ownerId", ownerFilter.toString()));
        var hits = qdrant.query(collection, q, k, must, ef);
        if (ownerFilter == null) {
            return hits.stream().mapToInt(h -> (int) (UUID.fromString(h.id()).getLeastSignificantBits() - 1)).toArray();
        }
        return hits.stream().map(h -> UUID.fromString(h.id())).mapToInt(u -> realIndex(u)).toArray();
    }

    private final java.util.concurrent.ConcurrentHashMap<UUID, Integer> realIndexMap = new java.util.concurrent.ConcurrentHashMap<>();

    private int realIndex(UUID id) {
        return realIndexMap.getOrDefault(id, -1);
    }

    private int[] toIndexes(List<UUID> found, List<UUID> ids) {
        return found.stream().mapToInt(this::realIndex).toArray();
    }

    // ------------------------------------------------------------------ utilita'

    private static float[] gaussian(Random rnd, double norm) {
        float[] v = new float[DIMS];
        for (int i = 0; i < DIMS; i++) {
            v[i] = (float) rnd.nextGaussian();
        }
        return scale(Vectors.normalize(v), norm);
    }

    private static float[] noisy(float[] base, Random rnd, double noiseNorm) {
        float[] n = gaussian(rnd, noiseNorm);
        float[] out = new float[DIMS];
        float[] b = Vectors.normalize(base);
        for (int i = 0; i < DIMS; i++) {
            out[i] = b[i] + n[i];
        }
        return Vectors.normalize(out);
    }

    private static float[] scale(float[] v, double s) {
        for (int i = 0; i < v.length; i++) {
            v[i] *= (float) s;
        }
        return v;
    }

    private static Latency latency(long[] ns) {
        long[] s = ns.clone();
        Arrays.sort(s);
        double mean = Arrays.stream(ns).average().orElse(0) / 1e6;
        return new Latency(round(pct(s, 0.50)), round(pct(s, 0.95)), round(pct(s, 0.99)), round(mean));
    }

    private static double pct(long[] sorted, double p) {
        int idx = (int) Math.min(sorted.length - 1, Math.ceil(p * sorted.length) - 1);
        return sorted[Math.max(0, idx)] / 1e6;
    }

    private static double round(double v) {
        return Math.round(v * 1000.0) / 1000.0;
    }
}
