package it.embedding.chat;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** Il formato delle risposte e' un contratto con il front-end: Markdown, con il titolo sulla prima riga. */
class ChatPromptTest {

    @Test
    void ilPromptDiSistemaImponeMarkdownEIlTitolo() {
        assertThat(ChatService.SYSTEM).contains("SEMPRE").contains("Markdown").contains("TITOLO");
        assertThat(ChatService.SYSTEM).contains("Non usare HTML");
    }
}
