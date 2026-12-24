package de.vornfahren.event;

import de.vornfahren.event.EventDtos.EventDto;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
@Tag(name = "Ereignisse")
public class EventController {

    public record EventTypeDto(String code, String label, boolean attribute, boolean forPerson, boolean forFamily) {
    }

    private final EventService service;

    public EventController(EventService service) {
        this.service = service;
    }

    @GetMapping("/event-types")
    public List<EventTypeDto> eventTypes() {
        return Arrays.stream(EventType.values())
                .map(t -> new EventTypeDto(t.name(), t.label(), t.isAttribute(), t.forPerson(), t.forFamily())).toList();
    }

    @GetMapping("/persons/{personId}/events")
    public List<EventDto> personEvents(@PathVariable UUID personId) {
        return service.forPerson(personId);
    }

    @GetMapping("/families/{familyId}/events")
    public List<EventDto> familyEvents(@PathVariable UUID familyId) {
        return service.forFamily(familyId);
    }
}
