package de.vornfahren.kinship;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/trees/{treeId}/relationship")
@Tag(name = "Verwandtschaft")
public class KinshipController {

    private final KinshipService service;

    public KinshipController(KinshipService service) {
        this.service = service;
    }

    @GetMapping
    @Operation(summary = "Wie ist Person 'from' mit Person 'to' verwandt?",
            description = "Blutsverwandtschaft über die nächsten gemeinsamen Vorfahren (mehrere Linien möglich), sonst über Adoption/Pflege, durch "
                    + "Heirat oder die kürzeste erfasste Verbindung. summary ist aus Sicht von 'from' formuliert.")
    public KinshipService.Relationship relationship(@PathVariable UUID treeId, @RequestParam UUID from, @RequestParam UUID to) {
        return service.relationship(treeId, from, to);
    }
}
