package it.embedding.chat;

import java.util.List;
import java.util.UUID;

import it.embedding.chat.ChatDtos.ChatRequest;
import it.embedding.chat.ChatDtos.MessageView;
import it.embedding.chat.ChatDtos.SessionSummary;
import it.embedding.common.ApiException;
import it.embedding.security.AppUser;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;

@RestController
@RequestMapping("/api/chat")
public class ChatController {

    private final ChatService service;
    private final ChatRepository repo;

    public ChatController(ChatService service, ChatRepository repo) {
        this.service = service;
        this.repo = repo;
    }

    @PostMapping(value = "/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public Flux<ServerSentEvent<Object>> stream(@AuthenticationPrincipal AppUser user, @RequestBody ChatRequest request) {
        return service.stream(user.id(), request.sessionId(), request.message());
    }

    @GetMapping("/sessions")
    public List<SessionSummary> sessions(@AuthenticationPrincipal AppUser user) {
        return repo.sessions(user.id());
    }

    @GetMapping("/sessions/{id}/messages")
    public List<MessageView> messages(@AuthenticationPrincipal AppUser user, @PathVariable UUID id) {
        if (!repo.ownsSession(user.id(), id)) {
            throw ApiException.notFound("Sessione");
        }
        return repo.messages(id);
    }

    @DeleteMapping("/sessions/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@AuthenticationPrincipal AppUser user, @PathVariable UUID id) {
        if (repo.deleteSession(user.id(), id) == 0) {
            throw ApiException.notFound("Sessione");
        }
    }
}
