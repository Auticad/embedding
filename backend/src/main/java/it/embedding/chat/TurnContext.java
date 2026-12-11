package it.embedding.chat;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import it.embedding.retrieval.RetrievalService.Hit;

/**
 * Stato di un singolo turno di chat: numera i passaggi (stesso numero per lo stesso chunk, anche se arriva da
 * piu' strumenti) e ricorda quali strumenti sono stati usati. Le fonti della card derivano SOLO da qui:
 * il modello puo' citare solo numeri che esistono davvero.
 */
public class TurnContext {

    private final UUID ownerId;
    private final Map<UUID, Integer> numbers = new LinkedHashMap<>();
    private final Map<Integer, Hit> hits = new LinkedHashMap<>();
    private final List<String> tools = new ArrayList<>();

    public TurnContext(UUID ownerId) {
        this.ownerId = ownerId;
    }

    public UUID ownerId() {
        return ownerId;
    }

    public synchronized int register(Hit hit) {
        Integer n = numbers.get(hit.chunkId());
        if (n == null) {
            n = numbers.size() + 1;
            numbers.put(hit.chunkId(), n);
            hits.put(n, hit);
        }
        return n;
    }

    public synchronized Map<Integer, Hit> hits() {
        return new LinkedHashMap<>(hits);
    }

    public synchronized void toolUsed(String name) {
        if (!tools.contains(name)) {
            tools.add(name);
        }
    }

    public synchronized List<String> tools() {
        return List.copyOf(tools);
    }
}
