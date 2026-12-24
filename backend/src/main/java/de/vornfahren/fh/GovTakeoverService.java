package de.vornfahren.fh;

import de.vornfahren.common.web.BusinessRuleException;
import de.vornfahren.gedcom.PlaceChains;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Uebernimmt einmalig die GOV-Zuordnungen aus der bisherigen Anwendung „Vornfahren“: Kennungen, historische Namen und
 * Zugehoerigkeiten samt uebergeordneten Orten, den Pruefstand und den GOV-Zwischenspeicher. Der GOV wird dabei nicht abgefragt.
 * <ul>
 *   <li>Die alte Datenbank wird nur gelesen (schreibgeschuetzte Verbindung).</li>
 *   <li>Orte werden am Ortstext wiedererkannt. Was hier schon entschieden ist, bleibt.</li>
 *   <li>Widersprechen sich alte Zuordnungen desselben Ortstexts, wird keine uebernommen.</li>
 *   <li>Koordinaten der Orte aus Family Historian bleiben unberuehrt.</li>
 * </ul>
 */
@Service
public class GovTakeoverService {

    private static final Logger log = LoggerFactory.getLogger(GovTakeoverService.class);
    private static final String GOV = "GOV";

    /**
     * @param linked     Orte, die eine GOV-Zuordnung bekommen (davon confirmed selbst bestaetigt, automatic automatisch)
     * @param open       Orte ohne Zuordnung, deren Pruefstand („mehrdeutig“, „nicht gefunden“ …) mitkommt
     * @param conflicts  Ortstexte mit widersprechenden alten Zuordnungen
     */
    public record Preview(boolean available, String hint, int linked, int confirmed, int automatic, int open, int conflicts) {
    }

    public record Result(int linked, int confirmed, int automatic, int open, int conflicts, int placesAdded) {
    }

    /** Alle Ortsangaben eines Stammbaums der alten Anwendung. */
    private record OldTree(Map<UUID, Map<String, Object>> places, Map<UUID, String> keys, Map<UUID, List<Map<String, Object>>> names,
                           Map<UUID, List<Map<String, Object>>> ids, Map<UUID, List<Map<String, Object>>> affiliations,
                           Map<UUID, List<Map<String, Object>>> histories, Map<UUID, List<Map<String, Object>>> sources,
                           Map<UUID, Map<String, Object>> reviews) {

        String govId(UUID place) {
            return ids.getOrDefault(place, List.of()).stream().filter(r -> GOV.equals(r.get("system")))
                    .map(r -> (String) r.get("identifier")).sorted().findFirst().orElse(null);
        }

        String status(UUID place) {
            Map<String, Object> review = reviews.get(place);
            if (review != null) {
                return (String) review.get("status");
            }
            return govId(place) == null ? "UNCHECKED" : "AUTO_MATCHED";
        }
    }

    private record Choice(OldTree tree, UUID oldPlace, UUID newPlace, String status, String govId) {
    }

    private record Plan(List<Choice> choices, int conflicts, Map<String, UUID> targets) {
        int count(java.util.function.Predicate<Choice> p) {
            return (int) choices.stream().filter(p).count();
        }

        int linked() {
            return count(c -> c.govId() != null);
        }

        int confirmed() {
            return count(c -> c.govId() != null && "CONFIRMED".equals(c.status()));
        }

        int open() {
            return count(c -> c.govId() == null);
        }
    }

    private final JdbcClient jdbc;
    private final JdbcTemplate template;
    private final TransactionTemplate tx;
    private final String url;
    private final String user;
    private final String password;
    private final ReentrantLock running = new ReentrantLock();

    public GovTakeoverService(JdbcClient jdbc, JdbcTemplate template, PlatformTransactionManager tm,
                              @Value("${vornfahren.takeover.url}") String url, @Value("${vornfahren.takeover.user}") String user,
                              @Value("${vornfahren.takeover.password}") String password) {
        this.jdbc = jdbc;
        this.template = template;
        this.tx = new TransactionTemplate(tm);
        this.url = url;
        this.user = user;
        this.password = password;
    }

    public Preview preview(UUID treeId) {
        if (targets(treeId).isEmpty()) {
            return new Preview(false, "Bitte zuerst mit Family Historian synchronisieren.", 0, 0, 0, 0, 0);
        }
        try {
            return read(source -> {
                Plan plan = plan(source, treeId);
                return new Preview(true, null, plan.linked(), plan.confirmed(), plan.linked() - plan.confirmed(), plan.open(), plan.conflicts());
            });
        } catch (BusinessRuleException e) {
            return new Preview(false, e.getMessage(), 0, 0, 0, 0, 0);
        }
    }

    public Result takeOver(UUID treeId) {
        if (!running.tryLock()) {
            throw new BusinessRuleException("Die Übernahme läuft bereits.");
        }
        try {
            return read(source -> tx.execute(s -> {
                Plan plan = plan(source, treeId);
                int added = new Copy(treeId, plan).run();
                copyCache(source);
                log.info("GOV-Zuordnungen übernommen: {} Orte verknüpft, {} offen, {} Orte angelegt", plan.linked(), plan.open(), added);
                return new Result(plan.linked(), plan.confirmed(), plan.linked() - plan.confirmed(), plan.open(), plan.conflicts(), added);
            }));
        } finally {
            running.unlock();
        }
    }

    // ------------------------------------------------------------------ Alte Datenbank lesen

    private <T> T read(Function<JdbcClient, T> action) {
        Properties p = new Properties();
        p.setProperty("user", user);
        p.setProperty("password", password);
        p.setProperty("connectTimeout", "3");
        p.setProperty("loginTimeout", "3");
        p.setProperty("options", "-c default_transaction_read_only=on");
        try (Connection c = DriverManager.getConnection(url, p)) {
            c.setReadOnly(true);
            c.setAutoCommit(false);
            c.setTransactionIsolation(Connection.TRANSACTION_REPEATABLE_READ);
            try {
                return action.apply(JdbcClient.create(new SingleConnectionDataSource(c, true)));
            } finally {
                c.rollback();
            }
        } catch (SQLException e) {
            log.debug("Alte Datenbank nicht erreichbar", e);
            throw new BusinessRuleException("Die Datenbank der bisherigen Anwendung ist nicht erreichbar. Starten Sie dort einmal "
                    + "starten.cmd und laden Sie diese Seite neu.");
        }
    }

    private static List<Map<String, Object>> rows(JdbcClient db, String sql, UUID tree) {
        return db.sql(sql).param("tree", tree).query().listOfRows();
    }

    private static Map<UUID, List<Map<String, Object>>> byPlace(JdbcClient db, String table, UUID tree) {
        return rows(db, "SELECT x.* FROM " + table + " x JOIN places p ON p.id = x.place_id WHERE p.tree_id = :tree", tree).stream()
                .collect(Collectors.groupingBy(r -> (UUID) r.get("place_id")));
    }

    private static OldTree load(JdbcClient db, UUID tree) {
        Map<UUID, Map<String, Object>> places = new LinkedHashMap<>();
        rows(db, "SELECT * FROM places WHERE tree_id = :tree ORDER BY created_at, id", tree).forEach(r -> places.put((UUID) r.get("id"), r));
        var names = byPlace(db, "place_names", tree);
        var affiliations = byPlace(db, "place_affiliations", tree);
        Map<UUID, Map<String, Object>> reviews = new HashMap<>();
        rows(db, "SELECT * FROM place_review WHERE tree_id = :tree", tree).forEach(r -> reviews.put((UUID) r.get("place_id"), r));
        return new OldTree(places, keys(places, names, affiliations), names, byPlace(db, "place_external_identifiers", tree),
                affiliations, byPlace(db, "place_histories", tree), byPlace(db, "place_sources", tree), reviews);
    }

    private static Map<UUID, String> keys(Map<UUID, Map<String, Object>> places, Map<UUID, List<Map<String, Object>>> names,
                                          Map<UUID, List<Map<String, Object>>> affiliations) {
        List<UUID> imported = places.values().stream().filter(r -> "GEDCOM_IMPORT".equals(r.get("origin"))).map(r -> (UUID) r.get("id")).toList();
        Map<UUID, String> nameOf = new HashMap<>();
        Map<UUID, UUID> parentOf = new HashMap<>();
        for (UUID id : imported) {
            names.getOrDefault(id, List.of()).stream().filter(r -> "GEDCOM_IMPORT".equals(r.get("origin"))).findFirst()
                    .ifPresent(r -> nameOf.put(id, (String) r.get("name")));
            affiliations.getOrDefault(id, List.of()).stream().filter(r -> "GEDCOM_IMPORT".equals(r.get("origin"))).findFirst()
                    .ifPresent(r -> parentOf.put(id, (UUID) r.get("parent_place_id")));
        }
        return PlaceChains.keys(imported, nameOf, parentOf);
    }

    /** Ortsschluessel -> Ort dieses Stammbaums. */
    private Map<String, UUID> targets(UUID treeId) {
        Map<UUID, Map<String, Object>> places = new LinkedHashMap<>();
        rows(jdbc, "SELECT id, origin FROM places WHERE tree_id = :tree", treeId).forEach(r -> places.put((UUID) r.get("id"), r));
        Map<String, UUID> targets = new HashMap<>();
        keys(places, byPlace(jdbc, "place_names", treeId), byPlace(jdbc, "place_affiliations", treeId))
                .forEach((id, key) -> targets.putIfAbsent(key, id));
        return targets;
    }

    // ------------------------------------------------------------------ Planen

    private static int rank(String status) {
        return switch (status) {
            case "CONFIRMED" -> 4;
            case "NO_GOV", "NOT_A_PLACE" -> 3;
            case "AUTO_MATCHED" -> 2;
            case "AMBIGUOUS", "NOT_FOUND", "DEFERRED" -> 1;
            default -> 0;
        };
    }

    private Plan plan(JdbcClient source, UUID treeId) {
        Map<String, UUID> targets = targets(treeId);
        Set<UUID> decided = new HashSet<>(jdbc.sql("SELECT p.id FROM places p WHERE p.tree_id = :tree AND ("
                        + "EXISTS (SELECT 1 FROM place_external_identifiers e WHERE e.place_id = p.id AND e.system = 'GOV') OR "
                        + "EXISTS (SELECT 1 FROM place_review r WHERE r.place_id = p.id AND r.status <> 'UNCHECKED'))")
                .param("tree", treeId).query(UUID.class).list());

        // die Staemme mit den meisten gemeinsamen Ortstexten zuerst
        List<OldTree> trees = source.sql("SELECT id FROM trees").query(UUID.class).list().stream().map(id -> load(source, id))
                .sorted(Comparator.comparingLong((OldTree t) -> t.keys().values().stream().filter(targets::containsKey).count()).reversed())
                .toList();
        Map<String, List<Choice>> candidates = new LinkedHashMap<>();
        for (OldTree tree : trees) {
            tree.keys().forEach((place, key) -> {
                UUID target = targets.get(key);
                String status = tree.status(place);
                if (target != null && !decided.contains(target) && rank(status) > 0) {
                    candidates.computeIfAbsent(key, k -> new ArrayList<>()).add(new Choice(tree, place, target, status, tree.govId(place)));
                }
            });
        }
        List<Choice> choices = new ArrayList<>();
        int conflicts = 0;
        for (List<Choice> all : candidates.values()) {
            int best = all.stream().mapToInt(c -> rank(c.status())).max().orElse(0);
            List<Choice> top = all.stream().filter(c -> rank(c.status()) == best).toList();
            if (best > 1 && top.stream().map(c -> c.status() + " " + c.govId()).distinct().count() > 1
                    && top.stream().map(Choice::govId).filter(Objects::nonNull).distinct().count() != 1) {
                conflicts++;
            } else {
                choices.add(top.get(0));
            }
        }
        return new Plan(choices, conflicts, targets);
    }

    // ------------------------------------------------------------------ Uebertragen

    private final class Copy {
        private final UUID treeId;
        private final Plan plan;
        /** alter Ort -> neuer Ort */
        private final Map<UUID, UUID> mapped = new HashMap<>();
        /** GOV-Kennung -> Ort, den es hier schon gibt bzw. der in diesem Lauf angelegt wurde */
        private final Map<String, UUID> byGovId = new HashMap<>();
        private final Deque<Choice> pending = new ArrayDeque<>();
        private int added;

        Copy(UUID treeId, Plan plan) {
            this.treeId = treeId;
            this.plan = plan;
        }

        int run() {
            jdbc.sql("SELECT e.identifier, e.place_id FROM place_external_identifiers e JOIN places p ON p.id = e.place_id "
                            + "WHERE p.tree_id = :tree AND e.system = 'GOV' AND p.origin = 'GOV'")
                    .param("tree", treeId).query().listOfRows()
                    .forEach(r -> byGovId.put((String) r.get("identifier"), (UUID) r.get("place_id")));
            plan.choices().forEach(this::imported);
            while (!pending.isEmpty()) {
                Choice other = pending.poll();
                details(other.tree(), other.oldPlace(), other.newPlace(), false);
            }
            return added;
        }

        private void imported(Choice c) {
            mapped.put(c.oldPlace(), c.newPlace());
            details(c.tree(), c.oldPlace(), c.newPlace(), true);
            jdbc.sql("DELETE FROM place_review WHERE place_id = :place").param("place", c.newPlace()).update();
            Map<String, Object> review = c.tree().reviews().get(c.oldPlace());
            Map<String, Object> row = review == null ? new LinkedHashMap<>() : new LinkedHashMap<>(review);
            row.put("place_id", c.newPlace());
            row.put("tree_id", treeId);
            row.put("status", c.status());
            insert("place_review", row);
        }

        /** Der hiesige Ort zu einem alten Ort; uebergeordnete GOV-Orte werden bei Bedarf angelegt. */
        private UUID resolve(OldTree tree, UUID oldPlace) {
            if (oldPlace == null) {
                return null;
            }
            UUID known = mapped.get(oldPlace);
            if (known != null) {
                return known;
            }
            Map<String, Object> place = tree.places().get(oldPlace);
            if (place == null) {
                return null;
            }
            if ("GEDCOM_IMPORT".equals(place.get("origin"))) {
                String key = tree.keys().get(oldPlace);
                return key == null ? null : plan.targets().get(key);
            }
            String govId = tree.govId(oldPlace);
            UUID id = govId == null ? null : byGovId.get(govId);
            if (id == null) {
                id = UUID.randomUUID();
                Map<String, Object> row = new LinkedHashMap<>(place);
                row.put("id", id);
                row.put("tree_id", treeId);
                insert("places", row);
                if (govId != null) {
                    byGovId.put(govId, id);
                }
                added++;
                pending.add(new Choice(tree, oldPlace, id, null, govId));
            }
            mapped.put(oldPlace, id);
            return id;
        }

        /** @param fromFile Ort aus Family Historian: nur das GOV ergaenzen, nichts aus der Datei ueberschreiben */
        private void details(OldTree tree, UUID oldPlace, UUID newPlace, boolean fromFile) {
            for (var r : tree.names().getOrDefault(oldPlace, List.of())) {
                if (!"GEDCOM_IMPORT".equals(r.get("origin"))) {
                    insert("place_names", copyOf(r, newPlace));
                }
            }
            for (var r : tree.ids().getOrDefault(oldPlace, List.of())) {
                if (!fromFile || GOV.equals(r.get("system"))) {
                    insert("place_external_identifiers", copyOf(r, newPlace));
                }
            }
            for (var r : tree.sources().getOrDefault(oldPlace, List.of())) {
                if (!fromFile || String.valueOf(r.get("url")).contains("gov.genealogy.net")) {
                    var row = copyOf(r, newPlace);
                    row.put("source_id", null);
                    row.put("target_id", oldPlace.equals(r.get("target_id")) ? newPlace : null);
                    insert("place_sources", row);
                }
            }
            for (var r : tree.histories().getOrDefault(oldPlace, List.of())) {
                var row = copyOf(r, newPlace);
                row.put("related_place_id", resolve(tree, (UUID) r.get("related_place_id")));
                insert("place_histories", row);
            }
            for (var r : tree.affiliations().getOrDefault(oldPlace, List.of())) {
                if ("GEDCOM_IMPORT".equals(r.get("origin"))) {
                    continue;
                }
                UUID parent = resolve(tree, (UUID) r.get("parent_place_id"));
                if (parent != null && !parent.equals(newPlace)) {
                    var row = copyOf(r, newPlace);
                    row.put("parent_place_id", parent);
                    insert("place_affiliations", row);
                }
            }
            if (fromFile && tree.places().get(oldPlace).get("type_code") != null) {
                jdbc.sql("UPDATE places SET type_code = COALESCE(type_code, :type) WHERE id = :id")
                        .param("type", tree.places().get(oldPlace).get("type_code")).param("id", newPlace).update();
            }
        }

        private Map<String, Object> copyOf(Map<String, Object> row, UUID place) {
            Map<String, Object> copy = new LinkedHashMap<>(row);
            copy.put("id", UUID.randomUUID());
            copy.put("place_id", place);
            return copy;
        }

        private void insert(String table, Map<String, Object> row) {
            template.update("INSERT INTO " + table + " (" + String.join(", ", row.keySet()) + ") VALUES ("
                    + row.keySet().stream().map(k -> "?").collect(Collectors.joining(", ")) + ") ON CONFLICT DO NOTHING",
                    row.values().toArray());
        }
    }

    // ------------------------------------------------------------------ GOV-Zwischenspeicher

    private void copyCache(JdbcClient source) {
        Set<String> present = new HashSet<>(jdbc.sql("SELECT gov_id FROM gov_objects").query(String.class).list());
        for (String table : List.of("gov_objects", "gov_object_names", "gov_object_types", "gov_object_relations")) {
            insertAll(table, source.sql("SELECT * FROM " + table).query().listOfRows().stream()
                    .filter(r -> !present.contains((String) r.get("gov_id"))).toList());
        }
        insertAll("gov_search_cache", source.sql("SELECT * FROM gov_search_cache").query().listOfRows());
    }

    private void insertAll(String table, List<Map<String, Object>> rows) {
        if (rows.isEmpty()) {
            return;
        }
        var columns = List.copyOf(rows.get(0).keySet());
        template.batchUpdate("INSERT INTO " + table + " (" + String.join(", ", columns) + ") VALUES ("
                        + columns.stream().map(k -> "?").collect(Collectors.joining(", ")) + ") ON CONFLICT DO NOTHING",
                rows.stream().map(r -> columns.stream().map(r::get).toArray()).toList());
    }
}
