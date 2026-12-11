package it.embedding.ai;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import it.embedding.common.Vectors;
import org.springframework.ai.document.Document;
import org.springframework.ai.embedding.Embedding;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.embedding.EmbeddingRequest;
import org.springframework.ai.embedding.EmbeddingResponse;

/**
 * Embedding locale e deterministico per la modalita' demo e per i test: "hashing trick" su parole e bigrammi,
 * 1536 dimensioni normalizzate. Cattura la sovrapposizione lessicale, non la semantica: non sostituisce
 * text-embedding-3-small, serve a far funzionare tutta la pipeline senza chiave e senza rete.
 */
public class FakeEmbeddingModel implements EmbeddingModel {

    public static final int DIMENSIONS = 1536;

    private static final Set<String> STOPWORDS = Set.copyOf(java.util.Arrays.asList("il", "lo", "la", "i", "gli", "le", "un", "uno", "una", "di", "a",
            "da", "in", "con", "su", "per", "tra", "fra", "e", "ed", "o", "che", "non", "si", "del", "della", "dei",
            "delle", "dello", "al", "alla", "ai", "alle", "nel", "nella", "nei", "nelle", "come", "piu", "ma", "se",
            "the", "of", "and", "to", "is", "it", "an", "are", "as"));

    @Override
    public EmbeddingResponse call(EmbeddingRequest request) {
        List<Embedding> out = new ArrayList<>();
        List<String> texts = request.getInstructions();
        for (int i = 0; i < texts.size(); i++) {
            out.add(new Embedding(vectorFor(texts.get(i)), i));
        }
        return new EmbeddingResponse(out);
    }

    @Override
    public float[] embed(Document document) {
        return vectorFor(document.getText());
    }

    @Override
    public int dimensions() {
        return DIMENSIONS;
    }

    static float[] vectorFor(String text) {
        float[] v = new float[DIMENSIONS];
        String normalized = Normalizer.normalize(text == null ? "" : text, Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "").toLowerCase(Locale.ROOT);
        String[] words = normalized.split("[^a-z0-9]+");
        String prev = null;
        for (String w : words) {
            if (w.length() < 2 || STOPWORDS.contains(w)) {
                continue;
            }
            add(v, w, 1.0f);
            // radice approssimata: aiuta con singolare/plurale e flessioni italiane
            if (w.length() > 5) {
                add(v, "~" + w.substring(0, w.length() - 2), 0.6f);
            }
            if (prev != null) {
                add(v, prev + "_" + w, 0.5f);
            }
            prev = w;
        }
        return Vectors.normalize(v);
    }

    private static void add(float[] v, String token, float weight) {
        int h = fnv1a(token);
        int idx = Math.floorMod(h, DIMENSIONS);
        float sign = ((h >>> 31) == 0) ? 1f : -1f;
        v[idx] += sign * weight;
    }

    private static int fnv1a(String s) {
        int h = 0x811c9dc5;
        for (int i = 0; i < s.length(); i++) {
            h ^= s.charAt(i);
            h *= 0x01000193;
        }
        return h;
    }
}
