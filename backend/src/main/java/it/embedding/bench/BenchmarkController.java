package it.embedding.bench;

import it.embedding.bench.BenchmarkDtos.Job;
import it.embedding.bench.BenchmarkDtos.Request;
import it.embedding.security.AppUser;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Solo ADMIN (vedi SecurityConfig: /api/admin/**). */
@RestController
@RequestMapping("/api/admin/benchmark")
public class BenchmarkController {

    private final BenchmarkService service;

    public BenchmarkController(BenchmarkService service) {
        this.service = service;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.ACCEPTED)
    public Job start(@AuthenticationPrincipal AppUser user, @RequestBody(required = false) Request request) {
        return service.start(user.id(), request);
    }

    @GetMapping
    public Job latest() {
        return service.latest();
    }
}
