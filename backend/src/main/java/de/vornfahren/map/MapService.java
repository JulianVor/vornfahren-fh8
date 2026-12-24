package de.vornfahren.map;

import de.vornfahren.common.web.BusinessRuleException;
import de.vornfahren.common.web.NotFoundException;
import de.vornfahren.event.EventType;
import de.vornfahren.map.MapDtos.MapEventDto;
import de.vornfahren.map.MapDtos.MapEventsDto;
import de.vornfahren.map.MapDtos.MapPlaceDto;
import de.vornfahren.person.Person;
import de.vornfahren.person.PersonRepository;
import de.vornfahren.place.resolve.PlaceContext;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Familienlandkarte: alle Ereignisse eines Stammbaums, deren Ort Koordinaten hat, zusammengefasst je Ort. Personenbezug
 * (Vorfahren/Nachkommen), Ereignistyp, Zeitraum und Kartenausschnitt werden serverseitig in einer SQL-Abfrage gefiltert;
 * der historische Ortskontext kommt gebuendelt aus den lokalen Daten.
 */
@Service
@Transactional(readOnly = true)
public class MapService {

    public enum Scope { ALL, PERSON, ANCESTORS, DESCENDANTS }

    /** Obergrenze der gelieferten Ereignisse je Anfrage - darueber wird gekappt (truncated). */
    static final int MAX_EVENTS = 20000;
    /** Ereignisse je Ort in der Antwort (der Rest wird nur gezaehlt). */
    static final int MAX_EVENTS_PER_PLACE = 100;

    public record Filter(Scope scope, UUID personId, Integer fromYear, Integer toYear, Set<EventType> types, double[] bbox) {
    }

    private record Row(UUID eventId, EventType type, String dateOriginal, LocalDate earliest, LocalDate latest, UUID placeId,
                       double lat, double lon, boolean fromGov, UUID personId, String personIds, String personNames) {
    }

    private final JdbcClient jdbc;
    private final PersonRepository persons;
    private final HistoricalContextService context;

    public MapService(JdbcClient jdbc, PersonRepository persons, HistoricalContextService context) {
        this.jdbc = jdbc;
        this.persons = persons;
        this.context = context;
    }

    /** bbox = "minLon,minLat,maxLon,maxLat" (Kartenausschnitt). */
    public static double[] parseBbox(String bbox) {
        if (bbox == null || bbox.isBlank()) {
            return null;
        }
        try {
            double[] v = Arrays.stream(bbox.split(",")).mapToDouble(s -> Double.parseDouble(s.strip())).toArray();
            if (v.length != 4 || v[0] > v[2] || v[1] > v[3] || Math.abs(v[1]) > 90 || Math.abs(v[3]) > 90) {
                throw new IllegalArgumentException();
            }
            return v;
        } catch (RuntimeException e) {
            throw new BusinessRuleException("Ungültiger Kartenausschnitt (erwartet: minLon,minLat,maxLon,maxLat).");
        }
    }

    public MapEventsDto events(UUID treeId, Filter f) {
        if (f.scope() != Scope.ALL) {
            if (f.personId() == null) {
                throw new BusinessRuleException("Für diesen Bereich ist eine Person erforderlich.");
            }
            Person p = persons.findById(f.personId()).orElseThrow(() -> new NotFoundException("Person", f.personId()));
            if (!p.getTreeId().equals(treeId)) {
                throw new NotFoundException("Person im Stammbaum " + treeId, f.personId());
            }
        }
        if (f.fromYear() != null && f.toYear() != null && f.fromYear() > f.toYear()) {
            throw new BusinessRuleException("„Jahr von“ darf nicht nach „Jahr bis“ liegen.");
        }

        Query q = buildQuery(treeId, f);
        List<Row> rows = jdbc.sql(q.sql(MAX_EVENTS + 1, false)).params(q.params).query((rs, n) -> new Row(
                rs.getObject("id", UUID.class), EventType.valueOf(rs.getString("type")), rs.getString("date_original"),
                rs.getObject("date_earliest", LocalDate.class), rs.getObject("date_latest", LocalDate.class),
                rs.getObject("place_id", UUID.class), rs.getDouble("latitude"), rs.getDouble("longitude"), rs.getBoolean("from_gov"),
                rs.getObject("person_id", UUID.class), rs.getString("person_ids"), rs.getString("person_names"))).list();
        boolean truncated = rows.size() > MAX_EVENTS;
        if (truncated) {
            rows = rows.subList(0, MAX_EVENTS);
        }
        int withoutCoordinates = jdbc.sql(q.sql(0, true)).params(q.params).query(Integer.class).single();

        var session = context.open(rows.stream().map(Row::placeId).collect(java.util.stream.Collectors.toSet()));
        Map<UUID, List<Row>> byPlace = new LinkedHashMap<>();
        for (Row r : rows) {
            byPlace.computeIfAbsent(r.placeId(), k -> new ArrayList<>()).add(r);
        }
        Set<UUID> allPersons = new HashSet<>();
        List<MapPlaceDto> places = new ArrayList<>();
        for (var entry : byPlace.entrySet()) {
            List<Row> list = entry.getValue();
            list.sort(Comparator.comparing((Row r) -> r.earliest() != null ? r.earliest() : r.latest(), Comparator.nullsLast(Comparator.naturalOrder())));
            Set<UUID> placePersons = new HashSet<>();
            Set<String> historical = new LinkedHashSet<>();
            List<MapEventDto> dtos = new ArrayList<>();
            for (Row r : list) {
                List<UUID> ids = ids(r);
                placePersons.addAll(ids);
                PlaceContext c = session.context(r.placeId(), r.earliest(), r.latest());
                if (c.historicalLabel() != null) {
                    historical.add(c.historicalLabel());
                }
                if (dtos.size() < MAX_EVENTS_PER_PLACE) {
                    LocalDate sd = r.earliest() != null ? r.earliest() : r.latest();
                    dtos.add(new MapEventDto(r.eventId(), r.type(), r.type().label(), r.dateOriginal(), sd == null ? null : sd.getYear(),
                            ids, r.personNames(), c.historicalName(), c.historicalLabel(), c.certainty()));
                }
            }
            allPersons.addAll(placePersons);
            PlaceContext modern = session.context(entry.getKey(), null, null);
            Row first = list.get(0);
            places.add(new MapPlaceDto(entry.getKey(), modern.modernName(), first.lat(), first.lon(), modern.modernLabel(),
                    historical.stream().limit(5).toList(), list.size(), placePersons.size(), dtos, list.size() > dtos.size(), first.fromGov()));
        }
        places.sort(Comparator.comparingInt(MapPlaceDto::eventCount).reversed());
        return new MapEventsDto(treeId, places, rows.size(), allPersons.size(), withoutCoordinates, truncated);
    }

    private static List<UUID> ids(Row r) {
        if (r.personIds() != null && !r.personIds().isBlank()) {
            return Arrays.stream(r.personIds().split(",")).map(UUID::fromString).toList();
        }
        return r.personId() == null ? List.of() : List.of(r.personId());
    }

    // ------------------------------------------------------------------ SQL

    private static final class Query {
        final Map<String, Object> params = new HashMap<>();
        String cte = "";
        String where = "";
        String bboxWhere = "";

        /** @param countMissing true = Anzahl der Ereignisse mit Ortsangabe, aber ohne Koordinaten */
        String sql(int limit, boolean countMissing) {
            if (countMissing) {
                return cte + "SELECT count(*) FROM events e LEFT JOIN place_positions p ON p.id = e.place_id " + where
                        + " AND (e.place_id IS NOT NULL OR (e.place_original IS NOT NULL AND e.place_original <> '')) "
                        + " AND (p.id IS NULL OR p.latitude IS NULL OR p.longitude IS NULL)";
            }
            return cte + "SELECT e.id, e.type, e.date_original, e.date_earliest, e.date_latest, e.place_id, e.person_id, p.latitude, p.longitude, p.from_gov, "
                    + "(SELECT string_agg(fm.person_id::text, ',' ORDER BY fm.position) FROM family_members fm WHERE fm.family_id = e.family_id AND fm.role = 'PARTNER') AS person_ids, "
                    + "COALESCE((SELECT pe.display_name FROM persons pe WHERE pe.id = e.person_id), "
                    + "(SELECT string_agg(pp.display_name, ' & ' ORDER BY fm.position) FROM family_members fm JOIN persons pp ON pp.id = fm.person_id "
                    + "WHERE fm.family_id = e.family_id AND fm.role = 'PARTNER')) AS person_names "
                    + "FROM events e JOIN place_positions p ON p.id = e.place_id " + where
                    + " AND p.latitude IS NOT NULL AND p.longitude IS NOT NULL" + bboxWhere
                    + " ORDER BY e.date_earliest NULLS LAST, e.id LIMIT " + limit;
        }
    }

    private Query buildQuery(UUID treeId, Filter f) {
        Query q = new Query();
        q.params.put("tree", treeId);
        StringBuilder w = new StringBuilder("WHERE e.tree_id = :tree");
        if (f.scope() != Scope.ALL) {
            q.params.put("person", f.personId());
            q.cte = switch (f.scope()) {
                case ANCESTORS -> "WITH RECURSIVE lineage(person_id) AS (SELECT CAST(:person AS uuid) UNION "
                        + "SELECT par.person_id FROM lineage l JOIN family_members ch ON ch.person_id = l.person_id AND ch.role = 'CHILD' "
                        + "JOIN family_members par ON par.family_id = ch.family_id AND par.role = 'PARTNER') ";
                case DESCENDANTS -> "WITH RECURSIVE lineage(person_id) AS (SELECT CAST(:person AS uuid) UNION "
                        + "SELECT chd.person_id FROM lineage l JOIN family_members pa ON pa.person_id = l.person_id AND pa.role = 'PARTNER' "
                        + "JOIN family_members chd ON chd.family_id = pa.family_id AND chd.role = 'CHILD') ";
                default -> "WITH lineage(person_id) AS (SELECT CAST(:person AS uuid)) ";
            };
            w.append(" AND (e.person_id IN (SELECT person_id FROM lineage) OR e.family_id IN "
                    + "(SELECT fm2.family_id FROM family_members fm2 JOIN lineage l2 ON l2.person_id = fm2.person_id WHERE fm2.role = 'PARTNER'))");
        }
        if (f.types() != null && !f.types().isEmpty()) {
            q.params.put("types", f.types().stream().map(Enum::name).toList());
            w.append(" AND e.type IN (:types)");
        }
        if (f.fromYear() != null || f.toYear() != null) {
            // Ereignisse ohne Datum lassen sich nicht in einen Zeitraum einordnen und entfallen bei aktivem Zeitfilter
            w.append(" AND COALESCE(e.date_earliest, e.date_latest) IS NOT NULL");
            if (f.fromYear() != null) {
                q.params.put("from", LocalDate.of(f.fromYear(), 1, 1));
                w.append(" AND COALESCE(e.date_latest, e.date_earliest) >= :from");
            }
            if (f.toYear() != null) {
                q.params.put("to", LocalDate.of(f.toYear(), 12, 31));
                w.append(" AND COALESCE(e.date_earliest, e.date_latest) <= :to");
            }
        }
        q.where = w.toString();
        if (f.bbox() != null) {
            q.params.put("minLon", f.bbox()[0]);
            q.params.put("minLat", f.bbox()[1]);
            q.params.put("maxLon", f.bbox()[2]);
            q.params.put("maxLat", f.bbox()[3]);
            q.bboxWhere = " AND p.longitude BETWEEN :minLon AND :maxLon AND p.latitude BETWEEN :minLat AND :maxLat";
        }
        return q;
    }
}
