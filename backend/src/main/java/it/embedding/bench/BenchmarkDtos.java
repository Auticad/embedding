package it.embedding.bench;

import java.util.List;

public final class BenchmarkDtos {

    private BenchmarkDtos() {
    }

    /** dataset: "synthetic" (vettori clusterizzati generati al volo) oppure "real" (i chunk dell'utente corrente). */
    public record Request(String dataset, Integer size, Integer queries, Integer k, Integer concurrency, List<Integer> efSweep) {
    }

    public record Latency(double p50Ms, double p95Ms, double p99Ms, double meanMs) {
    }

    /** Una misura per un motore con un certo ef: recall@k contro la ricerca esatta e latenza a singolo client. */
    public record Point(int ef, double recallAtK, Latency latency) {
    }

    public record Concurrent(int clients, double qps, Latency latency) {
    }

    public record EngineResult(String engine, boolean available, String note, Long buildMs, List<Point> sweep, Concurrent concurrent) {
    }

    public record Result(String dataset, int size, int dims, int queries, int k, long exactMsPerQuery,
                         List<EngineResult> engines, String notes) {
    }

    public record Job(String id, String status, int percent, String message, Request request, Result result, String error,
                      String startedAt, String finishedAt) {
    }
}
