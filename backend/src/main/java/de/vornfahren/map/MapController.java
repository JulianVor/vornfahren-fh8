package de.vornfahren.map;

import de.vornfahren.event.EventType;
import de.vornfahren.map.MapDtos.MapEventsDto;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/trees/{treeId}/map")
@Tag(name = "Karte", description = "Lebensstationen und Familienlandkarte")
public class MapController {

    private final MapService service;
    private final BranchMapService branchService;

    public MapController(MapService service, BranchMapService branchService) {
        this.service = service;
        this.branchService = branchService;
    }

    @GetMapping("/branches")
    @Operation(summary = "Familienzweige: Vorfahrenlinien einer Person mit je einem Ort pro Vorfahr",
            description = "depth = 2 (Eltern), 4 (Großeltern, Standard) oder 8 (Urgroßeltern) als Zweigbeginn. Je Vorfahr der erste Ort mit "
                    + "Koordinaten aus Geburt, Taufe, Wohnort, Heirat, Tod, Bestattung; fehlende Koordinaten werden nie geschätzt, sondern genannt.")
    public BranchMapService.BranchMap branches(@PathVariable UUID treeId, @RequestParam UUID rootId,
                                               @RequestParam(defaultValue = "4") int depth) {
        return branchService.branches(treeId, rootId, depth);
    }

    @GetMapping("/events")
    @Operation(summary = "Ereignisse eines Stammbaums für die Familienlandkarte",
            description = "Nur Ereignisse, deren Ort Koordinaten hat, zusammengefasst je Ort. Alle Filter werden serverseitig angewendet und sind "
                    + "kombinierbar. scope: ALL (ganzer Stammbaum), PERSON (nur diese Person und ihre Familien), ANCESTORS bzw. DESCENDANTS "
                    + "(Vorfahren/Nachkommen einschließlich der Person selbst; personId erforderlich). Mit Zeitfilter werden Ereignisse ohne Datum "
                    + "ausgeblendet. bbox = minLon,minLat,maxLon,maxLat. withoutCoordinates zählt Ereignisse mit Ortsangabe, aber ohne Koordinaten.")
    public MapEventsDto events(@PathVariable UUID treeId,
                               @RequestParam(required = false) UUID personId,
                               @RequestParam(defaultValue = "ALL") MapService.Scope scope,
                               @RequestParam(required = false) Integer fromYear,
                               @RequestParam(required = false) Integer toYear,
                               @Parameter(description = "Kommagetrennte Ereignistypen, z. B. BIRT,DEAT") @RequestParam(required = false) List<EventType> eventTypes,
                               @Parameter(description = "minLon,minLat,maxLon,maxLat") @RequestParam(required = false) String bbox) {
        Set<EventType> types = eventTypes == null || eventTypes.isEmpty() ? Set.of() : EnumSet.copyOf(eventTypes);
        return service.events(treeId, new MapService.Filter(scope, personId, fromYear, toYear, types, MapService.parseBbox(bbox)));
    }
}
