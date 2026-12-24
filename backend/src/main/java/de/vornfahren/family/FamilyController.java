package de.vornfahren.family;

import de.vornfahren.family.FamilyDtos.FamilyDto;
import de.vornfahren.family.FamilyDtos.RelativesDto;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
@Tag(name = "Familien", description = "Familien, Partnerschaften, Eltern-Kind-Beziehungen")
public class FamilyController {

    private final FamilyService families;
    private final RelativesService relatives;

    public FamilyController(FamilyService families, RelativesService relatives) {
        this.families = families;
        this.relatives = relatives;
    }

    @GetMapping("/families/{id}")
    public FamilyDto get(@PathVariable UUID id) {
        return families.get(id);
    }

    @GetMapping("/persons/{id}/relatives")
    @Operation(summary = "Eltern, Partner, Kinder, Geschwister und Stiefeltern einer Person")
    public RelativesDto relatives(@PathVariable UUID id) {
        return relatives.relatives(id);
    }
}
