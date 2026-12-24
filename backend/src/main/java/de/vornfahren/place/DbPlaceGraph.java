package de.vornfahren.place;

import de.vornfahren.place.resolve.PlaceGraph;
import java.util.List;
import java.util.UUID;

/** PlaceGraph auf Basis der lokalen Datenbank. */
public class DbPlaceGraph implements PlaceGraph {

    private final PlaceRepository places;
    private final PlaceNameRepository names;
    private final PlaceAffiliationRepository affiliations;

    public DbPlaceGraph(PlaceRepository places, PlaceNameRepository names, PlaceAffiliationRepository affiliations) {
        this.places = places;
        this.names = names;
        this.affiliations = affiliations;
    }

    @Override
    public List<NameEntry> names(String nodeId) {
        return names.findByPlaceId(UUID.fromString(nodeId)).stream()
                .map(n -> new NameEntry(n.getId().toString(), n.getName(), n.getLanguage(), n.getNameType(),
                        n.getValidity(), n.getPeriod(), n.getConfidence()))
                .toList();
    }

    @Override
    public List<AffiliationEntry> affiliations(String nodeId) {
        return affiliations.findByPlaceId(UUID.fromString(nodeId)).stream()
                .map(a -> new AffiliationEntry(a.getId().toString(), a.getParentPlaceId().toString(), a.getKind(),
                        a.getValidity(), a.getPeriod(), a.getConfidence()))
                .toList();
    }

    @Override
    public String typeCode(String nodeId) {
        return places.findById(UUID.fromString(nodeId)).map(Place::getTypeCode).orElse(null);
    }
}
