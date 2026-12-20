package it.embedding.vector;

import java.util.Map;

import it.embedding.config.AppProperties;
import org.springframework.core.env.Environment;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
public class VectorAdminController {

    public record VectorConfig(String active, Boolean dualWrite) {
    }

    private final VectorRouter router;
    private final AppProperties props;
    private final Environment env;

    public VectorAdminController(VectorRouter router, AppProperties props, Environment env) {
        this.router = router;
        this.props = props;
        this.env = env;
    }

    /** Informazioni di sistema visibili a ogni utente autenticato (nessun segreto). */
    @GetMapping("/system/info")
    public Map<String, Object> info() {
        var s = router.status();
        // chi risponde in chat: letto dalla configurazione effettiva, non dal file .env
        String chat = env.getProperty("spring.ai.model.chat", "openai");
        if (props.ai().fake() || "none".equalsIgnoreCase(chat)) {
            chat = "demo";
        }
        String chatModel = switch (chat) {
            case "anthropic" -> env.getProperty("spring.ai.anthropic.chat.model", "");
            case "openai" -> env.getProperty("spring.ai.openai.chat.model", "");
            default -> "";
        };
        return Map.of("aiMode", props.ai().mode(), "embeddingModel", props.ai().embeddingModel(),
                "activeIndex", s.effective(), "qdrantAvailable", s.qdrantAvailable(),
                "chatProvider", chat, "chatModel", chatModel);
    }

    @GetMapping("/admin/vector/status")
    public VectorRouter.Status status() {
        return router.status();
    }

    @PutMapping("/admin/vector")
    public VectorRouter.Status configure(@RequestBody VectorConfig cfg) {
        router.configure(cfg.active(), cfg.dualWrite());
        return router.status();
    }

    /** Ricostruisce Qdrant da pgvector (fonte di verita'). */
    @PostMapping("/admin/vector/reindex-qdrant")
    public Map<String, Object> reindex() {
        long n = router.reindexQdrant();
        return Map.of("indexed", n, "status", router.status());
    }
}
