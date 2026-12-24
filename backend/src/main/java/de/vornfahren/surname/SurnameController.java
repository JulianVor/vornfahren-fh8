package de.vornfahren.surname;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/trees/{treeId}/surnames")
@Tag(name = "Nachnamen")
public class SurnameController {

    public record DecisionRequest(@NotBlank String name, @NotEmpty List<@NotBlank String> others, @NotNull Boolean same) {
    }

    private final SurnameService service;

    public SurnameController(SurnameService service) {
        this.service = service;
    }

    @GetMapping
    @Operation(summary = "Häufigste Nachnamen mit Schreibweisen",
            description = "Je Person zählt der Geburtsname. Zusammengefasst werden gleich klingende und durch Eltern-Kind-Folgen belegte "
                    + "ähnliche Schreibweisen sowie eigene Entscheidungen; nur ähnliche Namen stehen unter suggestions.")
    public SurnameService.SurnameReport report(@PathVariable UUID treeId, @RequestParam(defaultValue = "100") int limit,
                                               @RequestParam(defaultValue = "false") boolean includeGodparents) {
        return service.report(treeId, Math.min(Math.max(1, limit), 5000), includeGodparents);
    }

    @PostMapping("/decisions")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Schreibweisen zusammenlegen (same=true) oder trennen (same=false)")
    public void decide(@PathVariable UUID treeId, @Valid @RequestBody DecisionRequest in) {
        service.decide(treeId, in.name(), in.others(), in.same());
    }

    @DeleteMapping("/decisions")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Eigene Entscheidung zurücknehmen")
    public void remove(@PathVariable UUID treeId, @RequestParam String a, @RequestParam String b) {
        service.remove(treeId, a, b);
    }
}
