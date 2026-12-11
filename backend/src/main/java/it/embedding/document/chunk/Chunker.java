package it.embedding.document.chunk;

import java.util.ArrayList;
import java.util.List;

import it.embedding.common.Tokens;
import it.embedding.document.parse.ParsedDocument.ParsedSection;
import org.springframework.stereotype.Component;

/**
 * Chunking per paragrafi e frasi con sovrapposizione. Un chunk non attraversa mai due sezioni (ne' due pagine PDF),
 * cosi' ogni fonte ha un riferimento preciso. I valori di default (500 token, 80 di sovrapposizione) sono ipotesi
 * di partenza da confrontare con il set di valutazione.
 */
@Component
public class Chunker {

    private static final int MIN_TAIL_TOKENS = 80;

    public List<TextChunk> chunk(List<ParsedSection> sections, int targetTokens, int overlapTokens) {
        List<TextChunk> out = new ArrayList<>();
        int[] index = {0};
        for (ParsedSection s : sections) {
            List<String> pieces = chunkSection(s.text(), targetTokens, overlapTokens);
            for (String piece : pieces) {
                out.add(new TextChunk(index[0]++, s.title(), s.page(), piece, Tokens.count(piece)));
            }
        }
        return out;
    }

    private List<String> chunkSection(String text, int target, int overlap) {
        List<String> units = new ArrayList<>();
        for (String para : text.split("\n")) {
            String p = para.strip();
            if (p.isEmpty()) {
                continue;
            }
            splitLong(p, target, units);
        }
        List<String> chunks = new ArrayList<>();
        List<String> current = new ArrayList<>();
        List<Integer> currentTokens = new ArrayList<>();
        int total = 0;
        for (String u : units) {
            int t = Tokens.count(u);
            if (total + t > target && !current.isEmpty()) {
                chunks.add(String.join("\n", current));
                // sovrapposizione: si riparte dalle ultime unita' fino a 'overlap' token
                List<String> keep = new ArrayList<>();
                List<Integer> keepTokens = new ArrayList<>();
                int kept = 0;
                for (int i = current.size() - 1; i >= 0; i--) {
                    if (kept + currentTokens.get(i) > overlap) {
                        break;
                    }
                    keep.add(0, current.get(i));
                    keepTokens.add(0, currentTokens.get(i));
                    kept += currentTokens.get(i);
                }
                if (keep.isEmpty()) {
                    // nessuna unita' intera entra nella sovrapposizione (paragrafi lunghi): si porta la coda dell'ultima
                    String tail = tail(current.get(current.size() - 1), overlap);
                    if (!tail.isEmpty()) {
                        keep.add(tail);
                        kept = Tokens.count(tail);
                        keepTokens.add(kept);
                    }
                }
                current = keep;
                currentTokens = keepTokens;
                total = kept;
            }
            current.add(u);
            currentTokens.add(t);
            total += t;
        }
        if (!current.isEmpty()) {
            String last = String.join("\n", current);
            // una coda troppo piccola si unisce al chunk precedente (se non lo fa esplodere)
            if (!chunks.isEmpty() && Tokens.count(last) < MIN_TAIL_TOKENS
                    && Tokens.count(chunks.get(chunks.size() - 1)) + Tokens.count(last) <= target * 1.3) {
                int i = chunks.size() - 1;
                chunks.set(i, chunks.get(i) + "\n" + last);
            } else {
                chunks.add(last);
            }
        }
        return chunks;
    }

    /** Ultime frasi di un testo, fino a 'overlap' token; se nemmeno una frase entra, gli ultimi caratteri a confine di parola. */
    private String tail(String text, int overlap) {
        String[] sentences = text.split("(?<=[.!?;:])\\s+");
        StringBuilder sb = new StringBuilder();
        for (int i = sentences.length - 1; i >= 0; i--) {
            String candidate = sentences[i] + (sb.length() == 0 ? "" : " " + sb);
            if (Tokens.count(candidate) > overlap) {
                break;
            }
            sb = new StringBuilder(candidate);
        }
        if (sb.length() > 0) {
            return sb.toString();
        }
        String last = sentences[sentences.length - 1];
        int from = Math.max(0, last.length() - overlap * 3);
        int space = last.indexOf(' ', from);
        return (space < 0 ? last.substring(from) : last.substring(space + 1)).strip();
    }

    /** Spezza un paragrafo troppo lungo per frasi e, in extremis, per lunghezza. */
    private void splitLong(String paragraph, int target, List<String> out) {
        if (Tokens.count(paragraph) <= target) {
            out.add(paragraph);
            return;
        }
        for (String sentence : paragraph.split("(?<=[.!?;:])\\s+")) {
            if (Tokens.count(sentence) <= target) {
                out.add(sentence);
            } else {
                int step = Math.max(200, target * 3);
                for (int i = 0; i < sentence.length(); i += step) {
                    out.add(sentence.substring(i, Math.min(sentence.length(), i + step)));
                }
            }
        }
    }
}
