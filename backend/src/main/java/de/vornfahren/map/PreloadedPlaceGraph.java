package de.vornfahren.map;

import de.vornfahren.common.date.FuzzyPeriod;
import de.vornfahren.place.Place;
import de.vornfahren.place.PlaceAffiliation;
import de.vornfahren.place.PlaceAffiliationRepository;
import de.vornfahren.place.PlaceName;
import de.vornfahren.place.PlaceNameRepository;
import de.vornfahren.place.PlaceRepository;
import de.vornfahren.place.resolve.PlaceGraph;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * PlaceGraph, der Namen, Zugehoerigkeiten und Ortstypen einer Menge von Orten samt aller uebergeordneten Orte in wenigen
 * Abfragen vorab laedt (statt je Ereignis einzeln nachzuladen) - Grundlage fuer die Kartenfunktionen.
 */
public final class PreloadedPlaceGraph implements PlaceGraph {

    private static final int CHUNK = 1000;
    private static final int MAX_DEPTH = 12;

    private final Map<String, List<NameEntry>> names = new HashMap<>();
    private final Map<String, List<AffiliationEntry>> affiliations = new HashMap<>();
    private final Map<String, String> types = new HashMap<>();
    private final Map<UUID, Place> places = new HashMap<>();

    private PreloadedPlaceGraph() {
    }

    public static PreloadedPlaceGraph load(Collection<UUID> startIds, PlaceRepository placeRepo, PlaceNameRepository nameRepo,
                                           PlaceAffiliationRepository affRepo) {
        PreloadedPlaceGraph g = new PreloadedPlaceGraph();
        Set<UUID> known = new HashSet<>();
        Set<UUID> frontier = new HashSet<>(startIds);
        for (int depth = 0; depth < MAX_DEPTH && !frontier.isEmpty(); depth++) {
            known.addAll(frontier);
            Set<UUID> next = new HashSet<>();
            for (List<UUID> part : chunks(frontier)) {
                for (PlaceAffiliation a : affRepo.findByPlaceIdIn(part)) {
                    g.affiliations.computeIfAbsent(a.getPlaceId().toString(), k -> new ArrayList<>())
                            .add(new AffiliationEntry(a.getId().toString(), a.getParentPlaceId().toString(), a.getKind(), a.getValidity(),
                                    a.getPeriod() == null ? new FuzzyPeriod() : a.getPeriod(), a.getConfidence()));
                    if (!known.contains(a.getParentPlaceId())) {
                        next.add(a.getParentPlaceId());
                    }
                }
                for (PlaceName n : nameRepo.findByPlaceIdIn(part)) {
                    g.names.computeIfAbsent(n.getPlaceId().toString(), k -> new ArrayList<>())
                            .add(new NameEntry(n.getId().toString(), n.getName(), n.getLanguage(), n.getNameType(), n.getValidity(),
                                    n.getPeriod() == null ? new FuzzyPeriod() : n.getPeriod(), n.getConfidence()));
                }
                for (Place p : placeRepo.findAllById(part)) {
                    g.places.put(p.getId(), p);
                    g.types.put(p.getId().toString(), p.getTypeCode());
                }
            }
            frontier = next;
        }
        return g;
    }

    private static List<List<UUID>> chunks(Collection<UUID> ids) {
        List<UUID> all = new ArrayList<>(ids);
        List<List<UUID>> out = new ArrayList<>();
        for (int i = 0; i < all.size(); i += CHUNK) {
            out.add(all.subList(i, Math.min(all.size(), i + CHUNK)));
        }
        return out;
    }

    public Place place(UUID id) {
        return places.get(id);
    }

    @Override
    public List<NameEntry> names(String nodeId) {
        return names.getOrDefault(nodeId, List.of());
    }

    @Override
    public List<AffiliationEntry> affiliations(String nodeId) {
        return affiliations.getOrDefault(nodeId, List.of());
    }

    @Override
    public String typeCode(String nodeId) {
        return types.get(nodeId);
    }
}
