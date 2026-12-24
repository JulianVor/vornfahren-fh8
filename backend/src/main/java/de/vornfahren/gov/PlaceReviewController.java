package de.vornfahren.gov;

import de.vornfahren.common.web.PageDto;
import de.vornfahren.gov.GovMatcher.Match;
import de.vornfahren.gov.PlaceReviewService.Action;
import de.vornfahren.gov.PlaceReviewService.ReviewItem;
import de.vornfahren.gov.PlaceReviewService.Summary;
import de.vornfahren.gov.PlaceReviewService.Tab;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/gov/review")
@de.vornfahren.account.OwnerOnly
@io.swagger.v3.oas.annotations.tags.Tag(name = "GOV-Arbeitsliste", description = "Orte den GOV-Objekten zuordnen")
public class PlaceReviewController {

    public record DecisionRequest(@NotNull Action action, String govId) {
    }

    public record UnlinkedResult(int unlinked) {
    }

    private final PlaceReviewService service;

    public PlaceReviewController(PlaceReviewService service) {
        this.service = service;
    }

    @GetMapping("/summary")
    @Operation(summary = "Zähler und Fortschritt der Arbeitsliste")
    public Summary summary(@RequestParam UUID treeId) {
        return service.summary(treeId);
    }

    @GetMapping
    @Operation(summary = "Einträge eines Reiters, auffällige und ereignisreiche zuerst")
    public PageDto<ReviewItem> list(@RequestParam UUID treeId, @RequestParam Tab tab, @RequestParam(required = false) String q,
                                    @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "50") int size) {
        return service.list(treeId, tab, q, Math.max(0, page), Math.min(Math.max(1, size), 200));
    }

    @GetMapping("/{placeId}")
    public ReviewItem get(@PathVariable UUID placeId) {
        return service.get(placeId);
    }

    @GetMapping("/{placeId}/candidates")
    @Operation(summary = "Kandidaten neu ermitteln, optional unter anderem Namen (ändert keine Zuordnung)")
    public Match candidates(@PathVariable UUID placeId, @RequestParam(required = false) String name) {
        return service.candidates(placeId, name);
    }

    @PostMapping("/{placeId}/decision")
    @Operation(summary = "Entscheidung speichern",
            description = "LINK (govId), CONFIRM, UNLINK (wird mehrdeutig), NO_GOV, NOT_A_PLACE, DEFER, REOPEN (letzte Entscheidung zurücknehmen)")
    public ReviewItem decide(@PathVariable UUID placeId, @Valid @RequestBody DecisionRequest in) {
        return service.decide(placeId, in.action(), in.govId());
    }

    @PostMapping("/unlink-flagged")
    @Operation(summary = "Alle auffälligen Zuordnungen lösen; die Orte gelten danach als mehrdeutig")
    public UnlinkedResult unlinkFlagged(@RequestParam UUID treeId) {
        return new UnlinkedResult(service.unlinkFlagged(treeId));
    }
}
