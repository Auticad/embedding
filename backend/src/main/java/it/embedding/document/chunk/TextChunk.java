package it.embedding.document.chunk;

/** Un chunk di testo con i suoi riferimenti (sezione e pagina) e il numero di token. */
public record TextChunk(int index, String section, Integer page, String text, int tokens) {

    /** Testo inviato al modello di embedding: il titolo della sezione aiuta a contestualizzare il passaggio. */
    public String embeddingText() {
        return section == null || section.isBlank() ? text : section + "\n\n" + text;
    }
}
