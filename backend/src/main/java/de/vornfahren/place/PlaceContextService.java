package de.vornfahren.place;

import de.vornfahren.common.date.GenealogicalDate;
import de.vornfahren.place.resolve.PlaceContext;
import de.vornfahren.place.resolve.PlaceResolver;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Datumsbezogene Aufloesung lokaler Orte (historische und heutige Sicht). */
@Service
@Transactional(readOnly = true)
public class PlaceContextService {

    private final PlaceRepository places;
    private final PlaceNameRepository names;
    private final PlaceAffiliationRepository affiliations;

    public PlaceContextService(PlaceRepository places, PlaceNameRepository names, PlaceAffiliationRepository affiliations) {
        this.places = places;
        this.names = names;
        this.affiliations = affiliations;
    }

    public PlaceContext context(UUID placeId, LocalDate earliest, LocalDate latest) {
        LocalDate qe = earliest != null ? earliest : latest;
        LocalDate ql = latest != null ? latest : earliest;
        return PlaceResolver.resolve(new DbPlaceGraph(places, names, affiliations), placeId.toString(), qe, ql,
                LocalDate.now());
    }

    /** Anfragedatum als Text ("1854-06-12", "1854", "12.03.1854", "um 1854"). Leer/unbekannt -> ohne Datum. */
    public PlaceContext context(UUID placeId, String dateText) {
        GenealogicalDate d = GenealogicalDate.parse(dateText);
        if (d == null || !d.parsed()) {
            return context(placeId, null, null);
        }
        return context(placeId, d.earliest(), d.latest());
    }
}
