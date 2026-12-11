package it.embedding.document.chunk;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import it.embedding.common.Tokens;
import it.embedding.document.parse.ParsedDocument.ParsedSection;
import org.junit.jupiter.api.Test;

class ChunkerTest {

    private final Chunker chunker = new Chunker();

    private static String paragraphs(int n) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < n; i++) {
            sb.append("Paragrafo numero ").append(i).append(": questo testo serve a verificare il chunking per sezioni, ")
                    .append("con frasi abbastanza lunghe da riempire i blocchi in modo prevedibile e ripetibile.\n");
        }
        return sb.toString();
    }

    @Test
    void sezioneCortaDiventaUnSoloChunk() {
        List<TextChunk> out = chunker.chunk(List.of(new ParsedSection("Intro", null, "Un testo breve.")), 500, 80);
        assertThat(out).hasSize(1);
        assertThat(out.get(0).index()).isZero();
        assertThat(out.get(0).section()).isEqualTo("Intro");
    }

    @Test
    void sezioneLungaVieneDivisaConSovrapposizioneEDimensioneRispettata() {
        List<TextChunk> out = chunker.chunk(List.of(new ParsedSection("Lunga", null, paragraphs(120))), 200, 40);
        assertThat(out.size()).isGreaterThan(3);
        for (TextChunk c : out) {
            assertThat(Tokens.count(c.text())).isLessThanOrEqualTo(260);
        }
        // sovrapposizione: l'inizio del chunk successivo e' la coda del precedente (anche se un paragrafo supera l'overlap)
        for (int i = 1; i < out.size(); i++) {
            String head = out.get(i).text().split("\n")[0];
            assertThat(out.get(i - 1).text()).contains(head);
        }
    }

    @Test
    void unChunkNonAttraversaDueSezioniEGliIndiciSonoContinui() {
        List<TextChunk> out = chunker.chunk(List.of(
                new ParsedSection("A", 1, paragraphs(40)),
                new ParsedSection("B", 2, paragraphs(40))), 200, 40);
        for (int i = 0; i < out.size(); i++) {
            assertThat(out.get(i).index()).isEqualTo(i);
        }
        assertThat(out.stream().map(TextChunk::section).distinct()).containsExactly("A", "B");
        assertThat(out.stream().filter(c -> "B".equals(c.section())).allMatch(c -> c.page() == 2)).isTrue();
    }
}
