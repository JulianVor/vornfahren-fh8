package de.vornfahren.surname;

import de.vornfahren.common.web.BusinessRuleException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Haeufigste Nachnamen eines Stammbaums mit ihren Schreibweisen. Je Person zaehlt der Geburtsname (Ehenamen nie).
 *
 * <p>Zusammengezaehlt wird nur, wenn es dafuer einen Grund gibt:
 * <ul>
 *   <li>praktisch gleich gesprochene Schreibweisen (Meyer/Meier, Hofmann/Hoffmann),</li>
 *   <li>ein belegter Uebergang bei zugleich aehnlicher Schreibung: Kind traegt eine andere Schreibweise als der Vater
 *       (ohne erfassten Vater: als die Mutter), oder eine Person ist unter beiden Schreibweisen erfasst,</li>
 *   <li>eine eigene Entscheidung.</li>
 * </ul>
 * Nur aehnlich geschriebene Namen ohne solchen Beleg werden vorgeschlagen, aber nicht zusammengezaehlt.
 */
@Service
@Transactional
public class SurnameService {

    /** Mindestaehnlichkeit fuer belegte Uebergaenge (Lindfett/Lindfeld 0,75). */
    static final double EVIDENCE_SIMILARITY = 0.6;
    private static final int MAX_SUGGESTIONS = 100;

    public record Variant(String surname, int persons, Integer firstBirthYear, Integer lastBirthYear, List<String> reasons) {
    }

    public record Group(String name, int persons, List<Variant> variants) {
    }

    public record Suggestion(String a, int personsA, String b, int personsB, String reason) {
    }

    public record Decision(String a, String b, boolean same) {
    }

    /** godparentOnly: Personen ohne Familie, die nur als Paten erfasst sind; includeGodparents sagt, ob sie mitgezaehlt wurden. */
    public record SurnameReport(int personsTotal, int personsWithSurname, int spellings, int groupCount, List<Group> groups,
                                List<Suggestion> suggestions, List<Decision> decisions, int godparentOnly, boolean includeGodparents) {
    }

    private record Name(UUID person, String surname, String type, boolean primary) {
    }

    private final JdbcClient jdbc;

    public SurnameService(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    // ------------------------------------------------------------------ Auswertung

    private static final class Spelling {
        final String key;
        final Map<String, Integer> writings = new LinkedHashMap<>();
        int persons;
        Integer first;
        Integer last;

        Spelling(String key) {
            this.key = key;
        }

        String display() {
            return writings.entrySet().stream().max(Map.Entry.comparingByValue()).map(Map.Entry::getKey).orElse(key);
        }
    }

    private static String key(String surname) {
        return surname.strip().toLowerCase(Locale.ROOT);
    }

    private static boolean placeholder(String surname) {
        return surname == null || SurnameSimilarity.fold(surname).length() < 2
                || surname.strip().toLowerCase(Locale.ROOT).matches("(unbekannt|unknown|nn|n\\.n\\.|\\?+)");
    }

    @Transactional(readOnly = true)
    public SurnameReport report(UUID treeId, int limit, boolean includeGodparents) {
        Map<UUID, List<Name>> names = new LinkedHashMap<>();
        jdbc.sql("SELECT n.person_id, n.surname, n.name_type, n.is_primary FROM person_names n JOIN persons p ON p.id = n.person_id "
                        + "WHERE p.tree_id = :tree ORDER BY n.person_id, (n.name_type = 'BIRTH') DESC, n.is_primary DESC, n.sort_order")
                .param("tree", treeId)
                .query((rs, i) -> new Name(rs.getObject("person_id", UUID.class), rs.getString("surname"), rs.getString("name_type"),
                        rs.getBoolean("is_primary")))
                .list().forEach(n -> names.computeIfAbsent(n.person(), k -> new ArrayList<>()).add(n));
        Map<UUID, Integer> birthYears = new HashMap<>();
        Map<UUID, String> sexes = new HashMap<>();
        jdbc.sql("SELECT id, sex, birth_year_from FROM persons WHERE tree_id = :tree").param("tree", treeId)
                .query((rs, i) -> {
                    UUID id = rs.getObject("id", UUID.class);
                    sexes.put(id, rs.getString("sex"));
                    Integer year = (Integer) rs.getObject("birth_year_from");
                    if (year != null) {
                        birthYears.put(id, year);
                    }
                    return id;
                }).list();

        Set<UUID> godparentOnly = new HashSet<>(jdbc.sql("SELECT p.id FROM persons p WHERE p.tree_id = :tree "
                        + "AND NOT EXISTS (SELECT 1 FROM family_members m WHERE m.person_id = p.id) "
                        + "AND EXISTS (SELECT 1 FROM event_participants x WHERE x.person_id = p.id AND x.role = 'GODPARENT')")
                .param("tree", treeId).query(UUID.class).list());
        if (!includeGodparents) {
            names.keySet().removeAll(godparentOnly);
        }

        Map<String, Spelling> spellings = new LinkedHashMap<>();
        Map<UUID, String> birthName = new HashMap<>();
        for (var e : names.entrySet()) {
            // Geburtsname zuerst (Sortierung); Ehenamen zaehlen nie
            e.getValue().stream().filter(n -> !"MARRIED".equals(n.type()) && !placeholder(n.surname())).findFirst().ifPresent(n -> {
                Spelling s = spellings.computeIfAbsent(key(n.surname()), Spelling::new);
                s.writings.merge(n.surname().strip(), 1, Integer::sum);
                s.persons++;
                Integer year = birthYears.get(e.getKey());
                if (year != null) {
                    s.first = s.first == null ? year : Math.min(s.first, year);
                    s.last = s.last == null ? year : Math.max(s.last, year);
                }
                birthName.put(e.getKey(), s.key);
            });
        }

        Map<List<String>, Integer> parentChild = parentChildChanges(treeId, birthName, sexes);
        Map<List<String>, Integer> samePerson = new LinkedHashMap<>();
        for (var e : names.entrySet()) {
            String own = birthName.get(e.getKey());
            e.getValue().stream().filter(n -> own != null && !"MARRIED".equals(n.type()) && !placeholder(n.surname()))
                    .map(n -> key(n.surname())).filter(k -> !k.equals(own) && spellings.containsKey(k)).distinct()
                    .forEach(k -> samePerson.merge(pair(own, k), 1, Integer::sum));
        }

        List<Decision> decisions = decisions(treeId);
        Set<List<String>> blocked = new HashSet<>();
        decisions.stream().filter(d -> !d.same()).forEach(d -> blocked.add(pair(d.a(), d.b())));

        Groups groups = new Groups(spellings.keySet(), blocked);
        Map<String, Set<String>> reasons = new HashMap<>();
        // 1. eigene Entscheidungen
        decisions.stream().filter(d -> d.same() && spellings.containsKey(d.a()) && spellings.containsKey(d.b())).forEach(d -> {
            if (groups.join(d.a(), d.b())) {
                note(reasons, spellings, d.a(), d.b(), "von Ihnen zusammengelegt mit %s");
            }
        });
        // 2. gleich gesprochene Schreibweisen
        Map<String, List<String>> bySound = new LinkedHashMap<>();
        spellings.keySet().forEach(k -> bySound.computeIfAbsent(SurnameSimilarity.soundForm(k), x -> new ArrayList<>()).add(k));
        for (List<String> same : bySound.values()) {
            same.sort(Comparator.comparingInt((String k) -> -spellings.get(k).persons).thenComparing(k -> k));
            for (int i = 1; i < same.size(); i++) {
                if (groups.join(same.get(0), same.get(i))) {
                    note(reasons, spellings, same.get(0), same.get(i), "klingt wie %s");
                }
            }
        }
        // 3. belegte Uebergaenge bei aehnlicher Schreibung
        evidence(groups, reasons, spellings, parentChild, "Eltern → Kind (%dx) mit %%s");
        evidence(groups, reasons, spellings, samePerson, "bei %d Person(en) beide Schreibweisen, auch %%s");

        Map<String, List<Spelling>> members = new LinkedHashMap<>();
        spellings.values().forEach(s -> members.computeIfAbsent(groups.find(s.key), k -> new ArrayList<>()).add(s));
        List<Group> result = members.values().stream().map(list -> {
            list.sort(Comparator.comparingInt((Spelling s) -> -s.persons).thenComparing(s -> s.key));
            List<Variant> variants = list.stream().map(s -> new Variant(s.display(), s.persons, s.first, s.last,
                    List.copyOf(reasons.getOrDefault(s.key, Set.of())))).toList();
            return new Group(list.get(0).display(), list.stream().mapToInt(s -> s.persons).sum(), variants);
        }).sorted(Comparator.comparingInt(Group::persons).reversed().thenComparing(Group::name, String.CASE_INSENSITIVE_ORDER)).toList();

        return new SurnameReport(sexes.size(), birthName.size(), spellings.size(), result.size(),
                result.stream().limit(limit).toList(), suggestions(spellings, groups, blocked, parentChild), decisions,
                godparentOnly.size(), includeGodparents);
    }

    private static List<String> pair(String a, String b) {
        return a.compareTo(b) < 0 ? List.of(a, b) : List.of(b, a);
    }

    private Map<List<String>, Integer> parentChildChanges(UUID treeId, Map<UUID, String> birthName, Map<UUID, String> sexes) {
        Map<UUID, List<UUID>> parents = new LinkedHashMap<>();
        jdbc.sql("SELECT c.person_id AS child, p.person_id AS parent FROM family_members c "
                        + "JOIN family_members p ON p.family_id = c.family_id AND p.role = 'PARTNER' "
                        + "JOIN families f ON f.id = c.family_id "
                        + "WHERE f.tree_id = :tree AND c.role = 'CHILD' AND c.child_relation IN ('BIRTH', 'UNKNOWN')")
                .param("tree", treeId)
                .query((rs, i) -> List.of(rs.getObject("child", UUID.class), rs.getObject("parent", UUID.class)))
                .list().forEach(l -> parents.computeIfAbsent(l.get(0), k -> new ArrayList<>()).add(l.get(1)));
        Map<List<String>, Integer> changes = new LinkedHashMap<>();
        parents.forEach((child, ps) -> {
            String own = birthName.get(child);
            // der Familienname folgt dem Vater; nur ohne erfassten Vater zaehlt die Mutter
            UUID source = ps.stream().filter(p -> "MALE".equals(sexes.get(p))).findFirst().orElse(ps.isEmpty() ? null : ps.get(0));
            String theirs = source == null ? null : birthName.get(source);
            if (own != null && theirs != null && !own.equals(theirs)) {
                changes.merge(pair(own, theirs), 1, Integer::sum);
            }
        });
        return changes;
    }

    private static void evidence(Groups groups, Map<String, Set<String>> reasons, Map<String, Spelling> spellings,
                                 Map<List<String>, Integer> found, String template) {
        found.entrySet().stream().sorted(Map.Entry.<List<String>, Integer>comparingByValue().reversed()).forEach(e -> {
            String a = e.getKey().get(0);
            String b = e.getKey().get(1);
            if (!plausibleVariant(a, b)) {
                return;
            }
            if (groups.join(a, b) || groups.find(a).equals(groups.find(b))) {
                note(reasons, spellings, a, b, String.format(template, e.getValue()));
            }
        });
    }

    private static boolean plausibleVariant(String a, String b) {
        String x = SurnameSimilarity.fold(a);
        String y = SurnameSimilarity.fold(b);
        return !x.isEmpty() && !y.isEmpty() && x.charAt(0) == y.charAt(0) && SurnameSimilarity.similarity(a, b) >= EVIDENCE_SIMILARITY;
    }

    /** Der seltenere Name erhaelt die Begruendung mit Verweis auf den haeufigeren. */
    private static void note(Map<String, Set<String>> reasons, Map<String, Spelling> spellings, String a, String b, String template) {
        boolean aCommon = spellings.get(a).persons >= spellings.get(b).persons;
        String rare = aCommon ? b : a;
        String common = aCommon ? a : b;
        reasons.computeIfAbsent(rare, k -> new LinkedHashSet<>()).add(String.format(template, spellings.get(common).display()));
    }

    private static List<Suggestion> suggestions(Map<String, Spelling> spellings, Groups groups, Set<List<String>> blocked,
                                                Map<List<String>, Integer> parentChild) {
        List<Spelling> all = new ArrayList<>(spellings.values());
        Map<String, String> sounds = new HashMap<>();
        all.forEach(s -> sounds.put(s.key, SurnameSimilarity.soundForm(s.key)));
        List<Suggestion> out = new ArrayList<>();
        for (int i = 0; i < all.size(); i++) {
            for (int j = i + 1; j < all.size(); j++) {
                Spelling a = all.get(i);
                Spelling b = all.get(j);
                String x = sounds.get(a.key);
                String y = sounds.get(b.key);
                if (Math.min(x.length(), y.length()) < 5 || Math.abs(x.length() - y.length()) > 1 || x.charAt(0) != y.charAt(0)
                        || SurnameSimilarity.distance(x, y) > 1 || groups.find(a.key).equals(groups.find(b.key))
                        || blocked.contains(pair(a.key, b.key))) {
                    continue;
                }
                Spelling big = a.persons >= b.persons ? a : b;
                Spelling small = big == a ? b : a;
                out.add(new Suggestion(big.display(), big.persons, small.display(), small.persons,
                        parentChild.containsKey(pair(a.key, b.key)) ? "ähnlich, mit Eltern-Kind-Folge" : "ähnlich geschrieben, ohne Beleg"));
            }
        }
        out.sort(Comparator.comparingInt((Suggestion s) -> -(s.personsA() + s.personsB())).thenComparing(Suggestion::a).thenComparing(Suggestion::b));
        return out.stream().limit(MAX_SUGGESTIONS).toList();
    }

    /** Union-Find, das ausdruecklich getrennte Namen auch ueber Umwege nicht zusammenfuehrt. */
    private static final class Groups {
        private final Map<String, String> parent = new HashMap<>();
        private final Map<String, Set<String>> members = new HashMap<>();
        private final Set<List<String>> blocked;

        Groups(Set<String> keys, Set<List<String>> blocked) {
            this.blocked = blocked;
            keys.forEach(k -> {
                parent.put(k, k);
                members.put(k, new HashSet<>(Set.of(k)));
            });
        }

        String find(String k) {
            String p = parent.get(k);
            while (!p.equals(parent.get(p))) {
                p = parent.get(p);
            }
            parent.put(k, p);
            return p;
        }

        boolean join(String a, String b) {
            String x = find(a);
            String y = find(b);
            if (x.equals(y)) {
                return false;
            }
            for (String m : members.get(x)) {
                for (String n : members.get(y)) {
                    if (blocked.contains(pair(m, n))) {
                        return false;
                    }
                }
            }
            parent.put(y, x);
            members.get(x).addAll(members.remove(y));
            return true;
        }
    }

    // ------------------------------------------------------------------ eigene Entscheidungen

    private List<Decision> decisions(UUID treeId) {
        return jdbc.sql("SELECT name_a, name_b, same FROM surname_decisions WHERE tree_id = :tree ORDER BY created_at, name_a, name_b")
                .param("tree", treeId)
                .query((rs, i) -> new Decision(rs.getString("name_a"), rs.getString("name_b"), rs.getBoolean("same"))).list();
    }

    /** Entscheidet fuer 'name' gegenueber jedem der anderen Namen, ob sie zusammengehoeren. */
    public void decide(UUID treeId, String name, List<String> others, boolean same) {
        int saved = 0;
        for (String other : others) {
            if (key(name).equals(key(other))) {
                continue;
            }
            List<String> p = pair(key(name), key(other));
            jdbc.sql("INSERT INTO surname_decisions (tree_id, name_a, name_b, same) VALUES (:tree, :a, :b, :same) "
                            + "ON CONFLICT (tree_id, name_a, name_b) DO UPDATE SET same = excluded.same, created_at = now()")
                    .param("tree", treeId).param("a", p.get(0)).param("b", p.get(1)).param("same", same).update();
            saved++;
        }
        if (saved == 0) {
            throw new BusinessRuleException("Bitte zwei verschiedene Namen angeben.");
        }
    }

    public void remove(UUID treeId, String a, String b) {
        List<String> p = pair(key(a), key(b));
        jdbc.sql("DELETE FROM surname_decisions WHERE tree_id = :tree AND name_a = :a AND name_b = :b")
                .param("tree", treeId).param("a", p.get(0)).param("b", p.get(1)).update();
    }
}
