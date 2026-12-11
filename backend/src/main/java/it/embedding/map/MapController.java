package it.embedding.map;

import it.embedding.map.MapDtos.MapData;
import it.embedding.map.SemanticMapDtos.Request;
import it.embedding.map.SemanticMapDtos.SemanticMapData;
import it.embedding.security.AppUser;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/map")
public class MapController {

    private final MapService service;
    private final SemanticMapService semantic;

    public MapController(MapService service, SemanticMapService semantic) {
        this.service = service;
        this.semantic = semantic;
    }

    @GetMapping
    public MapData map(@AuthenticationPrincipal AppUser user, @RequestParam(defaultValue = "4") int k) {
        return service.build(user.id(), k);
    }

    /** Mappa sperimentale per significato: gli assi sono definiti da poli in testo libero. */
    @PostMapping("/semantic")
    public SemanticMapData semantic(@AuthenticationPrincipal AppUser user, @RequestBody Request request) {
        return semantic.build(user.id(), request.axes());
    }
}
