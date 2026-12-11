package it.embedding.common;

import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.concurrent.ConcurrentHashMap;

/** Limitatore a finestra scorrevole, in memoria, per chiave (utente o IP). Basta per un'app a due utenti. */
public class RateLimiter {

    private final int max;
    private final Duration window;
    private final ConcurrentHashMap<String, Deque<Long>> hits = new ConcurrentHashMap<>();

    public RateLimiter(int max, Duration window) {
        this.max = max;
        this.window = window;
    }

    /** Registra un tentativo e dice se e' ammesso. */
    public boolean tryAcquire(String key) {
        long now = System.currentTimeMillis();
        long limit = now - window.toMillis();
        Deque<Long> q = hits.computeIfAbsent(key, k -> new ArrayDeque<>());
        synchronized (q) {
            while (!q.isEmpty() && q.peekFirst() < limit) {
                q.pollFirst();
            }
            if (q.size() >= max) {
                return false;
            }
            q.addLast(now);
            return true;
        }
    }

    /** Controlla senza registrare. */
    public boolean isBlocked(String key) {
        long limit = System.currentTimeMillis() - window.toMillis();
        Deque<Long> q = hits.get(key);
        if (q == null) {
            return false;
        }
        synchronized (q) {
            while (!q.isEmpty() && q.peekFirst() < limit) {
                q.pollFirst();
            }
            return q.size() >= max;
        }
    }

    public void reset(String key) {
        hits.remove(key);
    }
}
