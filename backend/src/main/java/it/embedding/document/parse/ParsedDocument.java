package it.embedding.document.parse;

import java.util.List;

public record ParsedDocument(DocType type, Integer pageCount, List<ParsedSection> sections) {

    /** Una sezione: un titolo (se esiste), la pagina di inizio (solo PDF) e il testo. */
    public record ParsedSection(String title, Integer page, String text) {
    }

    public String fullText() {
        StringBuilder sb = new StringBuilder();
        for (ParsedSection s : sections) {
            if (s.title() != null) {
                sb.append(s.title()).append("\n");
            }
            sb.append(s.text()).append("\n\n");
        }
        return sb.toString();
    }
}
