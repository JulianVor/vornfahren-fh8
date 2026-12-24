package de.vornfahren.gedcom;

import de.vornfahren.common.date.FuzzyPeriod;
import de.vornfahren.gedcom.GedcomModel.Coordinates;
import de.vornfahren.place.Place;
import de.vornfahren.place.PlaceAffiliation;
import de.vornfahren.place.PlaceAffiliationRepository;
import de.vornfahren.place.PlaceEnums;
import de.vornfahren.place.PlaceName;
import de.vornfahren.place.PlaceNameRepository;
import de.vornfahren.place.PlaceRepository;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Legt aus GEDCOM-Ortstexten ("Neugraben, Harburg, Hamburg, Deutschland") lokale Orte samt Hierarchie an.
 * Wichtig fuer die historische Korrektheit: die im Text genannte Hierarchie ist eine UNDATIERTE, UNGEPRUEFTE
 * Angabe (Herkunft GEDCOM_IMPORT, Vertrauen UNVERIFIED). Sie wird nie als historische Zugehoerigkeit zu einem
 * Zeitpunkt behandelt; der Originaltext bleibt am Ereignis erhalten.
 */
final class GedcomPlaceResolver {

    private final UUID treeId;
    private final EntityManager em;
    private final Map<String, UUID> byKey = new HashMap<>();
    /** je Ort die erste in der Datei genannte Koordinate */
    private final Map<UUID, Coordinates> fileCoordinates = new LinkedHashMap<>();

    GedcomPlaceResolver(UUID treeId, EntityManager em, PlaceRepository places, PlaceNameRepository names,
                        PlaceAffiliationRepository affiliations) {
        this.treeId = treeId;
        this.em = em;
        preload(places, names, affiliations);
    }

    /** Frueher importierte Orte wiederverwenden (gleicher Name + gleiche Textkette), damit keine Duplikate entstehen. */
    private void preload(PlaceRepository places, PlaceNameRepository names, PlaceAffiliationRepository affiliations) {
        List<Place> existing = places.findByTreeIdAndOrigin(treeId, PlaceEnums.Origin.GEDCOM_IMPORT);
        if (existing.isEmpty()) {
            return;
        }
        List<UUID> ids = existing.stream().map(Place::getId).toList();
        Map<UUID, String> nameOf = new HashMap<>();
        // nur die Angaben aus der Datei selbst: ein spaeter ergaenzter GOV-Name oder -Uebergeordneter darf den Ort nicht unauffindbar machen
        names.findByPlaceIdIn(ids).stream().filter(n -> n.getOrigin() == PlaceEnums.Origin.GEDCOM_IMPORT)
                .forEach(n -> nameOf.putIfAbsent(n.getPlaceId(), n.getName()));
        Map<UUID, UUID> parentOf = new HashMap<>();
        affiliations.findByPlaceIdIn(ids).stream().filter(a -> a.getOrigin() == PlaceEnums.Origin.GEDCOM_IMPORT)
                .forEach(a -> parentOf.putIfAbsent(a.getPlaceId(), a.getParentPlaceId()));
        PlaceChains.keys(ids, nameOf, parentOf).forEach((id, key) -> byKey.putIfAbsent(key, id));
    }

    /** @return ID des Ortes zur Textangabe, oder null bei leerem Text. */
    UUID resolve(String text, Coordinates coordinates) {
        if (text == null || text.isBlank()) {
            return null;
        }
        List<String> parts = new ArrayList<>();
        for (String p : text.split(",")) {
            if (!p.isBlank()) {
                parts.add(p.strip());
            }
        }
        if (parts.isEmpty()) {
            return null;
        }
        UUID parentId = null;
        UUID leaf = null;
        for (int i = parts.size() - 1; i >= 0; i--) {
            List<String> chain = parts.subList(i, parts.size());
            String key = PlaceChains.key(chain);
            UUID id = byKey.get(key);
            if (id == null) {
                Place p = new Place();
                p.setTreeId(treeId);
                p.setOrigin(PlaceEnums.Origin.GEDCOM_IMPORT);
                if (i == 0 && coordinates != null) {
                    p.setLatitude(round(coordinates.lat()));
                    p.setLongitude(round(coordinates.lon()));
                }
                em.persist(p);
                PlaceName n = new PlaceName();
                n.setPlaceId(p.getId());
                n.setName(parts.get(i));
                n.setValidity(PlaceEnums.Validity.UNDATED);
                n.setOrigin(PlaceEnums.Origin.GEDCOM_IMPORT);
                n.setConfidence(PlaceEnums.Confidence.UNVERIFIED);
                n.setPeriod(new FuzzyPeriod());
                em.persist(n);
                if (parentId != null) {
                    PlaceAffiliation a = new PlaceAffiliation();
                    a.setPlaceId(p.getId());
                    a.setParentPlaceId(parentId);
                    a.setKind(PlaceEnums.AffiliationKind.ADMINISTRATIVE);
                    a.setValidity(PlaceEnums.Validity.UNDATED);
                    a.setOrigin(PlaceEnums.Origin.GEDCOM_IMPORT);
                    a.setConfidence(PlaceEnums.Confidence.UNVERIFIED);
                    a.setNote("Aus dem GEDCOM-Ortstext übernommen, ohne Zeitbezug und nicht geprüft.");
                    a.setPeriod(new FuzzyPeriod());
                    em.persist(a);
                }
                id = p.getId();
                byKey.put(key, id);
            }
            parentId = id;
            leaf = id;
        }
        if (coordinates != null && coordinates.lat() != null && coordinates.lon() != null) {
            fileCoordinates.putIfAbsent(leaf, coordinates);
        }
        return leaf;
    }

    Map<UUID, Coordinates> fileCoordinates() {
        return fileCoordinates;
    }

    int createdPlaces() {
        return byKey.size();
    }

    private static BigDecimal round(Double d) {
        return d == null ? null : BigDecimal.valueOf(d).setScale(6, RoundingMode.HALF_UP);
    }
}
