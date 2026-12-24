package de.vornfahren.event;

import de.vornfahren.event.EventDtos.EventDto;
import de.vornfahren.event.EventDtos.EventInput;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Nur für Tests: Schreibzugriffe, die es im Programm nicht mehr gibt (Family Historian hat die Datenhoheit). */
@RestController
@RequestMapping("/api")
public class EventTestEndpoints {

    private final EventService service;

    public EventTestEndpoints(EventService service) {
        this.service = service;
    }

    @PostMapping("/persons/{personId}/events")
    @ResponseStatus(HttpStatus.CREATED)
    public EventDto addPersonEvent(@PathVariable UUID personId, @Valid @RequestBody EventInput in) {
        return service.createForPerson(personId, in);
    }

    @PostMapping("/families/{familyId}/events")
    @ResponseStatus(HttpStatus.CREATED)
    public EventDto addFamilyEvent(@PathVariable UUID familyId, @Valid @RequestBody EventInput in) {
        return service.createForFamily(familyId, in);
    }

    @PutMapping("/events/{eventId}")
    public EventDto update(@PathVariable UUID eventId, @Valid @RequestBody EventInput in) {
        return service.update(eventId, in);
    }

    @DeleteMapping("/events/{eventId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable UUID eventId) {
        service.delete(eventId);
    }
}
