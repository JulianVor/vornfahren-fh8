package de.vornfahren.place;

import de.vornfahren.common.date.GenealogicalDate;
import de.vornfahren.gov.GovGateway.GovSearchHit;
import de.vornfahren.gov.GovPlaceGraph;
import de.vornfahren.gov.GovService;
import de.vornfahren.gov.GovUnavailableException;
import de.vornfahren.place.PlaceDtos.PlaceCandidateDto;
import de.vornfahren.place.PlaceDtos.PlaceSearchResponse;
import de.vornfahren.place.resolve.PlaceContext;
import de.vornfahren.place.resolve.PlaceResolver;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Ortsvorschlaege zu einer Eingabe, bezogen auf ein Ereignisdatum: lokale Orte zuerst, danach GOV-Kandidaten
 * (falls verfuegbar). Mehrdeutige Namen liefern mehrere Kandidaten - die Auswahl trifft der Benutzer.
 */
@Service
@Transactional(readOnly = true)
public class PlaceSearchService {

    private final PlaceRepository places;
    private final PlaceNameRepository names;
    private final PlaceTypeRepository types;
    private final PlaceContextService contexts;
    private final GovService gov;

    private final PlaceOverviewService overview;

    public PlaceSearchService(PlaceRepository places, PlaceNameRepository names, PlaceTypeRepository types,
                              PlaceContextService contexts, GovService gov, PlaceOverviewService overview) {
        this.overview = overview;
        this.places = places;
        this.names = names;
        this.types = types;
        this.contexts = contexts;
        this.gov = gov;
    }

    public PlaceSearchResponse search(UUID treeId, String query, String dateText, int limit, boolean includeGov) {
        String q = query == null ? "" : query.strip();
        if (q.length() < 2) {
            return new PlaceSearchResponse(List.of(), gov.isEnabled(), gov.isEnabled(), null, gov.attribution());
        }
        LocalDate qe = null;
        LocalDate ql = null;
        GenealogicalDate d = GenealogicalDate.parse(dateText);
        if (d != null && d.parsed()) {
            qe = d.earliest() != null ? d.earliest() : d.latest();
            ql = d.latest() != null ? d.latest() : d.earliest();
        }
        Map<String, String> typeLabels = types.findAll().stream().collect(Collectors.toMap(PlaceType::getCode, PlaceType::getLabelDe));
        String qLower = q.toLowerCase(Locale.ROOT);

        Set<UUID> helpers = overview.helperIds(treeId);
        Map<UUID, Integer> usage = overview.eventCounts(treeId);
        List<UUID> ids = places.searchIdsByName(treeId, q).stream().filter(id -> !helpers.contains(id)).toList();
        Map<UUID, Place> byId = places.findAllById(ids).stream().collect(Collectors.toMap(Place::getId, Function.identity()));
        List<PlaceCandidateDto> local = new ArrayList<>();
        for (UUID id : ids) {
            Place p = byId.get(id);
            if (p == null) {
                continue;
            }
            PlaceContext ctx = contexts.context(id, qe, ql);
            var allNames = names.findByPlaceId(id);
            String matched = allNames.stream().map(PlaceName::getName)
                    .filter(n -> n.toLowerCase(Locale.ROOT).contains(qLower)).findFirst().orElse(ctx.modernName());
            local.add(candidate("LOCAL", id, null, ctx.modernName(), matched, p.getTypeCode(), typeLabels, ctx, true));
        }
        // passende Schreibweise zuerst, darunter die meistgenutzten eigenen Orte
        local.sort(Comparator.comparingInt((PlaceCandidateDto c) -> rank(c.matchedName(), qLower))
                .thenComparing(c -> -usage.getOrDefault(c.placeId(), 0))
                .thenComparing(PlaceCandidateDto::modernLabel, String.CASE_INSENSITIVE_ORDER));

        List<PlaceCandidateDto> all = new ArrayList<>(local.stream().limit(limit).toList());
        boolean govEnabled = gov.isEnabled();
        boolean govAvailable = govEnabled;
        String govMessage = null;
        if (includeGov) {
            var result = gov.search(q, 10);
            govEnabled = result.enabled();
            govAvailable = result.available();
            govMessage = result.message();
            for (GovSearchHit hit : result.hits()) {
                if (all.size() >= limit + 8) {
                    break;
                }
                // nur ueberspringen, wenn ein sichtbarer eigener Ort mit dieser Kennung oben steht (sonst waere er unerreichbar)
                if (places.findByExternalIdentifier(treeId, PlaceExternalIdentifier.SYSTEM_GOV, hit.govId()).stream().anyMatch(ids::contains)) {
                    continue; // bereits lokal uebernommen -> steht oben als lokaler Ort
                }
                try {
                    PlaceContext ctx = PlaceResolver.resolve(new GovPlaceGraph(gov), hit.govId(), qe, ql, LocalDate.now());
                    String type = new GovPlaceGraph(gov).typeCode(hit.govId());
                    all.add(candidate("GOV", null, hit.govId(), hit.name(), hit.name(), type, typeLabels, ctx, false));
                } catch (GovUnavailableException e) {
                    all.add(new PlaceCandidateDto("GOV", null, hit.govId(), hit.name(), hit.name(), null, null, null,
                            hit.name(), PlaceContext.Certainty.UNKNOWN, false, false,
                            List.of("Details derzeit nicht abrufbar (GOV nicht erreichbar).")));
                    govAvailable = false;
                }
            }
        }
        return new PlaceSearchResponse(all, govEnabled, govAvailable, govMessage, gov.attribution());
    }

    private static int rank(String name, String qLower) {
        String n = name.toLowerCase(Locale.ROOT);
        return n.equals(qLower) ? 0 : n.startsWith(qLower) ? 1 : 2;
    }

    private static PlaceCandidateDto candidate(String source, UUID placeId, String govId, String name, String matched,
                                               String typeCode, Map<String, String> typeLabels, PlaceContext ctx, boolean imported) {
        return new PlaceCandidateDto(source, placeId, govId, name, matched, typeCode,
                typeCode == null ? null : typeLabels.get(typeCode), ctx.historicalLabel(), ctx.modernLabel(),
                ctx.certainty(), ctx.hasHistoricalData(), imported, ctx.notes());
    }
}
