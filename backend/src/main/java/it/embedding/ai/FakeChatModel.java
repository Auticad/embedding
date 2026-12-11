package it.embedding.ai;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import reactor.core.publisher.Flux;

/**
 * Chat model "demo": non genera testo, compone una risposta estrattiva dai passaggi numerati presenti nel prompt.
 * Rispetta lo stesso formato di OpenAI (prima riga TITOLO:, Markdown, citazioni [n]) cosi' tutta la catena
 * (streaming, card, fonti) e' verificabile senza chiave.
 */
public class FakeChatModel implements ChatModel {

    private static final Pattern BLOCK = Pattern.compile("(?ms)^\\[(\\d+)\\][^\\n]*\\n(.*?)(?=^\\[\\d+\\]|^DOMANDA:|\\z)");
    private static final Pattern QUESTION = Pattern.compile("(?ms)^DOMANDA:\\s*(.*)\\z");

    @Override
    public ChatResponse call(Prompt prompt) {
        return new ChatResponse(List.of(new Generation(new AssistantMessage(compose(prompt)))));
    }

    @Override
    public Flux<ChatResponse> stream(Prompt prompt) {
        String text = compose(prompt);
        List<String> parts = new ArrayList<>();
        Matcher m = Pattern.compile("\\S+\\s*").matcher(text);
        while (m.find()) {
            parts.add(m.group());
        }
        return Flux.fromIterable(parts)
                .delayElements(Duration.ofMillis(12))
                .map(p -> new ChatResponse(List.of(new Generation(new AssistantMessage(p)))));
    }

    private String compose(Prompt prompt) {
        String all = prompt.getContents();
        String question = "";
        Matcher q = QUESTION.matcher(all);
        if (q.find()) {
            question = q.group(1).strip();
        }
        List<String> passages = new ArrayList<>();
        Matcher b = BLOCK.matcher(all);
        while (b.find() && passages.size() < 3) {
            String body = b.group(2).strip().replaceAll("\\s+", " ");
            if (body.length() > 280) {
                body = body.substring(0, 280).strip() + "...";
            }
            passages.add("[" + b.group(1) + "] " + body);
        }
        StringBuilder sb = new StringBuilder("TITOLO: Passaggi pertinenti (modalita' demo)\n");
        if (passages.isEmpty()) {
            sb.append("Non ho trovato passaggi pertinenti nei documenti caricati.");
        } else {
            sb.append("**Modalita' demo** senza modello linguistico: ecco i passaggi piu' vicini alla domanda \"")
                    .append(question.length() > 90 ? question.substring(0, 90) + "..." : question)
                    .append("\".\n\n");
            for (String p : passages) {
                sb.append("- ").append(p).append("\n");
            }
        }
        return sb.toString();
    }
}
