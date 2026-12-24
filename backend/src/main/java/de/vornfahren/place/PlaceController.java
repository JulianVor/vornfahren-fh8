package de.vornfahren.place;

import de.vornfahren.place.PlaceDtos.*;
import de.vornfahren.place.resolve.PlaceContext;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/places")
@Tag(name = "Orte", description = "Historische Ortsverwaltung")
public class PlaceController {

    private final PlaceService service;
    private final PlaceSearchService search;
    private final PlaceContextService contexts;

    private final PlaceOverviewService overview;

    public PlaceController(PlaceService service, PlaceSearchService search, PlaceContextService contexts,
                           PlaceOverviewService overview) {
        this.overview = overview;
        this.service = service;
        this.search = search;
        this.contexts = contexts;
    }

    @GetMapping
    @Operation(summary = "Orte eines Stammbaums auflisten/suchen")
    public List<PlaceListItem> list(@RequestParam UUID treeId, @RequestParam(required = false) String q,
                                    @RequestParam(defaultValue = "100") int limit) {
        return service.list(treeId, q, Math.min(limit, 500));
    }

    @GetMapping("/overview")
    @Operation(summary = "Ortsliste seitenweise, meistgenutzte zuerst",
            description = "Ohne includeGovLevels werden vom GOV angelegte Verwaltungsebenen ohne eigene Ereignisse ausgeblendet.")
    public de.vornfahren.common.web.PageDto<PlaceOverviewService.OverviewItem> overview(@RequestParam UUID treeId,
            @RequestParam(required = false) String q, @RequestParam(defaultValue = "false") boolean includeGovLevels,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "50") int size) {
        return overview.page(treeId, q, includeGovLevels, Math.max(0, page), Math.min(Math.max(1, size), 200));
    }

    @GetMapping("/types")
    @Operation(summary = "Ortstypen")
    public List<PlaceTypeDto> types() {
        return service.placeTypes();
    }

    @GetMapping("/search")
    @Operation(summary = "Ortsvorschläge zu einer Eingabe (optional bezogen auf ein Datum)",
            description = "date: Ereignisdatum (z. B. 1854 oder 1854-06-12). Liefert lokale Orte und - falls GOV erreichbar ist - GOV-Kandidaten.")
    public PlaceSearchResponse search(@RequestParam UUID treeId, @RequestParam String q,
                                      @RequestParam(required = false) String date,
                                      @RequestParam(defaultValue = "10") int limit,
                                      @RequestParam(defaultValue = "true") boolean includeGov) {
        return search.search(treeId, q, date, Math.min(limit, 30), includeGov);
    }

    @GetMapping("/{id}")
    public PlaceDto get(@PathVariable UUID id) {
        return service.get(id);
    }

    @GetMapping("/{id}/historical-context")
    @Operation(summary = "Historischer Kontext eines Ortes zu einem Datum",
            description = "Name zum Zeitpunkt, belegte Zugehörigkeitskette, heutige Bezeichnung und Gewissheit. Ohne Datum nur die heutige Sicht.")
    public HistoricalContextDto historicalContext(@PathVariable UUID id, @RequestParam(required = false) String date) {
        PlaceContext c = contexts.context(id, date);
        return toDto(id, date, c);
    }

    public static HistoricalContextDto toDto(UUID id, String date, PlaceContext c) {
        return new HistoricalContextDto(id, date, c.historicalName(), c.nameEvidence(), c.historicalLabel(),
                c.historicalChain().stream().map(l -> new ContextLinkDto(l.placeId(), l.name(), l.typeCode(), l.kind(),
                        l.evidence(), l.confidence())).toList(),
                c.modernName(), c.modernLabel(), c.hasHistoricalData(), c.certainty(), c.conflicts(), c.notes());
    }
}
