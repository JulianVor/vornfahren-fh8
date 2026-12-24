package de.vornfahren.association;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/persons")
@Tag(name = "Paten und Zeugen")
public class AssociationController {

    private final EventParticipantService service;

    public AssociationController(EventParticipantService service) {
        this.service = service;
    }

    @GetMapping("/{personId}/associations")
    @Operation(summary = "Patenschaften und andere Beteiligungen",
            description = "participations: Beteiligung dieser Person an Ereignissen anderer. onOwnEvents: wer an ihren eigenen Ereignissen "
                    + "beteiligt war. Eine Patenschaft ist keine Verwandtschaft.")
    public EventParticipantService.Associations associations(@PathVariable UUID personId) {
        return service.associations(personId);
    }
}
