package de.vornfahren.map;

import de.vornfahren.map.MapDtos.PlaceInfoDto;
import de.vornfahren.place.Place;
import de.vornfahren.place.PlaceAffiliationRepository;
import de.vornfahren.place.PlaceNameRepository;
import de.vornfahren.place.PlaceRepository;
import de.vornfahren.place.PlaceSource;
import de.vornfahren.place.PlaceSourceRepository;
import de.vornfahren.place.resolve.PlaceContext;
import de.vornfahren.place.resolve.PlaceResolver;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Historischer und heutiger Ortskontext fuer die Karten. Nutzt ausschliesslich lokale Daten (inkl. bereits uebernommener
 * GOV-Daten) und die vorhandene {@link PlaceResolver}-Logik: Es wird nie live beim GOV nachgefragt, und es werden keine
 * Zugehoerigkeiten erfunden - ohne bekanntes Ereignisdatum gibt es nur die heutige Sicht.
 */
@Service
@Transactional(readOnly = true)
public class HistoricalContextService {

    private final PlaceRepository places;
    private final PlaceNameRepository names;
    private final PlaceAffiliationRepository affiliations;
    private final PlaceSourceRepository sources;

    private final JdbcClient jdbc;

    public HistoricalContextService(PlaceRepository places, PlaceNameRepository names, PlaceAffiliationRepository affiliations,
                                    PlaceSourceRepository sources, JdbcClient jdbc) {
        this.jdbc = jdbc;
        this.places = places;
        this.names = names;
        this.affiliations = affiliations;
        this.sources = sources;
    }

    /** Laedt alle benoetigten Ortsdaten gebuendelt; die Sitzung ist nur innerhalb einer Anfrage zu verwenden. */
    public Session open(Collection<UUID> placeIds) {
        var graph = PreloadedPlaceGraph.load(placeIds, places, names, affiliations);
        Map<UUID, List<String>> src = new HashMap<>();
        List<UUID> ids = new ArrayList<>(placeIds);
        for (int i = 0; i < ids.size(); i += 1000) {
            for (PlaceSource s : sources.findByPlaceIdIn(ids.subList(i, Math.min(ids.size(), i + 1000)))) {
                String text = first(s.getAttribution(), s.getReference(), s.getUrl());
                if (text != null) {
                    src.computeIfAbsent(s.getPlaceId(), k -> new ArrayList<>()).add(text);
                }
            }
        }
        return new Session(graph, src, positions(ids));
    }

    /** Lage je Ort, ersatzweise aus dem GOV (Sicht place_positions). */
    private Map<UUID, Position> positions(List<UUID> ids) {
        Map<UUID, Position> positions = new HashMap<>();
        for (int i = 0; i < ids.size(); i += 1000) {
            jdbc.sql("SELECT id, latitude, longitude, from_gov FROM place_positions WHERE id IN (:ids) AND latitude IS NOT NULL AND longitude IS NOT NULL")
                    .param("ids", ids.subList(i, Math.min(ids.size(), i + 1000)))
                    .query((rs, n) -> {
                        positions.put(rs.getObject("id", UUID.class),
                                new Position(rs.getDouble("latitude"), rs.getDouble("longitude"), rs.getBoolean("from_gov")));
                        return 0;
                    }).list();
        }
        return positions;
    }

    private record Position(double latitude, double longitude, boolean fromGov) {
    }

    private static String first(String... values) {
        for (String v : values) {
            if (v != null && !v.isBlank()) {
                return v.strip();
            }
        }
        return null;
    }

    public static final class Session {
        private final PreloadedPlaceGraph graph;
        private final Map<UUID, List<String>> sources;
        private final Map<String, PlaceContext> memo = new HashMap<>();

        private final Map<UUID, Position> positions;

        private Session(PreloadedPlaceGraph graph, Map<UUID, List<String>> sources, Map<UUID, Position> positions) {
            this.positions = positions;
            this.graph = graph;
            this.sources = sources;
        }

        public Place place(UUID id) {
            return graph.place(id);
        }

        /** Kontext zum Ereigniszeitraum; earliest/latest beide null = nur heutige Sicht. */
        public PlaceContext context(UUID placeId, LocalDate earliest, LocalDate latest) {
            LocalDate qe = earliest != null ? earliest : latest;
            LocalDate ql = latest != null ? latest : earliest;
            return memo.computeIfAbsent(placeId + "|" + qe + "|" + ql,
                    k -> PlaceResolver.resolve(graph, placeId.toString(), qe, ql, LocalDate.now()));
        }

        public PlaceInfoDto info(UUID placeId, String placeOriginal, LocalDate earliest, LocalDate latest) {
            if (placeId == null) {
                return null;
            }
            Place p = graph.place(placeId);
            PlaceContext c = context(placeId, earliest, latest);
            Position at = positions.get(placeId);
            return new PlaceInfoDto(placeId, c.modernName(), placeOriginal, at == null ? null : at.latitude(),
                    at == null ? null : at.longitude(), c.historicalName(), c.historicalLabel(), c.modernLabel(),
                    c.nameEvidence(), c.certainty(), c.hasHistoricalData(), c.notes(), p == null ? null : p.getOrigin(),
                    List.copyOf(new LinkedHashSet<>(sources.getOrDefault(placeId, List.of()))), at != null && at.fromGov());
        }
    }
}
