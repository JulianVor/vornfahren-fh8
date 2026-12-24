package de.vornfahren.kinship;

import de.vornfahren.common.web.NotFoundException;
import de.vornfahren.person.Sex;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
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
 * Beantwortet "Wie ist A mit B verwandt?": zuerst Blutsverwandtschaft ueber die naechsten gemeinsamen Vorfahren, sonst
 * Verwandtschaft ueber Adoption/Pflege, durch Heirat (Schwager, Stiefvater ...) und zuletzt die kuerzeste Verbindung ueber
 * Eltern, Kinder und Partner. Es wird nur ausgesagt, was erfasst ist; fehlende Angaben werden benannt.
 */
@Service
@Transactional(readOnly = true)
public class KinshipService {

    public enum Kind { SAME, BLOOD, NON_BIOLOGICAL, SPOUSE, IN_LAW, CONNECTED, GODPARENT, NONE }

    public record PersonRef(UUID id, String name, Sex sex, Integer birthYear, Integer deathYear) {
    }

    /**
     * Eine Verwandtschaftslinie ueber gemeinsame Vorfahren.
     *
     * @param pathA von A hinauf bis unmittelbar unter die gemeinsamen Vorfahren (A zuerst); leer, wenn A selbst der Vorfahr ist
     * @param pathB entsprechend fuer B
     */
    public record Line(List<PersonRef> ancestors, String term, String reverseTerm, int generationsA, int generationsB, boolean half,
                       List<PersonRef> pathA, List<PersonRef> pathB) {
    }

    /** Richtung eines Schritts, vom Vorgaenger aus gesehen. */
    public enum StepType { PARENT, CHILD, PARTNER }

    /** Schritt einer Verbindung: link beschreibt, was diese Person fuer die vorherige ist ("Mutter", "Ehemann" ...). */
    public record Step(PersonRef person, String link, StepType type) {
    }

    /** Ein Satz zu einer Verbindung ueber eine Patenschaft samt den genannten Personen. Das ist keine Verwandtschaft. */
    public record GodparentStep(String text, List<PersonRef> persons) {
    }

    public record Relationship(PersonRef from, PersonRef to, Kind kind, String summary, String reverseSummary, List<Line> lines,
                               int moreLines, List<Step> connection, List<String> notes, List<GodparentStep> godparent) {
        public Relationship(PersonRef from, PersonRef to, Kind kind, String summary, String reverseSummary, List<Line> lines,
                            int moreLines, List<Step> connection, List<String> notes) {
            this(from, to, kind, summary, reverseSummary, lines, moreLines, connection, notes, List.of());
        }
    }

    private static final int MAX_LINES = 5;
    private static final Set<String> BIOLOGICAL = Set.of("BIRTH", "UNKNOWN");

    private final JdbcClient jdbc;

    public KinshipService(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    // ------------------------------------------------------------------ Datenbestand eines Stammbaums

    private record Couple(boolean married, boolean former) {
    }

    private record ParentLink(UUID parent, boolean biological) {
    }

    private static final class Graph {
        final Map<UUID, PersonRef> persons = new HashMap<>();
        final Map<UUID, List<ParentLink>> parents = new HashMap<>();
        final Map<UUID, List<UUID>> children = new HashMap<>();
        final Map<UUID, Map<UUID, Couple>> partners = new HashMap<>();

        List<UUID> parentsOf(UUID id, boolean biologicalOnly) {
            return parents.getOrDefault(id, List.of()).stream().filter(p -> !biologicalOnly || p.biological()).map(ParentLink::parent)
                    .distinct().toList();
        }

        Map<UUID, Couple> partnersOf(UUID id) {
            return partners.getOrDefault(id, Map.of());
        }
    }

    private record Member(UUID family, UUID person, String role, String relation) {
    }

    private Graph load(UUID treeId) {
        Graph g = new Graph();
        jdbc.sql("SELECT id, display_name, sex, birth_year_from, death_year_from FROM persons WHERE tree_id = :tree").param("tree", treeId)
                .query((rs, i) -> new PersonRef(rs.getObject("id", UUID.class), rs.getString("display_name"), Sex.valueOf(rs.getString("sex")),
                        (Integer) rs.getObject("birth_year_from"), (Integer) rs.getObject("death_year_from")))
                .list().forEach(p -> g.persons.put(p.id(), p));
        Map<UUID, Couple> families = new HashMap<>();
        jdbc.sql("SELECT id, partnership_type, status FROM families WHERE tree_id = :tree").param("tree", treeId)
                .query((rs, i) -> Map.entry(rs.getObject("id", UUID.class),
                        new Couple("MARRIAGE".equals(rs.getString("partnership_type")), "DIVORCED".equals(rs.getString("status")))))
                .list().forEach(e -> families.put(e.getKey(), e.getValue()));
        Map<UUID, List<Member>> members = new LinkedHashMap<>();
        jdbc.sql("SELECT m.family_id, m.person_id, m.role, m.child_relation FROM family_members m JOIN families f ON f.id = m.family_id "
                        + "WHERE f.tree_id = :tree ORDER BY m.family_id, m.role, m.position, m.person_id").param("tree", treeId)
                .query((rs, i) -> new Member(rs.getObject("family_id", UUID.class), rs.getObject("person_id", UUID.class),
                        rs.getString("role"), rs.getString("child_relation")))
                .list().forEach(m -> members.computeIfAbsent(m.family(), k -> new ArrayList<>()).add(m));
        for (var entry : members.entrySet()) {
            List<UUID> couple = entry.getValue().stream().filter(m -> "PARTNER".equals(m.role())).map(Member::person).toList();
            for (UUID a : couple) {
                for (UUID b : couple) {
                    if (!a.equals(b)) {
                        g.partners.computeIfAbsent(a, k -> new LinkedHashMap<>()).put(b, families.get(entry.getKey()));
                    }
                }
            }
            for (Member child : entry.getValue()) {
                if (!"CHILD".equals(child.role())) {
                    continue;
                }
                boolean biological = child.relation() == null || BIOLOGICAL.contains(child.relation());
                for (UUID parent : couple) {
                    g.parents.computeIfAbsent(child.person(), k -> new ArrayList<>()).add(new ParentLink(parent, biological));
                    g.children.computeIfAbsent(parent, k -> new ArrayList<>()).add(child.person());
                }
            }
        }
        return g;
    }

    // ------------------------------------------------------------------ Einstieg

    public Relationship relationship(UUID treeId, UUID fromId, UUID toId) {
        Graph g = load(treeId);
        PersonRef a = require(g, fromId, treeId);
        PersonRef b = require(g, toId, treeId);
        Relationship family = familyRelationship(g, a, b);
        if (a.id().equals(b.id())) {
            return family;
        }
        return withGodparents(treeId, g, family);
    }

    /** Verbindung ausschliesslich ueber Eltern, Kinder und Partner. */
    private Relationship familyRelationship(Graph g, PersonRef a, PersonRef b) {
        UUID fromId = a.id();
        UUID toId = b.id();
        if (fromId.equals(toId)) {
            return new Relationship(a, b, Kind.SAME, "Es ist zweimal dieselbe Person gewählt.", null, List.of(), 0, List.of(), List.of());
        }
        List<String> notes = new ArrayList<>();

        List<Line> blood = lines(g, a, b, true, notes);
        if (!blood.isEmpty()) {
            return byLines(a, b, Kind.BLOOD, blood, notes);
        }
        Couple direct = g.partnersOf(fromId).get(toId);
        if (direct != null) {
            return new Relationship(a, b, Kind.SPOUSE, sentence(a, KinshipTerms.partner(a.sex(), direct.married(), direct.former()), b),
                    sentence(b, KinshipTerms.partner(b.sex(), direct.married(), direct.former()), a), List.of(), 0,
                    List.of(new Step(a, null, null),
                            new Step(b, KinshipTerms.partner(b.sex(), direct.married(), direct.former()), StepType.PARTNER)), notes);
        }
        notes.clear();
        List<Line> adoptive = lines(g, a, b, false, notes);
        if (!adoptive.isEmpty()) {
            notes.add("Nicht blutsverwandt: Mindestens eine Eltern-Kind-Verbindung ist als Adoption, Pflege- oder Stiefverhältnis erfasst.");
            return byLines(a, b, Kind.NON_BIOLOGICAL, adoptive, notes);
        }
        notes.clear();
        List<Step> path = shortestPath(g, a, b);
        Relationship inLaw = inLaw(g, a, b, path);
        if (inLaw != null) {
            return inLaw;
        }
        if (!path.isEmpty()) {
            return new Relationship(a, b, Kind.CONNECTED,
                    a.name() + " und " + b.name() + " sind nicht blutsverwandt, aber über " + (path.size() - 1) + " Schritte miteinander verbunden.",
                    null, List.of(), 0, path, List.of());
        }
        return new Relationship(a, b, Kind.NONE, "Zwischen " + a.name() + " und " + b.name() + " ist keine Verbindung erfasst.", null,
                List.of(), 0, List.of(), List.of("Das heißt nicht, dass sie nicht verwandt sind – möglicherweise fehlen noch Eltern oder Partner."));
    }

    // ------------------------------------------------------------------ Patenschaften (keine Verwandtschaft)

    private record Sponsorship(UUID godparent, UUID godchild, String date) {
    }

    /** Eine Person selbst (link = null) oder ein Patenkind bzw. Pate, ueber den eine Verbindung laufen kann. */
    private record Anchor(UUID person, Sponsorship link) {
    }

    private record Bridge(Anchor a, Anchor b, Relationship between, int weight) {
    }

    private static final int MAX_ANCHORS = 25;

    private Relationship withGodparents(UUID treeId, Graph g, Relationship family) {
        PersonRef a = family.from();
        PersonRef b = family.to();
        List<Sponsorship> all = jdbc.sql("SELECT x.person_id AS godparent, e.person_id AS godchild, e.date_original "
                        + "FROM event_participants x JOIN events e ON e.id = x.event_id "
                        + "WHERE e.tree_id = :tree AND x.role = 'GODPARENT' AND e.person_id IS NOT NULL "
                        + "AND (x.person_id IN (:a, :b) OR e.person_id IN (:a, :b)) ORDER BY e.date_earliest NULLS LAST, e.id, x.sort_order")
                .param("tree", treeId).param("a", a.id()).param("b", b.id())
                .query((rs, i) -> new Sponsorship(rs.getObject("godparent", UUID.class), rs.getObject("godchild", UUID.class),
                        rs.getString("date_original")))
                .list();

        List<GodparentStep> direct = all.stream()
                .filter(s -> (s.godparent().equals(a.id()) && s.godchild().equals(b.id()))
                        || (s.godparent().equals(b.id()) && s.godchild().equals(a.id())))
                .map(s -> sentence(g, s)).distinct().toList();
        if (family.kind() != Kind.NONE) {
            return direct.isEmpty() ? family : copy(family, family.kind(), family.summary(), family.notes(), direct);
        }
        if (!direct.isEmpty()) {
            return copy(family, Kind.GODPARENT, a.name() + " und " + b.name() + " sind nicht als verwandt erfasst, aber durch eine Patenschaft verbunden.",
                    List.of("Eine Patenschaft ist keine Verwandtschaft."), direct);
        }
        Bridge best = null;
        for (Anchor from : anchors(a.id(), all)) {
            for (Anchor to : anchors(b.id(), all)) {
                if (from.link() == null && to.link() == null) {
                    continue;   // das war bereits die Familienverbindung
                }
                Relationship between = familyRelationship(g, g.persons.get(from.person()), g.persons.get(to.person()));
                if (between.kind() == Kind.NONE) {
                    continue;
                }
                int weight = weight(between) + (from.link() == null ? 0 : 1) + (to.link() == null ? 0 : 1);
                if (best == null || weight < best.weight()) {
                    best = new Bridge(from, to, between, weight);
                }
            }
        }
        if (best == null) {
            List<String> notes = new ArrayList<>(family.notes());
            for (PersonRef p : List.of(a, b)) {
                if (g.parents.getOrDefault(p.id(), List.of()).isEmpty() && g.children.getOrDefault(p.id(), List.of()).isEmpty()
                        && g.partnersOf(p.id()).isEmpty()) {
                    notes.add(p.name() + " ist in keiner Familie als Kind oder Partner erfasst.");
                }
            }
            return copy(family, Kind.NONE, family.summary(), notes, List.of());
        }
        List<GodparentStep> steps = new ArrayList<>();
        if (best.a().link() != null) {
            steps.add(sentence(g, best.a().link()));
        }
        if (best.between().kind() != Kind.SAME) {
            steps.add(new GodparentStep(best.between().summary(), List.of(best.between().from(), best.between().to())));
        }
        if (best.b().link() != null) {
            steps.add(sentence(g, best.b().link()));
        }
        return copy(family, Kind.GODPARENT,
                a.name() + " und " + b.name() + " sind nicht als verwandt erfasst, aber über eine Patenschaft verbunden.",
                List.of("Eine Patenschaft ist keine Verwandtschaft. Ob die Beteiligten darüber hinaus verwandt waren, geht aus den erfassten Daten nicht hervor."),
                steps);
    }

    private static List<Anchor> anchors(UUID person, List<Sponsorship> all) {
        List<Anchor> out = new ArrayList<>();
        out.add(new Anchor(person, null));
        for (Sponsorship s : all) {
            if (s.godparent().equals(person)) {
                out.add(new Anchor(s.godchild(), s));
            } else if (s.godchild().equals(person)) {
                out.add(new Anchor(s.godparent(), s));
            }
        }
        return out.size() > MAX_ANCHORS ? out.subList(0, MAX_ANCHORS) : out;
    }

    /** Je kleiner, desto enger: Blutsverwandtschaft vor Heirat vor langer Kette. */
    private static int weight(Relationship r) {
        return switch (r.kind()) {
            case SAME -> 0;
            case BLOOD -> 10 + r.lines().get(0).generationsA() + r.lines().get(0).generationsB();
            case SPOUSE -> 11;
            case NON_BIOLOGICAL -> 100 + r.lines().get(0).generationsA() + r.lines().get(0).generationsB();
            case IN_LAW -> 200 + r.connection().size();
            default -> 300 + r.connection().size();
        };
    }

    private static GodparentStep sentence(Graph g, Sponsorship s) {
        PersonRef godparent = g.persons.get(s.godparent());
        PersonRef godchild = g.persons.get(s.godchild());
        String role = KinshipTerms.pick(godparent.sex(), "war Pate", "war Patin", "war Pate bzw. Patin");
        return new GodparentStep(godparent.name() + " " + role + " bei der Taufe von " + godchild.name()
                + (s.date() == null ? "" : " (" + s.date() + ")") + ".", List.of(godparent, godchild));
    }

    private static Relationship copy(Relationship r, Kind kind, String summary, List<String> notes, List<GodparentStep> godparent) {
        return new Relationship(r.from(), r.to(), kind, summary, r.reverseSummary(), r.lines(), r.moreLines(), r.connection(), notes, godparent);
    }

    private static PersonRef require(Graph g, UUID id, UUID treeId) {
        PersonRef p = g.persons.get(id);
        if (p == null) {
            throw new NotFoundException("Person im Stammbaum " + treeId, id);
        }
        return p;
    }

    private static String sentence(PersonRef a, String term, PersonRef b) {
        return a.name() + " ist " + term + " von " + b.name() + ".";
    }

    private static Relationship byLines(PersonRef a, PersonRef b, Kind kind, List<Line> lines, List<String> notes) {
        Line closest = lines.get(0);
        List<Line> shown = lines.stream().limit(MAX_LINES).toList();
        if (lines.size() > 1) {
            notes.add("Es gibt mehrere Verwandtschaftslinien; die engste steht oben.");
        }
        return new Relationship(a, b, kind, sentence(a, closest.term(), b), sentence(b, closest.reverseTerm(), a), shown,
                lines.size() - shown.size(), List.of(), notes);
    }

    // ------------------------------------------------------------------ Linien ueber gemeinsame Vorfahren

    private record Reached(int generations, UUID via) {
    }

    /** Alle Vorfahren (einschliesslich der Person selbst) mit kuerzestem Abstand. */
    private static Map<UUID, Reached> ancestors(Graph g, UUID start, boolean biologicalOnly) {
        Map<UUID, Reached> seen = new LinkedHashMap<>();
        seen.put(start, new Reached(0, null));
        Deque<UUID> queue = new ArrayDeque<>(List.of(start));
        while (!queue.isEmpty()) {
            UUID current = queue.poll();
            for (UUID parent : g.parentsOf(current, biologicalOnly)) {
                if (!seen.containsKey(parent)) {
                    seen.put(parent, new Reached(seen.get(current).generations() + 1, current));
                    queue.add(parent);
                }
            }
        }
        return seen;
    }

    private static List<UUID> pathBelow(Map<UUID, Reached> reached, UUID ancestor) {
        List<UUID> down = new ArrayList<>();
        UUID current = reached.get(ancestor).via();
        while (current != null) {
            down.add(current);
            current = reached.get(current).via();
        }
        java.util.Collections.reverse(down);   // Person zuerst
        return down;
    }

    private List<Line> lines(Graph g, PersonRef a, PersonRef b, boolean biologicalOnly, List<String> notes) {
        Map<UUID, Reached> upA = ancestors(g, a.id(), biologicalOnly);
        Map<UUID, Reached> upB = ancestors(g, b.id(), biologicalOnly);
        Set<UUID> common = new LinkedHashSet<>(upA.keySet());
        common.retainAll(upB.keySet());
        // nur die naechsten: Vorfahren eines anderen gemeinsamen Vorfahren zaehlen nicht gesondert
        Set<UUID> higher = new java.util.HashSet<>();
        Deque<UUID> queue = new ArrayDeque<>(common);
        while (!queue.isEmpty()) {
            for (UUID parent : g.parentsOf(queue.poll(), biologicalOnly)) {
                if (higher.add(parent)) {
                    queue.add(parent);
                }
            }
        }
        List<UUID> nearest = common.stream().filter(c -> !higher.contains(c)).toList();

        // Elternpaare zu einer Linie zusammenfassen
        Map<String, List<UUID>> grouped = new LinkedHashMap<>();
        for (UUID c : nearest) {
            String key = upA.get(c).generations() + "/" + upB.get(c).generations() + "/" + upA.get(c).via() + "/" + upB.get(c).via();
            grouped.computeIfAbsent(key, k -> new ArrayList<>()).add(c);
        }
        List<Line> lines = new ArrayList<>();
        for (List<UUID> couple : grouped.values()) {
            UUID first = couple.get(0);
            int ga = upA.get(first).generations();
            int gb = upB.get(first).generations();
            boolean half = false;
            if (ga > 0 && gb > 0 && couple.size() == 1) {
                // Voll- oder Halbverwandtschaft entscheidet sich an den beiden Kindern des gemeinsamen Vorfahren
                List<UUID> pa = g.parentsOf(upA.get(first).via(), biologicalOnly);
                List<UUID> pb = g.parentsOf(upB.get(first).via(), biologicalOnly);
                if (pa.size() >= 2 && pb.size() >= 2) {
                    half = true;
                } else {
                    String note = "Ob voll- oder halbblütig verwandt, ist offen: Bei mindestens einem Zweig ist nur ein Elternteil erfasst.";
                    if (!notes.contains(note)) {
                        notes.add(note);
                    }
                }
            }
            lines.add(new Line(couple.stream().map(g.persons::get).toList(), KinshipTerms.blood(ga, gb, a.sex(), half),
                    KinshipTerms.blood(gb, ga, b.sex(), half), ga, gb, half,
                    pathBelow(upA, first).stream().map(g.persons::get).toList(),
                    pathBelow(upB, first).stream().map(g.persons::get).toList()));
        }
        lines.sort(Comparator.comparingInt((Line l) -> l.generationsA() + l.generationsB())
                .thenComparingInt(l -> Math.max(l.generationsA(), l.generationsB())));
        return lines;
    }

    // ------------------------------------------------------------------ durch Heirat

    private record Affinity(int distance, String summary, String reverse) {
    }

    /** Verwandtschaft ueber genau eine Partnerschaft; die engste Blutsverbindung gewinnt. */
    private Relationship inLaw(Graph g, PersonRef a, PersonRef b, List<Step> path) {
        List<Affinity> found = new ArrayList<>();
        // A ist Partner von X, X ist mit B blutsverwandt
        for (var e : g.partnersOf(a.id()).entrySet()) {
            PersonRef x = g.persons.get(e.getKey());
            List<Line> l = lines(g, x, b, true, new ArrayList<>());
            if (l.isEmpty()) {
                continue;
            }
            Line line = l.get(0);
            int ga = line.generationsA();
            int gb = line.generationsB();
            String special = null;
            String back = null;
            if (ga == 0 && gb == 1) {
                special = KinshipTerms.pick(a.sex(), "Stiefvater", "Stiefmutter", "Stiefelternteil");
                back = KinshipTerms.pick(b.sex(), "Stiefsohn", "Stieftochter", "Stiefkind");
            } else if (ga == 1 && gb == 0) {
                special = KinshipTerms.pick(a.sex(), "Schwiegersohn", "Schwiegertochter", "Schwiegerkind");
                back = KinshipTerms.pick(b.sex(), "Schwiegervater", "Schwiegermutter", "Schwiegerelternteil");
            } else if (ga == 1 && gb == 1) {
                special = KinshipTerms.pick(a.sex(), "Schwager", "Schwägerin", "Schwager bzw. Schwägerin");
                back = KinshipTerms.pick(b.sex(), "Schwager", "Schwägerin", "Schwager bzw. Schwägerin");
            }
            String partnerWord = KinshipTerms.partner(a.sex(), e.getValue().married(), e.getValue().former());
            String detail = a.name() + " ist " + partnerWord + " von " + x.name() + ", und " + x.name() + " ist " + line.term() + " von " + b.name() + ".";
            found.add(new Affinity(ga + gb, special == null ? detail : sentence(a, special, b), back == null ? null : sentence(b, back, a)));
        }
        // A ist mit Y blutsverwandt, Y ist Partner von B
        for (var e : g.partnersOf(b.id()).entrySet()) {
            PersonRef y = g.persons.get(e.getKey());
            List<Line> l = lines(g, a, y, true, new ArrayList<>());
            if (l.isEmpty()) {
                continue;
            }
            Line line = l.get(0);
            int ga = line.generationsA();
            int gb = line.generationsB();
            String special = null;
            String back = null;
            if (ga == 0 && gb == 1) {
                special = KinshipTerms.pick(a.sex(), "Schwiegervater", "Schwiegermutter", "Schwiegerelternteil");
                back = KinshipTerms.pick(b.sex(), "Schwiegersohn", "Schwiegertochter", "Schwiegerkind");
            } else if (ga == 1 && gb == 0) {
                special = KinshipTerms.pick(a.sex(), "Stiefsohn", "Stieftochter", "Stiefkind");
                back = KinshipTerms.pick(b.sex(), "Stiefvater", "Stiefmutter", "Stiefelternteil");
            } else if (ga == 1 && gb == 1) {
                special = KinshipTerms.pick(a.sex(), "Schwager", "Schwägerin", "Schwager bzw. Schwägerin");
                back = KinshipTerms.pick(b.sex(), "Schwager", "Schwägerin", "Schwager bzw. Schwägerin");
            }
            String partnerWord = KinshipTerms.partner(y.sex(), e.getValue().married(), e.getValue().former());
            String detail = a.name() + " ist " + line.term() + " von " + y.name() + ", und " + y.name() + " ist " + partnerWord + " von " + b.name() + ".";
            found.add(new Affinity(ga + gb, special == null ? detail : sentence(a, special, b), back == null ? null : sentence(b, back, a)));
        }
        return found.stream().min(Comparator.comparingInt(Affinity::distance))
                .map(f -> new Relationship(a, b, Kind.IN_LAW, f.summary(), f.reverse(), List.of(), 0, path,
                        List.of("Verwandtschaft durch Heirat bzw. Partnerschaft, nicht durch Abstammung.")))
                .orElse(null);
    }

    // ------------------------------------------------------------------ kuerzeste Verbindung

    private record Hop(UUID from, String link, StepType type) {
    }

    private static List<Step> shortestPath(Graph g, PersonRef a, PersonRef b) {
        Map<UUID, Hop> seen = new HashMap<>();
        seen.put(a.id(), new Hop(null, null, null));
        Deque<UUID> queue = new ArrayDeque<>(List.of(a.id()));
        while (!queue.isEmpty() && !seen.containsKey(b.id())) {
            UUID current = queue.poll();
            for (ParentLink p : g.parents.getOrDefault(current, List.of())) {
                Sex s = g.persons.get(p.parent()).sex();
                visit(seen, queue, current, p.parent(), p.biological() ? KinshipTerms.pick(s, "Vater", "Mutter", "Elternteil")
                        : KinshipTerms.pick(s, "Adoptiv-/Pflegevater", "Adoptiv-/Pflegemutter", "Adoptiv-/Pflegeelternteil"), StepType.PARENT);
            }
            for (UUID child : g.children.getOrDefault(current, List.of())) {
                visit(seen, queue, current, child, KinshipTerms.pick(g.persons.get(child).sex(), "Sohn", "Tochter", "Kind"), StepType.CHILD);
            }
            for (var partner : g.partnersOf(current).entrySet()) {
                visit(seen, queue, current, partner.getKey(), KinshipTerms.partner(g.persons.get(partner.getKey()).sex(),
                        partner.getValue().married(), partner.getValue().former()), StepType.PARTNER);
            }
        }
        if (!seen.containsKey(b.id())) {
            return List.of();
        }
        List<Step> steps = new ArrayList<>();
        for (UUID id = b.id(); id != null; id = seen.get(id).from()) {
            steps.add(new Step(g.persons.get(id), seen.get(id).link(), seen.get(id).type()));
        }
        java.util.Collections.reverse(steps);
        return steps;
    }

    private static void visit(Map<UUID, Hop> seen, Deque<UUID> queue, UUID from, UUID to, String link, StepType type) {
        if (!seen.containsKey(to)) {
            seen.put(to, new Hop(from, link, type));
            queue.add(to);
        }
    }
}
