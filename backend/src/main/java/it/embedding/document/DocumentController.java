package it.embedding.document;

import java.util.List;
import java.util.UUID;

import it.embedding.ingestion.ChunkRepository.ChunkView;
import it.embedding.ingestion.IngestionEventBus;
import it.embedding.security.AppUser;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@RestController
@RequestMapping("/api")
public class DocumentController {

    private final DocumentService service;
    private final IngestionEventBus bus;

    public DocumentController(DocumentService service, IngestionEventBus bus) {
        this.service = service;
        this.bus = bus;
    }

    @PostMapping(value = "/documents/stage", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public DocumentService.StagePreview stage(@AuthenticationPrincipal AppUser user, @RequestParam("file") MultipartFile file) {
        return service.stage(user.id(), file);
    }

    @PostMapping("/documents/{id}/confirm")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public void confirm(@AuthenticationPrincipal AppUser user, @PathVariable UUID id) {
        service.confirm(user.id(), id);
    }

    /** Eventi in tempo reale dell'ingestione (SSE). Prima si verifica che il documento sia dell'utente. */
    @GetMapping(value = "/documents/{id}/events", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter events(@AuthenticationPrincipal AppUser user, @PathVariable UUID id) {
        service.ensureOwned(user.id(), id);
        return bus.subscribe(id);
    }

    @GetMapping("/documents")
    public List<DocumentService.DocumentSummary> list(@AuthenticationPrincipal AppUser user) {
        return service.list(user.id());
    }

    @GetMapping("/documents/{id}/chunks")
    public List<ChunkView> chunks(@AuthenticationPrincipal AppUser user, @PathVariable UUID id,
                                  @RequestParam(defaultValue = "0") int offset, @RequestParam(defaultValue = "50") int limit) {
        return service.chunksOf(user.id(), id, offset, limit);
    }

    @DeleteMapping("/documents/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@AuthenticationPrincipal AppUser user, @PathVariable UUID id) {
        service.delete(user.id(), id);
    }

    @GetMapping("/chunks/{id}")
    public ChunkView chunk(@AuthenticationPrincipal AppUser user, @PathVariable UUID id) {
        return service.chunk(user.id(), id);
    }
}
