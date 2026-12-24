package de.vornfahren.gov;

import de.vornfahren.common.web.NotFoundException;
import de.vornfahren.place.PlaceAffiliation;
import de.vornfahren.place.PlaceAffiliationRepository;
import de.vornfahren.place.PlaceContextService;
import de.vornfahren.place.PlaceEnums;
import de.vornfahren.place.PlaceName;
import de.vornfahren.place.PlaceNameRepository;
import de.vornfahren.place.PlaceRepository;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Die <em>eigenen</em> Angaben zu einem Ort: Name und uebergeordnete Orte aus GEDCOM bzw. manueller Erfassung. Alles, was
 * erst durch eine GOV-Zuordnung hinzugekommen ist, zaehlt nicht als Beleg - sonst wuerde sich der Abgleich selbst
 * bestaetigen und das Ergebnis von der Reihenfolge abhaengen.
 */
@Service
@Transactional(readOnly = true)
public class GovEvidenceService {

    private static final int MAX_DEPTH = 8;

    public record Evidence(String leaf, List<String> parents) {
        /** z. B. "Harburg · Hamburg · Germany" */
        public String path() {
            List<String> all = new ArrayList<>();
            all.add(leaf);
            all.addAll(parents);
            return String.join(" · ", all);
        }
    }

    private final PlaceRepository places;
    private final PlaceNameRepository names;
    private final PlaceAffiliationRepository affiliations;
    private final PlaceContextService contexts;

    public GovEvidenceService(PlaceRepository places, PlaceNameRepository names, PlaceAffiliationRepository affiliations,
                              PlaceContextService contexts) {
        this.places = places;
        this.names = names;
        this.affiliations = affiliations;
        this.contexts = contexts;
    }

    public Evidence evidence(UUID placeId) {
        if (!places.existsById(placeId)) {
            throw new NotFoundException("Ort", placeId);
        }
        String leaf = ownName(placeId).orElseGet(() -> contexts.context(placeId, null, null).modernName());
        List<String> parents = new ArrayList<>();
        Set<UUID> seen = new HashSet<>();
        UUID current = placeId;
        for (int depth = 0; depth < MAX_DEPTH && seen.add(current); depth++) {
            // bei mehreren eigenen Zugehoerigkeiten die heutige bzw. juengste (ohne Ende zuerst)
            Optional<PlaceAffiliation> next = affiliations.findByPlaceId(current).stream()
                    .filter(a -> a.getOrigin() != PlaceEnums.Origin.GOV)
                    .min(Comparator.comparingInt((PlaceAffiliation a) -> a.getPeriod() == null || a.getPeriod().getEndText() == null ? 0 : 1)
                            .thenComparing(a -> a.getPeriod() == null || a.getPeriod().getStartText() == null ? "" : a.getPeriod().getStartText(),
                                    Comparator.reverseOrder())
                            .thenComparing(a -> a.getId().toString()));
            if (next.isEmpty()) {
                break;
            }
            current = next.get().getParentPlaceId();
            UUID parent = current;
            ownName(parent).or(() -> names.findByPlaceId(parent).stream().map(PlaceName::getName).sorted().findFirst()).ifPresent(parents::add);
        }
        return new Evidence(leaf, parents);
    }

    private Optional<String> ownName(UUID placeId) {
        return names.findByPlaceId(placeId).stream()
                .filter(n -> n.getOrigin() != PlaceEnums.Origin.GOV)
                .sorted(Comparator.comparing((PlaceName n) -> n.getId().toString()))
                .map(PlaceName::getName).findFirst();
    }
}
