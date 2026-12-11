package it.embedding.ingestion;

import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * Smista gli eventi di ingestione verso chi e' collegato. Conserva lo storico, cosi' chi si collega in ritardo
 * (o ricarica la pagina) rivede l'intero avanzamento dall'inizio.
 */
@Component
public class IngestionEventBus {

    private static final int MAX_HISTORY = 20_000;

    private static final class Channel {
        final List<IngestionEvent> history = new ArrayList<>();
        final List<SseEmitter> emitters = new CopyOnWriteArrayList<>();
        volatile long closedAt = 0;
    }

    private final ConcurrentHashMap<UUID, Channel> channels = new ConcurrentHashMap<>();

    public void start(UUID documentId) {
        channels.put(documentId, new Channel());
    }

    public void publish(UUID documentId, IngestionEvent event) {
        Channel ch = channels.get(documentId);
        if (ch == null) {
            return;
        }
        synchronized (ch) {
            if (ch.history.size() < MAX_HISTORY) {
                ch.history.add(event);
            }
            for (SseEmitter em : ch.emitters) {
                send(ch, em, event);
            }
            if (event.terminal()) {
                ch.closedAt = System.currentTimeMillis();
                for (SseEmitter em : ch.emitters) {
                    em.complete();
                }
                ch.emitters.clear();
            }
        }
    }

    /** Si collega al canale del documento: riceve prima lo storico, poi gli eventi nuovi. */
    public SseEmitter subscribe(UUID documentId) {
        SseEmitter em = new SseEmitter(Duration.ofMinutes(30).toMillis());
        Channel ch = channels.get(documentId);
        if (ch == null) {
            // nessuna elaborazione in corso o recente: segnala e chiude
            try {
                em.send(SseEmitter.event().name("idle").data(IngestionEvent.of("idle").data()));
            } catch (IOException ignored) {
                // il client se n'e' gia' andato
            }
            em.complete();
            return em;
        }
        synchronized (ch) {
            for (IngestionEvent e : ch.history) {
                send(ch, em, e);
            }
            if (ch.closedAt > 0) {
                em.complete();
            } else {
                ch.emitters.add(em);
                em.onCompletion(() -> ch.emitters.remove(em));
                em.onTimeout(() -> ch.emitters.remove(em));
                em.onError(t -> ch.emitters.remove(em));
            }
        }
        return em;
    }

    private void send(Channel ch, SseEmitter em, IngestionEvent e) {
        try {
            em.send(SseEmitter.event().name(e.type()).data(java.util.Map.of("type", e.type(), "ts", e.ts(), "data", e.data())));
        } catch (IOException | IllegalStateException ex) {
            ch.emitters.remove(em);
        }
    }

    @Scheduled(fixedDelay = 300_000)
    void cleanup() {
        long limit = System.currentTimeMillis() - Duration.ofMinutes(15).toMillis();
        channels.entrySet().removeIf(en -> en.getValue().closedAt > 0 && en.getValue().closedAt < limit);
    }
}
