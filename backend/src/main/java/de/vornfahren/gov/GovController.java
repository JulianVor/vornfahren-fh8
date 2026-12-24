package de.vornfahren.gov;

import de.vornfahren.common.date.GenealogicalDate;
import de.vornfahren.common.web.NotFoundException;
import de.vornfahren.gov.GovGateway.GovObject;
import de.vornfahren.gov.GovGateway.GovSearchHit;
import de.vornfahren.gov.GovMatcher.Match;
import de.vornfahren.place.PlaceController;
import de.vornfahren.place.PlaceContextService;
import de.vornfahren.place.PlaceDtos.HistoricalContextDto;
import de.vornfahren.place.PlaceDtos.PlaceDto;
import de.vornfahren.place.PlaceService;
import de.vornfahren.place.resolve.PlaceContext;
import de.vornfahren.place.resolve.PlaceResolver;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/gov")
@Tag(name = "GOV", description = "Geschichtliches Ortsverzeichnis (gov.genealogy.net) mit lokalem Cache")
public class GovController {

    public record GovStatus(boolean enabled, String attribution) {
    }

    public record GovSearchResponse(List<GovSearchHit> hits, boolean enabled, boolean available, String message,
                                    boolean fromStaleCache, String attribution) {
    }

    public record ApplyRequest(@NotNull @NotBlank String govId) {
    }

    /** mode: NEW (Standard, nur ungeprüfte Orte), RETRY_NOT_FOUND oder AUDIT (bestehende Verknüpfungen nur bewerten). */
    public record BulkRequest(@NotNull UUID treeId, PlaceReviewService.BulkMode mode) {
    }

    public record UndoRequest(@NotNull UUID treeId, UUID placeId, Boolean includeConfirmed) {
    }

    private final GovService gov;
    private final GovMatcher matcher;
    private final GovImportService importer;
    private final GovBulkService bulk;
    private final GovUndoService undo;
    private final PlaceService places;
    private final PlaceContextService contexts;
    private final GovEvidenceService evidence;
    private final PlaceReviewService review;
    private final GovExtentService extents;

    public GovController(GovService gov, GovMatcher matcher, GovImportService importer, GovBulkService bulk, GovUndoService undo,
                         PlaceService places, PlaceContextService contexts,
                         GovEvidenceService evidence, PlaceReviewService review, GovExtentService extents) {
        this.gov = gov;
        this.matcher = matcher;
        this.importer = importer;
        this.bulk = bulk;
        this.undo = undo;
        this.places = places;
        this.contexts = contexts;
        this.evidence = evidence;
        this.review = review;
        this.extents = extents;
    }

    @GetMapping("/status")
    public GovStatus status() {
        return new GovStatus(gov.isEnabled(), gov.attribution());
    }

    @GetMapping("/search")
    @Operation(summary = "Orte im GOV suchen (mit Cache-Rückfall)")
    public GovSearchResponse search(@RequestParam String q, @RequestParam(defaultValue = "10") int limit) {
        var r = gov.search(q, Math.min(limit, 30));
        return new GovSearchResponse(r.hits(), r.enabled(), r.available(), r.message(), r.fromStaleCache(), gov.attribution());
    }

    @GetMapping("/objects/{govId}")
    @Operation(summary = "GOV-Objekt abrufen (Namen, Typen, Zugehörigkeiten)")
    public GovObject object(@PathVariable String govId) {
        return gov.getObject(govId).orElseThrow(() -> new NotFoundException("GOV-Objekt", govId));
    }

    @GetMapping("/objects/{govId}/extent")
    @Operation(summary = "Lage bzw. ungefähre Fläche eines GOV-Objekts für die Karte (ändert nichts)",
            description = "OWN = eigene Koordinaten, MEMBERS = Umriss der zugehörigen Orte (keine amtliche Grenze), "
                    + "PARENT = nur die Lage des übergeordneten Objekts ist bekannt, UNKNOWN = nicht verortbar.")
    public GovExtentService.Extent extent(@PathVariable String govId) {
        return extents.extent(govId);
    }

    @GetMapping("/objects/{govId}/historical-context")
    @Operation(summary = "Datumsbezogene historische Abfrage direkt auf GOV-Daten")
    public HistoricalContextDto context(@PathVariable String govId, @RequestParam(required = false) String date) {
        GenealogicalDate d = GenealogicalDate.parse(date);
        LocalDate qe = null;
        LocalDate ql = null;
        if (d != null && d.parsed()) {
            qe = d.earliest() != null ? d.earliest() : d.latest();
            ql = d.latest() != null ? d.latest() : d.earliest();
        }
        gov.getObject(govId).orElseThrow(() -> new NotFoundException("GOV-Objekt", govId));
        PlaceContext c = PlaceResolver.resolve(new GovPlaceGraph(gov), govId, qe, ql, LocalDate.now());
        return PlaceController.toDto(null, date, c);
    }

    // ------------------------------------------------------------------ einzelner Ort

    @PostMapping("/places/{placeId}/match")
    @Operation(summary = "Passendes GOV-Objekt zu einem vorhandenen Ort suchen",
            description = "Es wird nichts verändert. MATCHED = sicher bestimmt, AMBIGUOUS = Kandidaten zur Auswahl, NOT_FOUND.")
    public Match match(@PathVariable UUID placeId) {
        var own = evidence.evidence(placeId);
        return matcher.match(own.leaf(), own.parents(), true);
    }

    @PostMapping("/places/{placeId}/apply")
    @Operation(summary = "Ort mit allen Informationen eines GOV-Objekts anreichern",
            description = "Ergänzt historische Namen, Verwaltungszugehörigkeiten mit Zeiträumen, Ortstyp, Koordinaten, GOV-ID und Quelle; vorhandene Angaben bleiben unverändert.")
    public PlaceDto apply(@PathVariable UUID placeId, @Valid @RequestBody ApplyRequest in) {
        importer.enrichPlace(placeId, in.govId().strip());
        review.markConfirmed(placeId);
        return places.get(placeId);
    }

    // ------------------------------------------------------------------ alle Orte

    @PostMapping("/bulk")
    @ResponseStatus(HttpStatus.ACCEPTED)
    @Operation(summary = "Sammelabgleich (Hintergrundauftrag): standardmäßig nur ungeprüfte Orte mit Ereignissen")
    public GovBulkService.JobView startBulk(@Valid @RequestBody BulkRequest in) {
        return bulk.start(in.treeId(), in.mode() == null ? PlaceReviewService.BulkMode.NEW : in.mode());
    }

    @PostMapping("/unlink")
    @Operation(summary = "GOV-Zuordnungen zurücknehmen",
            description = "Entfernt GOV-Kennung sowie GOV-Namen, -Zugehörigkeiten und -Koordinaten von GEDCOM-/manuellen Orten (ein Ort oder alle "
                    + "eines Stammbaums). Manuell oder aus GEDCOM stammende Angaben bleiben erhalten.")
    public GovUndoService.UndoResult unlink(@Valid @RequestBody UndoRequest in) {
        return undo.undo(in.treeId(), in.placeId(), Boolean.TRUE.equals(in.includeConfirmed()));
    }

    public record ReclassifyResult(int changed) {
    }

    @PostMapping("/reclassify")
    @Operation(summary = "Als Verwaltung gespeicherte Gerichts- und Kirchenzugehörigkeiten richtig einordnen")
    public ReclassifyResult reclassify(@Valid @RequestBody BulkRequest in) {
        return new ReclassifyResult(importer.reclassifyAffiliations(in.treeId()));
    }

    @de.vornfahren.account.OwnerOnly
    @GetMapping("/bulk/latest")
    public ResponseEntity<GovBulkService.JobView> latest(@RequestParam UUID treeId) {
        var v = bulk.latest(treeId);
        return v == null ? ResponseEntity.noContent().build() : ResponseEntity.ok(v);
    }

    @de.vornfahren.account.OwnerOnly
    @GetMapping("/bulk/{id}")
    public GovBulkService.JobView bulkStatus(@PathVariable UUID id) {
        return bulk.get(id);
    }

    @PostMapping("/bulk/{id}/cancel")
    public GovBulkService.JobView cancelBulk(@PathVariable UUID id) {
        return bulk.cancel(id);
    }
}
