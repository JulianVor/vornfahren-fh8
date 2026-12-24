package de.vornfahren.place;

import de.vornfahren.common.web.PageDto;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Trennt die eigenen Orte von den "GOV-Hilfsorten": vom GOV angelegte Verwaltungsebenen ohne eigenes Ereignis, die nur als
 * uebergeordnete Orte dienen. Sie bleiben gespeichert (die historische Ansicht braucht sie), erscheinen aber weder in der
 * Ortsliste noch in den Vorschlaegen. Von Hand aus dem GOV uebernommene Orte sind keine Hilfsorte.
 */
@Service
@Transactional(readOnly = true)
public class PlaceOverviewService {

    /** SQL-Bedingung (Alias p): Ort ist ein GOV-Hilfsort. */
    private static final String HELPER = "(p.origin = 'GOV' AND NOT EXISTS (SELECT 1 FROM events e WHERE e.place_id = p.id) "
            + "AND (EXISTS (SELECT 1 FROM place_affiliations a WHERE a.parent_place_id = p.id) "
            + "OR EXISTS (SELECT 1 FROM place_histories h WHERE h.related_place_id = p.id)))";

    public record OverviewItem(UUID id, String typeCode, String typeLabel, String modernLabel, PlaceEnums.Origin origin,
                               int eventCount, boolean govLinked, boolean hasHistoricalData) {
    }

    private record Row(UUID id, int events, boolean linked) {
    }

    private final JdbcClient jdbc;
    private final PlaceRepository places;
    private final PlaceTypeRepository types;
    private final PlaceContextService contexts;

    public PlaceOverviewService(JdbcClient jdbc, PlaceRepository places, PlaceTypeRepository types, PlaceContextService contexts) {
        this.jdbc = jdbc;
        this.places = places;
        this.types = types;
        this.contexts = contexts;
    }

    /** Ortsliste, meistgenutzte Orte zuerst, serverseitig seitenweise. */
    public PageDto<OverviewItem> page(UUID treeId, String q, boolean includeGovLevels, int page, int size) {
        String where = " FROM places p WHERE p.tree_id = :tree" + (includeGovLevels ? "" : " AND NOT " + HELPER);
        boolean search = q != null && !q.isBlank();
        if (search) {
            where += " AND EXISTS (SELECT 1 FROM place_names n WHERE n.place_id = p.id AND n.name ILIKE :q)";
        }
        var count = jdbc.sql("SELECT count(*)" + where).param("tree", treeId);
        var select = jdbc.sql("SELECT p.id, (SELECT count(*) FROM events e WHERE e.place_id = p.id) AS events, "
                        + "EXISTS (SELECT 1 FROM place_external_identifiers x WHERE x.place_id = p.id AND x.system = 'GOV') AS linked"
                        + where + " ORDER BY events DESC, (SELECT min(lower(n.name)) FROM place_names n WHERE n.place_id = p.id), p.id "
                        + "LIMIT :limit OFFSET :offset")
                .param("tree", treeId).param("limit", size).param("offset", (long) page * size);
        if (search) {
            count = count.param("q", "%" + q.strip() + "%");
            select = select.param("q", "%" + q.strip() + "%");
        }
        long total = count.query(Long.class).single();
        List<Row> rows = select.query((rs, i) -> new Row(rs.getObject("id", UUID.class), rs.getInt("events"), rs.getBoolean("linked"))).list();
        Map<UUID, Place> byId = places.findAllById(rows.stream().map(Row::id).toList()).stream()
                .collect(Collectors.toMap(Place::getId, Function.identity()));
        Map<String, String> labels = types.findAll().stream().collect(Collectors.toMap(PlaceType::getCode, PlaceType::getLabelDe));
        List<OverviewItem> items = rows.stream().map(r -> {
            Place p = byId.get(r.id());
            var c = contexts.context(r.id(), null, null);
            return new OverviewItem(r.id(), p.getTypeCode(), p.getTypeCode() == null ? null : labels.get(p.getTypeCode()), c.modernLabel(),
                    p.getOrigin(), r.events(), r.linked(), c.hasHistoricalData());
        }).toList();
        return new PageDto<>(items, page, size, total, (int) Math.ceil(total / (double) size));
    }

    /** Kennungen aller GOV-Hilfsorte eines Stammbaums. */
    public Set<UUID> helperIds(UUID treeId) {
        return new HashSet<>(jdbc.sql("SELECT p.id FROM places p WHERE p.tree_id = :tree AND " + HELPER)
                .param("tree", treeId).query(UUID.class).list());
    }

    /** Zahl der Ereignisse je Ort. */
    public Map<UUID, Integer> eventCounts(UUID treeId) {
        Map<UUID, Integer> out = new HashMap<>();
        jdbc.sql("SELECT place_id, count(*) AS n FROM events WHERE tree_id = :tree AND place_id IS NOT NULL GROUP BY place_id")
                .param("tree", treeId).query((rs, i) -> Map.entry(rs.getObject("place_id", UUID.class), rs.getInt("n"))).list()
                .forEach(e -> out.put(e.getKey(), e.getValue()));
        return out;
    }
}
