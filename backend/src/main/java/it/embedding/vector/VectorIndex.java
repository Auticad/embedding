package it.embedding.vector;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

import it.embedding.ingestion.ChunkRepository.ChunkVector;

/**
 * Un indice per la ricerca per similarita'. pgvector e' la fonte di verita' (le righe di document_chunk);
 * Qdrant e' un indice secondario selezionabile. Entrambi restituiscono solo (id, punteggio): il testo
 * si rilegge sempre dal database, con un secondo controllo sul proprietario.
 */
public interface VectorIndex {

    record Scored(UUID chunkId, double score) {
    }

    String name();

    /** Aggiunge o aggiorna vettori. Per pgvector non fa nulla: le righe sono scritte dall'ingestione. */
    void upsert(List<ChunkVector> chunks);

    /** Ricerca per similarita' coseno (punteggio piu' alto = piu' simile), sempre filtrata per proprietario. */
    List<Scored> search(UUID ownerId, float[] query, int topK, Collection<UUID> documentIds);

    void deleteByDocument(UUID documentId);

    long count();
}
