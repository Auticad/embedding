package it.embedding.chat;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import it.embedding.chat.ChatDtos.Card;
import it.embedding.chat.ChatDtos.MessageView;
import it.embedding.chat.ChatDtos.SessionSummary;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.json.JsonMapper;

@Repository
public class ChatRepository {

    private final JdbcClient jdbc;
    private final JsonMapper json;

    public ChatRepository(JdbcClient jdbc, JsonMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    public UUID createSession(UUID ownerId, String title) {
        return jdbc.sql("INSERT INTO chat_session (owner_id, title) VALUES (?, ?) RETURNING id")
                .params(ownerId, title).query(UUID.class).single();
    }

    public boolean ownsSession(UUID ownerId, UUID sessionId) {
        return jdbc.sql("SELECT count(*) FROM chat_session WHERE id = ? AND owner_id = ?").params(sessionId, ownerId)
                .query(Long.class).single() > 0;
    }

    public List<SessionSummary> sessions(UUID ownerId) {
        return jdbc.sql("SELECT id, title, created_at FROM chat_session WHERE owner_id = ? ORDER BY created_at DESC LIMIT 50")
                .param(ownerId)
                .query((rs, n) -> new SessionSummary(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3))).list();
    }

    public int deleteSession(UUID ownerId, UUID sessionId) {
        return jdbc.sql("DELETE FROM chat_session WHERE id = ? AND owner_id = ?").params(sessionId, ownerId).update();
    }

    public void addMessage(UUID sessionId, String role, String content, Card card) {
        String cardJson = card == null ? null : json.writeValueAsString(card);
        jdbc.sql("INSERT INTO chat_message (session_id, role, content, card) VALUES (?, ?, ?, CAST(? AS jsonb))")
                .params(sessionId, role, content, cardJson).update();
    }

    public List<MessageView> messages(UUID sessionId) {
        return jdbc.sql("SELECT id, role, content, card::text, created_at FROM chat_message WHERE session_id = ? ORDER BY created_at, id")
                .param(sessionId)
                .query((rs, n) -> new MessageView(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3),
                        parseCard(rs.getString(4)), rs.getString(5))).list();
    }

    /** Ultimi N messaggi (solo testo) per dare contesto al modello. */
    public List<MessageView> lastMessages(UUID sessionId, int n) {
        List<MessageView> all = jdbc.sql("SELECT id, role, content, NULL::text, created_at FROM chat_message WHERE session_id = ? "
                        + "ORDER BY created_at DESC, id DESC LIMIT ?").params(sessionId, n)
                .query((rs, i) -> new MessageView(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3), null,
                        rs.getString(5))).list();
        return all.reversed();
    }

    private Optional<Card> cardOf(String raw) {
        if (raw == null) {
            return Optional.empty();
        }
        return Optional.of(json.readValue(raw, Card.class));
    }

    private Card parseCard(String raw) {
        return cardOf(raw).orElse(null);
    }
}
