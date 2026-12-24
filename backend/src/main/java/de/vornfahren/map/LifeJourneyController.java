package de.vornfahren.map;

import de.vornfahren.map.MapDtos.LifeJourneyDto;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/persons")
@Tag(name = "Karte", description = "Lebensstationen und Familienlandkarte")
public class LifeJourneyController {

    private final LifeJourneyService service;

    public LifeJourneyController(LifeJourneyService service) {
        this.service = service;
    }

    @GetMapping("/{personId}/life-journey")
    @Operation(summary = "Lebensstationen einer Person",
            description = "Chronologisch sortierte Ereignisse der Person (und ihrer Familien, z. B. Heirat) mit Ort, Koordinaten sowie historischem "
                    + "und heutigem Ortskontext zum Ereigniszeitpunkt. Ereignisse ohne Koordinaten sind enthalten (hasCoordinates=false). "
                    + "Die Reihenfolge gilt nur für bekannte Stationen; Aufenthaltszeiträume dazwischen sind unbekannt.")
    public LifeJourneyDto journey(@PathVariable UUID personId) {
        return service.journey(personId);
    }
}
