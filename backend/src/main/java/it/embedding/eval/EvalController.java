package it.embedding.eval;

import it.embedding.eval.EvalService.Report;
import it.embedding.security.AppUser;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Solo ADMIN (vedi SecurityConfig: /api/admin/**). */
@RestController
@RequestMapping("/api/admin/eval")
public class EvalController {

    private final EvalService service;

    public EvalController(EvalService service) {
        this.service = service;
    }

    @PostMapping
    public Report run(@AuthenticationPrincipal AppUser user, @RequestParam(defaultValue = "6") int k) {
        return service.run(user.id(), Math.max(1, Math.min(k, 20)));
    }
}
