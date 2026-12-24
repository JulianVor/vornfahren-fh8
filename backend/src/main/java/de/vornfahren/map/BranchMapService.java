package de.vornfahren.map;

import de.vornfahren.common.web.BusinessRuleException;
import de.vornfahren.common.web.NotFoundException;
import de.vornfahren.event.EventType;
import de.vornfahren.kinship.KinshipTerms;
import de.vornfahren.person.Person;
import de.vornfahren.person.PersonRepository;
import de.vornfahren.person.Sex;
import de.vornfahren.place.resolve.PlaceContext;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Familienzweige auf der Karte: die Vorfahrenlinien einer Person (Eltern, Grosseltern oder Urgrosseltern als Zweigbeginn)
 * und je Vorfahr <em>ein</em> kennzeichnender Ort.
 *
 * <ul>
 *   <li>Ein Zweig ist ein Weg nach oben ("FM" = Vaters Mutter) mit allen Vorfahren der Person, bei der er beginnt. Wer
 *       auf mehreren Wegen Vorfahr ist, gehoert zu allen diesen Zweigen.</li>
 *   <li>Die Personen zwischen Ausgangsperson und Zweigbeginn verbinden Zweige und gehoeren deshalb zu keinem; sie werden
 *       getrennt geliefert ("Zusammenlauf"), damit sich zeigen laesst, wo die Zweige aufeinandertreffen.</li>
 *   <li>Gibt es leibliche (oder nicht naeher bezeichnete) Eltern, zaehlen nur diese.</li>
 *   <li>Kennzeichnend ist der erste Ort <em>mit Koordinaten</em> in der Reihenfolge Geburt, Taufe, Wohnort, Heirat, Tod,
 *       Bestattung. Koordinaten werden nie geschaetzt; was fehlt, wird genannt.</li>
 *   <li>Fuer jede Person im Zusammenlauf werden Vater und Mutter mit ihrer Heirat genannt: dort treffen sich Zweige.</li>
 *   <li>Zum Pruefen werden Eintraege eines Lebens genannt, die zusammengehoeren (Geburt und Taufe, Tod und Bestattung,
 *       derselbe Tag), aber weit auseinander liegen. Fehlen Koordinaten, zaehlt nur ein im Ortstext verschiedenes
 *       Bundesland; die Entfernung bleibt dann unbekannt.</li>
 * </ul>
 */
@Service
@Transactional(readOnly = true)
public class BranchMapService {

    private static final Set<Integer> DEPTHS = Set.of(2, 4, 8);
    private static final List<EventType> PREFERENCE = List.of(EventType.BIRT, EventType.CHR, EventType.BAPM, EventType.RESI,
            EventType.MARR, EventType.DEAT, EventType.BURI);
    private static final Set<String> BIOLOGICAL = Set.of("BIRTH", "UNKNOWN");
    /** ab dieser Entfernung gelten zusammengehoerende Eintraege als pruefenswert */
    private static final int FAR_KM = 50;
    private static final Set<EventType> BAPTISMS = Set.of(EventType.CHR, EventType.BAPM);

    public record Founder(UUID personId, String name) {
    }

    /** @param key Weg von der Ausgangsperson, je Schritt F (Vater) oder M (Mutter) */
    public record Branch(String key, List<Founder> founders, int personCount) {
    }

    /** Der kennzeichnende Ort mit dem Ereignis, aus dem er stammt. */
    public record Spot(UUID placeId, String name, String historicalName, double latitude, double longitude, EventType eventType,
                       String eventLabel, String dateOriginal, Integer eventYear) {
    }

    /** Ort ohne Koordinaten; placeId ist null, wenn nur ein Ortstext vorliegt. */
    public record UnlocatedPlace(UUID placeId, String name, String eventLabel) {
    }

    /**
     * @param relation      was die Person fuer die Ausgangsperson ist ("Urgrossmutter"), bei Ahnenschwund nach dem kuerzesten Weg;
     *                      null bei der Ausgangsperson selbst
     * @param year          Geburtsjahr, ersatzweise das Jahr des kennzeichnenden Ereignisses; null = nicht datierbar
     * @param spot          null = nicht darstellbar
     * @param unlocated     bei fehlendem spot: die bekannten Orte ohne Koordinaten (leer = gar keine Ortsangabe)
     * @param passedOver    bei vorhandenem spot: ein aussagekraeftigerer Ort (z. B. Geburt), der mangels Koordinaten fehlt
     * @param parents       die Eltern, soweit sie selbst mitgeliefert werden (Grundlage fuer die Wege)
     */
    public record BranchPerson(UUID id, String name, List<String> branches, int generation, String relation, Integer birthYear,
                               Integer deathYear, Integer year, Spot spot, List<UnlocatedPlace> unlocated, UnlocatedPlace passedOver, List<UUID> parents) {
    }

    /** Heirat eines Elternpaars; place ist null, wenn kein Ort erfasst ist, placeId, wenn nur ein Ortstext vorliegt. */
    public record Wedding(String dateOriginal, Integer year, UUID placeId, String place, String historicalName) {
    }

    /** Vater und Mutter einer Person im Zusammenlauf; wedding ist null, wenn keine Heirat erfasst ist. */
    public record Couple(UUID childId, UUID fatherId, UUID motherId, Wedding wedding) {
    }

    public enum CheckRule { BIRTH_BAPTISM, DEATH_BURIAL, SAME_DAY }

    /** @param region Bundesland laut Ortstext; nur gesetzt, wenn die Entfernung nicht berechnet werden kann */
    public record Mention(UUID placeId, String place, String region, String eventLabel, String dateOriginal) {
    }

    /** Zwei zusammengehoerende Eintraege eines Lebens, die weit auseinander liegen. @param km null = unbekannt */
    public record LifeCheck(UUID personId, CheckRule rule, Mention first, Mention second, Integer km) {
    }

    /**
     * @param connecting Zahl der Personen zwischen Ausgangsperson und Zweigbeginn, die zu keinem Zweig gehoeren
     * @param junctions  die Ausgangsperson und diese Personen; branches nennt die Zweige, die in ihnen zusammenlaufen
     * @param couples    die Elternpaare der Personen im Zusammenlauf
     * @param checks     pruefenswerte Eintraege aller gelieferten Personen
     */
    public record BranchMap(UUID rootId, String rootName, int depth, List<Branch> branches, List<BranchPerson> persons, int connecting,
                            List<BranchPerson> junctions, List<Couple> couples, List<LifeCheck> checks) {
    }

    private record Link(UUID child, UUID parent, String parentSex, String relation) {
    }

    private record Parent(UUID id, char side) {
    }

    private record Step(UUID id, String path) {
    }

    private record Info(String name, Sex sex, Integer birthYear, Integer deathYear) {
    }

    private record EventRow(UUID personId, EventType type, String dateOriginal, LocalDate earliest, LocalDate latest, UUID placeId,
                            String placeOriginal, Double latitude, Double longitude) {
    }

    private record Pair(UUID childId, UUID fatherId, UUID motherId) {
    }

    private record Marriage(UUID one, UUID other, String dateOriginal, LocalDate earliest, LocalDate latest, UUID placeId,
                            String placeOriginal) {
    }

    private final JdbcClient jdbc;
    private final PersonRepository persons;
    private final HistoricalContextService context;

    public BranchMapService(JdbcClient jdbc, PersonRepository persons, HistoricalContextService context) {
        this.jdbc = jdbc;
        this.persons = persons;
        this.context = context;
    }

    public BranchMap branches(UUID treeId, UUID rootId, int depth) {
        if (!DEPTHS.contains(depth)) {
            throw new BusinessRuleException("Zweige beginnen bei den Eltern (2), Großeltern (4) oder Urgroßeltern (8).");
        }
        Person root = persons.findById(rootId).orElseThrow(() -> new NotFoundException("Person", rootId));
        if (!root.getTreeId().equals(treeId)) {
            throw new NotFoundException("Person im Stammbaum " + treeId, rootId);
        }
        Map<UUID, List<Parent>> parents = parents(treeId);
        int level = Integer.numberOfTrailingZeros(depth);

        // bis zum Zweigbeginn hinauf
        Set<Step> frontier = new LinkedHashSet<>(List.of(new Step(rootId, "")));
        Map<UUID, Set<String>> below = new LinkedHashMap<>();   // Wege zu den Personen unterhalb des Zweigbeginns
        for (int i = 1; i <= level; i++) {
            Set<Step> next = new LinkedHashSet<>();
            for (Step s : frontier) {
                for (Parent p : parents.getOrDefault(s.id(), List.of())) {
                    next.add(new Step(p.id(), s.path() + p.side()));
                }
            }
            if (i < level) {
                next.forEach(s -> below.computeIfAbsent(s.id(), k -> new LinkedHashSet<>()).add(s.path()));
            }
            frontier = next;
        }
        Map<String, List<UUID>> founders = new TreeMap<>();   // F vor M
        frontier.forEach(s -> founders.computeIfAbsent(s.path(), k -> new ArrayList<>()).add(s.id()));

        Map<UUID, List<String>> membership = new LinkedHashMap<>();
        Map<String, Integer> sizes = new HashMap<>();
        founders.forEach((key, starts) -> {
            Set<UUID> members = ancestorsAndSelf(starts, parents);
            members.remove(rootId);
            sizes.put(key, members.size());
            members.forEach(id -> membership.computeIfAbsent(id, k -> new ArrayList<>()).add(key));
        });
        below.keySet().removeAll(membership.keySet());
        below.remove(rootId);
        // in wem welche Zweige zusammenlaufen: alle, deren Weg ueber diese Person fuehrt
        Map<UUID, List<String>> junctions = new LinkedHashMap<>();
        junctions.put(rootId, List.copyOf(founders.keySet()));
        below.forEach((id, paths) -> junctions.put(id, founders.keySet().stream()
                .filter(key -> paths.stream().anyMatch(key::startsWith)).toList()));

        Map<UUID, Integer> generations = generations(rootId, parents);
        Map<UUID, Info> infos = infos(treeId);
        List<Branch> branches = founders.entrySet().stream().map(e -> new Branch(e.getKey(),
                e.getValue().stream().map(id -> new Founder(id, infos.get(id).name())).toList(), sizes.get(e.getKey()))).toList();
        Map<UUID, List<String>> everyone = new LinkedHashMap<>(membership);
        everyone.putAll(junctions);
        List<EventRow> rows = events(treeId, everyone.keySet());
        List<Pair> pairs = pairs(junctions.keySet(), parents);
        List<Marriage> marriages = marriages(treeId, pairs);
        Set<UUID> placeIds = new HashSet<>();
        rows.forEach(r -> placeIds.add(r.placeId()));
        marriages.forEach(m -> placeIds.add(m.placeId()));
        placeIds.remove(null);
        var session = context.open(placeIds);
        Map<UUID, List<EventRow>> byPerson = rows.stream().collect(Collectors.groupingBy(EventRow::personId));
        List<BranchPerson> all = located(everyone, parents, generations, infos, byPerson, session);
        return new BranchMap(rootId, root.getDisplayName(), depth, branches,
                all.stream().filter(p -> !junctions.containsKey(p.id())).toList(), below.size(),
                all.stream().filter(p -> junctions.containsKey(p.id())).toList(),
                couples(pairs, marriages, session), checks(all, byPerson, session));
    }

    // ------------------------------------------------------------------ Abstammung

    private Map<UUID, List<Parent>> parents(UUID treeId) {
        Map<UUID, List<Link>> links = jdbc.sql("SELECT c.person_id AS child, p.person_id AS parent, pe.sex, c.child_relation "
                        + "FROM family_members c JOIN family_members p ON p.family_id = c.family_id AND p.role = 'PARTNER' "
                        + "JOIN persons pe ON pe.id = p.person_id WHERE c.role = 'CHILD' AND pe.tree_id = :tree "
                        + "ORDER BY c.person_id, c.family_id, p.position, p.person_id")
                .param("tree", treeId)
                .query((rs, i) -> new Link(rs.getObject("child", UUID.class), rs.getObject("parent", UUID.class), rs.getString("sex"),
                        rs.getString("child_relation")))
                .list().stream().collect(Collectors.groupingBy(Link::child, LinkedHashMap::new, Collectors.toList()));
        Map<UUID, List<Parent>> out = new HashMap<>();
        links.forEach((child, all) -> {
            List<Link> biological = all.stream().filter(l -> BIOLOGICAL.contains(l.relation())).toList();
            List<Link> used = biological.isEmpty() ? all : biological;
            List<Parent> list = new ArrayList<>();
            for (int i = 0; i < used.size(); i++) {
                list.add(new Parent(used.get(i).parent(), side(used, i)));
            }
            out.put(child, list);
        });
        return out;
    }

    /** Vater oder Mutter; ohne Geschlechtsangabe der freie Platz neben dem anderen Elternteil. */
    private static char side(List<Link> parents, int index) {
        String sex = parents.get(index).parentSex();
        if ("MALE".equals(sex)) {
            return 'F';
        }
        if ("FEMALE".equals(sex)) {
            return 'M';
        }
        if (parents.stream().anyMatch(l -> "MALE".equals(l.parentSex()))) {
            return 'M';
        }
        if (parents.stream().anyMatch(l -> "FEMALE".equals(l.parentSex()))) {
            return 'F';
        }
        return index == 0 ? 'F' : 'M';
    }

    private static Set<UUID> ancestorsAndSelf(List<UUID> starts, Map<UUID, List<Parent>> parents) {
        Set<UUID> seen = new LinkedHashSet<>(starts);
        ArrayDeque<UUID> todo = new ArrayDeque<>(starts);
        while (!todo.isEmpty()) {
            for (Parent p : parents.getOrDefault(todo.poll(), List.of())) {
                if (seen.add(p.id())) {
                    todo.add(p.id());
                }
            }
        }
        return seen;
    }

    /** Kuerzester Abstand zur Ausgangsperson (bei Ahnenschwund gibt es mehrere). */
    private static Map<UUID, Integer> generations(UUID rootId, Map<UUID, List<Parent>> parents) {
        Map<UUID, Integer> gen = new HashMap<>(Map.of(rootId, 0));
        ArrayDeque<UUID> todo = new ArrayDeque<>(List.of(rootId));
        while (!todo.isEmpty()) {
            UUID child = todo.poll();
            for (Parent p : parents.getOrDefault(child, List.of())) {
                if (gen.putIfAbsent(p.id(), gen.get(child) + 1) == null) {
                    todo.add(p.id());
                }
            }
        }
        return gen;
    }

    private Map<UUID, Info> infos(UUID treeId) {
        Map<UUID, Info> out = new HashMap<>();
        jdbc.sql("SELECT id, display_name, sex, birth_year_from, death_year_from FROM persons WHERE tree_id = :tree").param("tree", treeId)
                .query(rs -> {
                    out.put(rs.getObject("id", UUID.class), new Info(rs.getString("display_name"), Sex.valueOf(rs.getString("sex")),
                            (Integer) rs.getObject("birth_year_from"), (Integer) rs.getObject("death_year_from")));
                });
        return out;
    }

    // ------------------------------------------------------------------ Orte

    private List<EventRow> events(UUID treeId, Set<UUID> ids) {
        if (ids.isEmpty()) {
            return List.of();
        }
        // Heirat gehoert beiden Partnern; als "Kein Ort" markierte Eintraege zaehlen nicht
        return jdbc.sql("SELECT m.pid, e.type, e.date_original, e.date_earliest, e.date_latest, e.place_id, e.place_original, "
                        + "p.latitude, p.longitude FROM events e "
                        + "JOIN LATERAL (SELECT e.person_id AS pid WHERE e.person_id IS NOT NULL UNION ALL SELECT fm.person_id FROM family_members fm "
                        + "WHERE fm.family_id = e.family_id AND fm.role = 'PARTNER') m ON true "
                        + "LEFT JOIN place_positions p ON p.id = e.place_id "
                        + "WHERE e.tree_id = :tree AND e.type IN (:types) AND m.pid IN (:ids) "
                        + "AND (e.place_id IS NOT NULL OR COALESCE(e.place_original, '') <> '') "
                        + "AND NOT EXISTS (SELECT 1 FROM place_review r WHERE r.place_id = e.place_id AND r.status = 'NOT_A_PLACE') "
                        + "ORDER BY m.pid, e.date_earliest NULLS LAST, e.id")
                .param("tree", treeId).param("types", PREFERENCE.stream().map(Enum::name).toList()).param("ids", ids)
                .query((rs, i) -> new EventRow(rs.getObject("pid", UUID.class), EventType.valueOf(rs.getString("type")),
                        rs.getString("date_original"), rs.getObject("date_earliest", LocalDate.class),
                        rs.getObject("date_latest", LocalDate.class), rs.getObject("place_id", UUID.class), rs.getString("place_original"),
                        rs.getObject("latitude") == null ? null : rs.getDouble("latitude"),
                        rs.getObject("longitude") == null ? null : rs.getDouble("longitude")))
                .list();
    }

    private List<BranchPerson> located(Map<UUID, List<String>> membership, Map<UUID, List<Parent>> parents,
                                       Map<UUID, Integer> generations, Map<UUID, Info> infos, Map<UUID, List<EventRow>> byPerson,
                                       HistoricalContextService.Session session) {
        List<BranchPerson> out = new ArrayList<>();
        membership.forEach((id, keys) -> {
            List<EventRow> own = new ArrayList<>(byPerson.getOrDefault(id, List.of()));
            own.sort(Comparator.comparingInt(r -> PREFERENCE.indexOf(r.type())));   // stabil: je Art das frueheste zuerst
            EventRow chosen = own.stream().filter(r -> r.latitude() != null && r.longitude() != null).findFirst().orElse(null);
            Info info = infos.get(id);
            Spot spot = null;
            UnlocatedPlace passedOver = null;
            List<UnlocatedPlace> unlocated = List.of();
            if (chosen == null) {
                Map<String, UnlocatedPlace> distinct = new LinkedHashMap<>();
                own.forEach(r -> {
                    UnlocatedPlace u = unlocated(r, session);
                    distinct.putIfAbsent(u.placeId() == null ? "text:" + u.name() : u.placeId().toString(), u);
                });
                unlocated = List.copyOf(distinct.values());
            } else {
                PlaceContext now = session.context(chosen.placeId(), null, null);
                PlaceContext then = session.context(chosen.placeId(), chosen.earliest(), chosen.latest());
                LocalDate date = chosen.earliest() != null ? chosen.earliest() : chosen.latest();
                spot = new Spot(chosen.placeId(), now.modernName(), then.historicalName(), chosen.latitude(), chosen.longitude(),
                        chosen.type(), chosen.type().label(), chosen.dateOriginal(), date == null ? null : date.getYear());
                // nur ein Ort, der in der Rangfolge davor steht und nicht ohnehin derselbe ist
                passedOver = own.stream().takeWhile(r -> r != chosen)
                        .filter(r -> r.type() != chosen.type() && !java.util.Objects.equals(r.placeId(), chosen.placeId()))
                        .findFirst().map(r -> unlocated(r, session)).orElse(null);
            }
            Integer year = info.birthYear() != null ? info.birthYear() : spot == null ? null : spot.eventYear();
            int generation = generations.getOrDefault(id, 0);
            String relation = generation == 0 ? null : KinshipTerms.ancestor(generation, info.sex());
            out.add(new BranchPerson(id, info.name(), keys, generation, relation, info.birthYear(), info.deathYear(), year,
                    spot, unlocated, passedOver,
                    parents.getOrDefault(id, List.of()).stream().map(Parent::id).filter(membership::containsKey).distinct().toList()));
        });
        out.sort(Comparator.comparingInt(BranchPerson::generation).thenComparing(BranchPerson::name));
        return out;
    }

    // ------------------------------------------------------------------ Wo Zweige zusammenkamen

    /** Je Person im Zusammenlauf Vater und Mutter, sofern beide erfasst sind. */
    private static List<Pair> pairs(Set<UUID> children, Map<UUID, List<Parent>> parents) {
        List<Pair> out = new ArrayList<>();
        for (UUID child : children) {
            List<Parent> own = parents.getOrDefault(child, List.of());
            UUID father = own.stream().filter(p -> p.side() == 'F').map(Parent::id).findFirst().orElse(null);
            UUID mother = own.stream().filter(p -> p.side() == 'M').map(Parent::id).findFirst().orElse(null);
            if (father != null && mother != null && !father.equals(mother)) {
                out.add(new Pair(child, father, mother));
            }
        }
        return out;
    }

    private List<Marriage> marriages(UUID treeId, List<Pair> pairs) {
        if (pairs.isEmpty()) {
            return List.of();
        }
        return jdbc.sql("SELECT a.person_id AS one, b.person_id AS other, e.date_original, e.date_earliest, e.date_latest, e.place_id, "
                        + "e.place_original FROM family_members a "
                        + "JOIN family_members b ON b.family_id = a.family_id AND b.role = 'PARTNER' AND b.person_id <> a.person_id "
                        + "JOIN events e ON e.family_id = a.family_id AND e.type = 'MARR' "
                        + "WHERE a.role = 'PARTNER' AND e.tree_id = :tree AND a.person_id IN (:ids) "
                        + "ORDER BY e.date_earliest NULLS LAST, e.id")
                .param("tree", treeId).param("ids", pairs.stream().map(Pair::fatherId).toList())
                .query((rs, i) -> new Marriage(rs.getObject("one", UUID.class), rs.getObject("other", UUID.class),
                        rs.getString("date_original"), rs.getObject("date_earliest", LocalDate.class),
                        rs.getObject("date_latest", LocalDate.class), rs.getObject("place_id", UUID.class), rs.getString("place_original")))
                .list();
    }

    /** Bei mehreren Heiratseintraegen zaehlt der erste mit Ort, sonst der erste. */
    private static List<Couple> couples(List<Pair> pairs, List<Marriage> marriages, HistoricalContextService.Session session) {
        return pairs.stream().map(pair -> {
            List<Marriage> own = marriages.stream()
                    .filter(m -> m.one().equals(pair.fatherId()) && m.other().equals(pair.motherId())).toList();
            Marriage chosen = own.stream().filter(m -> m.placeId() != null || hasText(m.placeOriginal())).findFirst()
                    .orElse(own.isEmpty() ? null : own.get(0));
            return new Couple(pair.childId(), pair.fatherId(), pair.motherId(), chosen == null ? null : wedding(chosen, session));
        }).toList();
    }

    private static Wedding wedding(Marriage m, HistoricalContextService.Session session) {
        LocalDate date = m.earliest() != null ? m.earliest() : m.latest();
        String place = m.placeOriginal();
        String historical = null;
        if (m.placeId() != null) {
            place = session.context(m.placeId(), null, null).modernName();
            historical = session.context(m.placeId(), m.earliest(), m.latest()).historicalName();
        }
        return new Wedding(m.dateOriginal(), date == null ? null : date.getYear(), m.placeId(), hasText(place) ? place : null, historical);
    }

    // ------------------------------------------------------------------ Zum Pruefen

    private static List<LifeCheck> checks(List<BranchPerson> persons, Map<UUID, List<EventRow>> byPerson,
                                          HistoricalContextService.Session session) {
        Map<String, LifeCheck> out = new LinkedHashMap<>();   // je Person, Regel und Ortspaar nur einmal
        for (BranchPerson person : persons) {
            List<EventRow> own = new ArrayList<>(byPerson.getOrDefault(person.id(), List.of()));
            own.sort(Comparator.comparingInt(r -> PREFERENCE.indexOf(r.type())));
            for (int i = 0; i < own.size(); i++) {
                for (int j = i + 1; j < own.size(); j++) {
                    EventRow a = own.get(i);
                    EventRow b = own.get(j);
                    CheckRule rule = rule(a, b);
                    if (rule == null || (a.placeId() != null && a.placeId().equals(b.placeId()))) {
                        continue;
                    }
                    Integer km = null;
                    String regionA = null;
                    String regionB = null;
                    if (a.latitude() != null && a.longitude() != null && b.latitude() != null && b.longitude() != null) {
                        km = (int) Math.round(kilometres(a, b));
                        if (km < FAR_KM) {
                            continue;
                        }
                    } else {
                        String[] first = hierarchy(a.placeOriginal());
                        String[] second = hierarchy(b.placeOriginal());
                        if (first == null || second == null || !first[1].equalsIgnoreCase(second[1]) || first[0].equalsIgnoreCase(second[0])) {
                            continue;
                        }
                        regionA = first[0];
                        regionB = second[0];
                    }
                    String key = person.id() + "|" + rule + "|" + placeKey(a) + "|" + placeKey(b);
                    out.putIfAbsent(key, new LifeCheck(person.id(), rule, mention(a, regionA, session), mention(b, regionB, session), km));
                }
            }
        }
        // die weitesten zuerst, ohne Entfernung ans Ende
        return out.values().stream()
                .sorted(Comparator.comparing(LifeCheck::km, Comparator.nullsLast(Comparator.<Integer>reverseOrder()))).toList();
    }

    /** a steht in der Rangfolge der Ereignisarten nicht hinter b. */
    private static CheckRule rule(EventRow a, EventRow b) {
        if (a.type() == EventType.BIRT && BAPTISMS.contains(b.type()) && withinAYear(a, b)) {
            return CheckRule.BIRTH_BAPTISM;
        }
        if (a.type() == EventType.DEAT && b.type() == EventType.BURI && withinAYear(a, b)) {
            return CheckRule.DEATH_BURIAL;
        }
        return exactDay(a) && exactDay(b) && a.earliest().equals(b.earliest()) ? CheckRule.SAME_DAY : null;
    }

    private static boolean withinAYear(EventRow a, EventRow b) {
        return a.earliest() == null || b.earliest() == null || Math.abs(ChronoUnit.DAYS.between(a.earliest(), b.earliest())) <= 366;
    }

    private static boolean exactDay(EventRow r) {
        return r.earliest() != null && r.earliest().equals(r.latest());
    }

    private static double kilometres(EventRow a, EventRow b) {
        double north = (a.latitude() - b.latitude()) * 111.2;
        double east = (a.longitude() - b.longitude()) * 111.2 * Math.cos(Math.toRadians((a.latitude() + b.latitude()) / 2));
        return Math.hypot(north, east);
    }

    /** Bundesland und Staat aus der ueblichen vierteiligen Angabe "Ort, Kreis, Land, Staat"; sonst null. */
    private static String[] hierarchy(String text) {
        if (text == null) {
            return null;
        }
        String[] parts = text.split(",", -1);
        if (parts.length != 4 || parts[2].isBlank() || parts[3].isBlank()) {
            return null;
        }
        return new String[] {parts[2].trim(), parts[3].trim()};
    }

    private static String placeKey(EventRow r) {
        return r.placeId() == null ? r.placeOriginal() : r.placeId().toString();
    }

    private static Mention mention(EventRow r, String region, HistoricalContextService.Session session) {
        UnlocatedPlace place = unlocated(r, session);
        return new Mention(place.placeId(), place.name(), region, place.eventLabel(), r.dateOriginal());
    }

    private static boolean hasText(String s) {
        return s != null && !s.isBlank();
    }

    private static UnlocatedPlace unlocated(EventRow r, HistoricalContextService.Session session) {
        String name = r.placeId() == null ? r.placeOriginal() : session.context(r.placeId(), null, null).modernName();
        return new UnlocatedPlace(r.placeId(), name, r.type().label());
    }
}
