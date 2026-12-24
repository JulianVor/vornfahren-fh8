package de.vornfahren.gov;

import de.vornfahren.gov.GovGateway.GovObject;
import de.vornfahren.place.resolve.PlaceContext;
import de.vornfahren.place.resolve.PlaceResolver;
import java.text.Normalizer;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;

/**
 * Findet zu einem Ortsnamen samt uebergeordneten Namen aus den <em>eigenen</em> Angaben (z. B. GEDCOM-Text) das passende
 * GOV-Objekt. <b>Grundregel: Im Zweifel wird nichts zugeordnet</b> - der Ort gilt dann als mehrdeutig.
 *
 * <p>Automatisch zugeordnet wird nur, wenn genau ein <em>Ort</em> in Frage kommt:
 * <ul>
 *   <li>Gibt es konkrete uebergeordnete Orte (Kreis, Land ...), muessen <b>alle</b> in der heutigen GOV-Kette des Objekts
 *       vorkommen (ganze Namen) und mindestens einer davon darf nicht blosser Staat sein.</li>
 *   <li>Die Schreibweise zaehlt: "Hannöver" ist nicht "Hannover". Objekte, die nur im Zweitnamen so heissen, treten hinter
 *       solche mit diesem Hauptnamen zurueck.</li>
 *   <li>Steht eine Stadt bzw. Gemeinde neben gleichnamigen Verwaltungsebenen (Landkreis, Regierungsbezirk) oder
 *       Verzeichniseintraegen, ist der Ort selbst gemeint. Ein blosses Dorf verdraengt keinen Landkreis.</li>
 *   <li>Objekte, die laut GOV Teil voneinander sind (Siedlung und Stadt, Dorf und Gemeinde), sind derselbe Ort.</li>
 *   <li>Bleiben zwei verschiedene Orte uebrig, ist der Name mehrdeutig.</li>
 *   <li>Ohne konkrete uebergeordnete Orte: nur wenn es ueberhaupt nur ein Objekt dieses Namens gibt und es ein
 *       Staat, Land oder eine Provinz ist.</li>
 *   <li>Kirchen- und Gerichtsobjekte werden nie zugeordnet.</li>
 *   <li>Stadtstaat: Nennen die eigenen Angaben den Ort selbst noch einmal als uebergeordneten Ort ("Berlin, Berlin,
 *       Germany"), ist er der Ort im gleichnamigen Bundesland - sofern es heute genau ein solches im genannten Staat gibt.
 *       Liegt darin eine eigene Stadt dieses Namens (Bremen), ist sie gemeint, sonst das Bundesland selbst (Berlin). Fuehrt
 *       der GOV daneben ein weiteres X "in X", das nicht zu diesem Bundesland gehoert (Hamburg), bleibt es offen.</li>
 * </ul>
 * Die Namenssuche des GOV ist unvollstaendig und bricht nach 500 Treffern ab; dann werden Laender, Staedte und Gemeinden
 * dieses Namens zusaetzlich gezielt gesucht. Passt keiner ihrer Treffer, dienen Objekte unterhalb des uebergeordneten
 * Orts (auch Kirchen) als Wegweiser: In ihrer Umgebung wird der Ort ueber den Kartenausschnitt gesucht.
 */
@Service
public class GovMatcher {

    /** Version der Zuordnungsregeln; wird am Arbeitsstand eines Ortes gespeichert. */
    public static final int RULES_VERSION = 5;

    public enum Status { MATCHED, AMBIGUOUS, NOT_FOUND }

    /** @param matchedParents Zahl der konkreten uebergeordneten Orte aus den eigenen Angaben, die zum Objekt passen */
    public record Candidate(String govId, String name, String typeCode, String modernLabel, int matchedParents,
                            Double latitude, Double longitude) {
    }

    public record Match(Status status, String govId, List<Candidate> candidates, String reason) {
    }

    private static final String PREFIXES = "(?i)^(lk|landkreis|kreis|stadt|gemeinde|amt|regierungsbezirk|rb)[\\s\\-]+";
    private static final int SEARCH_LIMIT = 1000;
    /** Mehr Treffer liefert die Namenssuche des GOV nicht; ist diese Zahl erreicht, kann etwas fehlen. */
    static final int GOV_RESULT_CAP = 500;
    private static final List<String> STATE_AND_TOWN_TYPES = List.of("STATE", "TOWN", "MUNICIPALITY");
    /** Bis zu so vielen Suchtreffern werden alle (auch nach Zweitnamen) geprueft. */
    private static final int CHECK_ALL_LIMIT = 150;
    /** Darueber nur Objekte mit passendem Hauptnamen, hoechstens so viele. */
    private static final int MAX_PRIMARY = 200;
    private static final Set<String> SETTLEMENT_TYPES = Set.of("VILLAGE", "LOCALITY", "TOWN", "MUNICIPALITY");
    private static final int SHOWN = 30;
    private static final int MAX_SIGNPOSTS = 30;
    private static final int MAX_AREAS = 4;
    private static final Set<String> NON_PLACE_TYPES = Set.of("PARISH", "CHURCH", "COURT");
    private static final Set<String> TOP_LEVEL_TYPES = Set.of("COUNTRY", "STATE", "KINGDOM", "PROVINCE");

    private static final Map<String, String> VARIANTS = Map.ofEntries(
            Map.entry("germany", "deutschland"), Map.entry("poland", "polen"), Map.entry("austria", "osterreich"),
            Map.entry("switzerland", "schweiz"), Map.entry("denmark", "danemark"), Map.entry("netherlands", "niederlande"),
            Map.entry("france", "frankreich"), Map.entry("czechrepublic", "tschechien"), Map.entry("czechia", "tschechien"),
            Map.entry("russia", "russland"), Map.entry("italy", "italien"), Map.entry("sweden", "schweden"),
            Map.entry("unitedstates", "vereinigtestaaten"), Map.entry("usa", "vereinigtestaaten"),
            Map.entry("unitedstatesofamerica", "vereinigtestaaten"), Map.entry("vereinigtestaatenvonamerika", "vereinigtestaaten"),
            Map.entry("belgium", "belgien"), Map.entry("lithuania", "litauen"), Map.entry("latvia", "lettland"),
            Map.entry("hungary", "ungarn"),
            // deutsche Laender in englischer bzw. niederlaendischer Schreibweise
            Map.entry("lowersaxony", "niedersachsen"), Map.entry("nedersaksen", "niedersachsen"),
            Map.entry("northrhinewestphalia", "nordrheinwestfalen"), Map.entry("rhinelandpalatinate", "rheinlandpfalz"),
            Map.entry("mecklenburgwesternpomerania", "mecklenburgvorpommern"), Map.entry("bavaria", "bayern"),
            Map.entry("saxony", "sachsen"), Map.entry("saxonyanhalt", "sachsenanhalt"), Map.entry("thuringia", "thuringen"),
            Map.entry("hesse", "hessen"));

    private static final Set<String> STATES_AND_ABOVE = Set.of(
            "deutschland", "bundesrepublikdeutschland", "brd", "deutschedemokratischerepublik", "ddr", "deutschesreich",
            "deutscherbund", "norddeutscherbund", "rheinbund", "heiligesromischesreich", "heiligesromischesreichdeutschernation",
            "europa", "europe", "europaischeunion", "europeanunion", "vereintenationen", "unitednations",
            "polen", "polska", "osterreich", "schweiz", "danemark", "danmark", "niederlande", "nederland", "frankreich",
            "tschechien", "russland", "italien", "schweden", "vereinigtestaaten", "belgien", "litauen", "lettland", "ungarn",
            "luxemburg", "luxembourg", "norwegen", "norway", "spanien", "spain", "grossbritannien", "england", "unitedkingdom",
            "kanada", "canada", "brasilien", "brazil", "slowakei", "slovakia", "rumanien", "romania", "ukraine", "oekraine");

    private final GovService gov;

    public GovMatcher(GovService gov) {
        this.gov = gov;
    }

    /**
     * @param leaf    Name des Ortes
     * @param parents uebergeordnete Namen aus den eigenen Angaben, nahester zuerst - keine aus dem GOV ergaenzten
     * @throws GovUnavailableException wenn GOV nicht erreichbar ist
     */
    public Match match(String leaf, List<String> parents, boolean withLabels) {
        if (leaf == null || fold(leaf).isEmpty()) {
            return new Match(Status.NOT_FOUND, null, List.of(), "Kein verwertbarer Ortsname.");
        }
        var search = gov.search(leaf.strip(), SEARCH_LIMIT);
        if (!search.available() && search.hits().isEmpty()) {
            throw new GovUnavailableException(search.message() == null ? "GOV nicht erreichbar" : search.message());
        }
        String foldedLeaf = fold(leaf);
        String spelledLeaf = strict(leaf);
        Set<String> tokens = new java.util.LinkedHashSet<>();
        parents.stream().map(GovMatcher::parentToken).filter(s -> !s.isEmpty() && !s.equals(foldedLeaf)).forEach(tokens::add);
        List<String> concrete = tokens.stream().filter(s -> !STATES_AND_ABOVE.contains(s)).toList();
        List<String> states = tokens.stream().filter(STATES_AND_ABOVE::contains).toList();

        if (concrete.isEmpty() && !states.isEmpty() && parents.stream().anyMatch(p -> parentToken(p).equals(foldedLeaf))) {
            Match cityState = cityState(leaf.strip(), states, foldedLeaf, spelledLeaf, withLabels);
            if (cityState != null) {
                return cityState;
            }
        }

        boolean allChecked = search.hits().size() <= CHECK_ALL_LIMIT;
        List<GovGateway.GovSearchHit> primaryHits = search.hits().stream().filter(h -> strict(h.name()).equals(spelledLeaf)).toList();
        List<GovGateway.GovSearchHit> pool = new ArrayList<>(allChecked ? search.hits() : primaryHits.stream().limit(MAX_PRIMARY).toList());
        if (search.hits().size() >= GOV_RESULT_CAP) {
            addMissingStatesAndTowns(leaf.strip(), pool);
        }
        boolean primaryComplete = allChecked || (!primaryHits.isEmpty() && primaryHits.size() <= MAX_PRIMARY);
        List<GovObject> named = new ArrayList<>();
        for (var hit : pool) {
            gov.getObject(hit.govId()).filter(o -> o.names().stream().anyMatch(n -> fold(n.name()).equals(foldedLeaf))).ifPresent(named::add);
        }
        // Schreibweise zaehlt: gibt es Objekte genau so geschrieben, treten Umlaut-Varianten zurueck
        List<GovObject> spelled = named.stream().filter(o -> o.names().stream().anyMatch(n -> strict(n.name()).equals(spelledLeaf))).toList();
        if (!spelled.isEmpty()) {
            named = new ArrayList<>(spelled);
        }

        List<Evaluated> evaluated = new ArrayList<>(named.stream().filter(o -> !isNonPlace(o))
                .map(o -> evaluate(o, concrete, states, foldedLeaf)).toList());
        boolean foundBySignpost = false;
        if (!concrete.isEmpty() && evaluated.stream().noneMatch(e -> verifies(e, concrete) && hasPrimaryName(e.obj(), spelledLeaf))) {
            Set<String> known = new HashSet<>();
            named.forEach(o -> known.add(o.govId()));
            for (GovObject o : signposted(leaf.strip(), parents, concrete, spelledLeaf, known)) {
                evaluated.add(evaluate(o, concrete, states, foldedLeaf));
                foundBySignpost = true;
            }
        }

        if (evaluated.isEmpty()) {
            if (named.isEmpty()) {
                return new Match(Status.NOT_FOUND, null, List.of(), "Im GOV wurde kein Ort mit dem Namen „" + leaf.strip() + "“ gefunden.");
            }
            return ambiguous(named.stream().map(o -> evaluate(o, concrete, states, foldedLeaf)).toList(), concrete, states, withLabels,
                    "Im GOV gibt es unter diesem Namen nur Kirchen- oder Gerichtsobjekte – bitte prüfen.");
        }

        String reason;
        if (!concrete.isEmpty()) {
            List<Evaluated> verified = evaluated.stream().filter(e -> verifies(e, concrete)).toList();
            List<Evaluated> primary = verified.stream().filter(e -> hasPrimaryName(e.obj(), spelledLeaf)).toList();
            List<List<Evaluated>> places = families(preferSettlements(primary.isEmpty() ? verified : primary));
            boolean complete = allChecked || ((primaryComplete || foundBySignpost) && !primary.isEmpty());
            if (places.size() == 1 && complete) {
                return matched(representative(places.get(0), spelledLeaf), withLabels, verified.size() == 1
                        ? "Alle übergeordneten Orte aus Ihren Angaben stimmen überein, nur ein Objekt passt."
                        : "Alle übergeordneten Orte stimmen überein. Die übrigen passenden GOV-Objekte sind Teile oder Verwaltungsebenen desselben Orts.");
            }
            if (places.size() > 1) {
                reason = places.size() + " verschiedene Orte passen gleich gut – bitte auswählen.";
            } else if (places.size() == 1) {
                reason = "Ein Ort passt, aber nicht alle gleichnamigen Objekte konnten geprüft werden – bitte bestätigen.";
            } else {
                reason = "Kein Objekt passt zu allen übergeordneten Orten aus Ihren Angaben – bitte prüfen.";
            }
        } else {
            Evaluated only = evaluated.size() == 1 ? evaluated.get(0) : null;
            if (only != null && allChecked && TOP_LEVEL_TYPES.contains(firstType(only.obj()))
                    && (states.isEmpty() || only.matchedStates() > 0)) {
                return matched(only, withLabels, "Einziges Objekt dieses Namens (Staat, Land oder Provinz).");
            }
            reason = "Ohne übergeordneten Ort (Kreis, Land) lässt sich nicht sicher entscheiden – bitte prüfen.";
        }
        return ambiguous(evaluated, concrete, states, withLabels, reason);
    }

    // ------------------------------------------------------------------ abgeschnittene Suche, Stadtstaaten

    private void addMissingStatesAndTowns(String leaf, List<GovGateway.GovSearchHit> pool) {
        Set<String> known = new HashSet<>();
        pool.forEach(h -> known.add(h.govId()));
        try {
            gov.searchTyped(leaf, STATE_AND_TOWN_TYPES).stream().filter(h -> known.add(h.govId())).limit(MAX_PRIMARY).forEach(pool::add);
        } catch (GovUnavailableException e) {
            // die Zusatzsuche ist entbehrlich: ohne sie fehlen hoechstens Kandidaten
        }
    }

    /**
     * "X, X, Staat": X im gleichnamigen Bundesland. Die gezielte Suche kennt alle Laender, Staedte und Gemeinden dieses
     * Namens; die gewoehnliche Namenssuche ist dafuer nicht verlaesslich (Berlin fehlt in ihren 500 Treffern).
     *
     * @return null, wenn es kein eindeutiges Bundesland dieses Namens gibt; dann gelten die allgemeinen Regeln
     */
    private Match cityState(String leaf, List<String> states, String foldedLeaf, String spelledLeaf, boolean withLabels) {
        List<GovObject> found = new ArrayList<>();
        for (var hit : gov.searchTyped(leaf, STATE_AND_TOWN_TYPES)) {
            // nur wer heute so heisst; "Gross-Berlin" ist der fruehere Name desselben Eintrags
            gov.getObject(hit.govId()).filter(o -> o.names().stream()
                    .anyMatch(n -> n.end() == null && strict(n.name()).equals(spelledLeaf))).ifPresent(found::add);
        }
        List<GovObject> lands = found.stream().filter(o -> isCurrently(o, "STATE"))
                .filter(o -> evaluate(o, List.of(), states, foldedLeaf).matchedStates() == states.size()).toList();
        if (lands.size() != 1) {
            return null;
        }
        String landId = lands.get(0).govId();
        List<GovObject> towns = found.stream()
                .filter(o -> !o.govId().equals(landId) && (isCurrently(o, "TOWN") || isCurrently(o, "MUNICIPALITY")))
                .filter(o -> o.relations().stream().anyMatch(r -> r.end() == null && r.parentGovId().equals(landId)))
                .toList();
        if (towns.size() > 1 || found.stream().anyMatch(o -> !o.govId().equals(landId) && liesInAnotherOfThatName(o, landId, states, foldedLeaf))) {
            return null;
        }
        GovObject chosen = towns.isEmpty() ? lands.get(0) : towns.get(0);
        Candidate c = toCandidate(evaluate(chosen, List.of(), states, foldedLeaf), withLabels);
        String type = towns.isEmpty() ? "STATE" : isCurrently(chosen, "TOWN") ? "TOWN" : "MUNICIPALITY";
        Candidate shown = new Candidate(c.govId(), leaf, type, c.modernLabel(), c.matchedParents(), c.latitude(), c.longitude());
        return new Match(Status.MATCHED, chosen.govId(), List.of(shown), towns.isEmpty()
                ? "Stadtstaat: Ort und gleichnamiges Bundesland sind im GOV ein Eintrag."
                : "Stadtstaat: die Stadt im gleichnamigen Bundesland.");
    }

    /** Ein weiteres "X in X" im selben Staat, das nicht unter dem gefundenen Bundesland haengt: dann ist offen, welches gilt. */
    private boolean liesInAnotherOfThatName(GovObject o, String landId, List<String> states, String foldedLeaf) {
        if (evaluate(o, List.of(), states, foldedLeaf).matchedStates() != states.size()) {
            return false;
        }
        var graph = new GovPlaceGraph(gov);
        var above = PlaceResolver.resolve(graph, o.govId(), null, null, LocalDate.now()).modernChain();
        return above.stream().noneMatch(l -> l.placeId().equals(landId))
                && above.stream().anyMatch(l -> graph.names(l.placeId()).stream().anyMatch(n -> parentToken(n.name()).equals(foldedLeaf)));
    }

    private static boolean isCurrently(GovObject o, String typeCode) {
        return o.types().stream().anyMatch(t -> t.end() == null && typeCode.equals(t.typeCode()));
    }

    // ------------------------------------------------------------------ Wegweiser-Suche

    /**
     * Sucht den Ort dort, wo es unterhalb des naechsten uebergeordneten Orts Objekte mit diesem Namen gibt (z. B. Kirchen):
     * deren Lage ergibt Kartenausschnitte, in denen nach Objekten mit genau diesem Hauptnamen gesucht wird. Alle Funde
     * muessen danach dieselben Regeln erfuellen wie andere Treffer.
     */
    private List<GovObject> signposted(String leaf, List<String> parents, List<String> concrete, String spelledLeaf, Set<String> known) {
        String parentName = parents.stream().filter(p -> concrete.contains(parentToken(p))).map(GovMatcher::withoutPrefix).findFirst().orElse(null);
        if (parentName == null) {
            return List.of();
        }
        List<GovObject> found = new ArrayList<>();
        try {
            List<double[]> areas = new ArrayList<>();   // {latMin, latMax, lonMin, lonMax, Anzahl}
            for (var hit : gov.searchRelated(parentName, leaf).stream().limit(MAX_SIGNPOSTS).toList()) {
                GovObject o = gov.getObject(hit.govId()).orElse(null);
                if (o == null) {
                    continue;
                }
                if (!isNonPlace(o) && o.names().stream().anyMatch(n -> strict(n.name()).equals(spelledLeaf)) && known.add(o.govId())) {
                    found.add(o);
                }
                if (o.latitude() != null && o.longitude() != null) {
                    addToArea(areas, o.latitude(), o.longitude());
                }
            }
            areas.sort(Comparator.comparingDouble((double[] x) -> -x[4]));
            for (double[] area : areas.stream().limit(MAX_AREAS).toList()) {
                for (var hit : gov.searchArea(area[0] - 0.04, area[1] + 0.04, area[2] - 0.06, area[3] + 0.06, spelledLeaf,
                        n -> strict(n).equals(spelledLeaf))) {
                    if (known.add(hit.govId())) {
                        gov.getObject(hit.govId()).filter(o -> !isNonPlace(o)).ifPresent(found::add);
                    }
                }
            }
        } catch (GovUnavailableException e) {
            return found;   // die Zusatzsuche ist entbehrlich; ohne sie bleibt der Ort offen
        }
        return found;
    }

    private static void addToArea(List<double[]> areas, double lat, double lon) {
        for (double[] a : areas) {
            if (lat >= a[0] - 0.08 && lat <= a[1] + 0.08 && lon >= a[2] - 0.12 && lon <= a[3] + 0.12
                    && Math.max(a[1], lat) - Math.min(a[0], lat) <= 0.25 && Math.max(a[3], lon) - Math.min(a[2], lon) <= 0.35) {
                a[0] = Math.min(a[0], lat);
                a[1] = Math.max(a[1], lat);
                a[2] = Math.min(a[2], lon);
                a[3] = Math.max(a[3], lon);
                a[4]++;
                return;
            }
        }
        areas.add(new double[]{lat, lat, lon, lon, 1});
    }

    // ------------------------------------------------------------------ Welche Objekte sind derselbe Ort?

    private static boolean verifies(Evaluated e, List<String> concrete) {
        return e.matchedConcrete() == concrete.size() && e.beyondState();
    }

    private static boolean hasPrimaryName(GovObject o, String spelledLeaf) {
        return strict(o.primaryName()).equals(spelledLeaf);
    }

    /** Heute gueltige Ortstypen (ohne Enddatum), sonst der erste. */
    private static List<String> currentTypes(GovObject o) {
        List<String> current = o.types().stream().filter(x -> x.end() == null).map(GovGateway.GovType::typeCode).toList();
        return current.isEmpty() ? List.of(firstType(o)) : current;
    }

    private static boolean isSettlement(GovObject o) {
        return currentTypes(o).stream().anyMatch(SETTLEMENT_TYPES::contains);
    }

    /** Stadt oder Gemeinde (auch frueher einmal). */
    private static boolean isTownOrMunicipality(GovObject o) {
        return o.types().stream().anyMatch(x -> "TOWN".equals(x.typeCode()) || "MUNICIPALITY".equals(x.typeCode()));
    }

    private static List<Evaluated> preferSettlements(List<Evaluated> candidates) {
        List<Evaluated> settlements = candidates.stream().filter(e -> isSettlement(e.obj())).toList();
        if (settlements.isEmpty() || settlements.size() == candidates.size()) {
            return candidates;
        }
        boolean onlyDirectoryEntries = candidates.stream().filter(e -> !isSettlement(e.obj()))
                .allMatch(e -> currentTypes(e.obj()).stream().allMatch("OTHER"::equals));
        boolean urban = settlements.stream().anyMatch(e -> isTownOrMunicipality(e.obj()));
        return onlyDirectoryEntries || urban ? settlements : candidates;
    }

    /** Fasst Objekte zusammen, von denen eines laut GOV (heute) Teil des anderen ist - auch ueber eine Zwischenstufe. */
    private List<List<Evaluated>> families(List<Evaluated> candidates) {
        int[] root = java.util.stream.IntStream.range(0, candidates.size()).toArray();
        for (int i = 0; i < candidates.size(); i++) {
            Set<String> above = new HashSet<>();
            for (var r : candidates.get(i).obj().relations()) {
                if (r.end() == null) {
                    above.add(r.parentGovId());
                    gov.getObject(r.parentGovId()).filter(p -> !isNonPlace(p)).ifPresent(p -> p.relations().stream()
                            .filter(x -> x.end() == null).forEach(x -> above.add(x.parentGovId())));
                }
            }
            for (int j = 0; j < candidates.size(); j++) {
                // nur Orte untereinander: ein Dorf ist nicht "derselbe Ort" wie der Landkreis, zu dem es gehoert
                if (i != j && above.contains(candidates.get(j).obj().govId()) && isSettlement(candidates.get(i).obj())
                        && isSettlement(candidates.get(j).obj())) {
                    int from = find(root, i);
                    root[from] = find(root, j);
                }
            }
        }
        Map<Integer, List<Evaluated>> grouped = new java.util.LinkedHashMap<>();
        for (int i = 0; i < candidates.size(); i++) {
            grouped.computeIfAbsent(find(root, i), k -> new ArrayList<>()).add(candidates.get(i));
        }
        return new ArrayList<>(grouped.values());
    }

    private static int find(int[] root, int i) {
        while (root[i] != i) {
            i = root[i];
        }
        return i;
    }

    /**
     * Aus den Objekten eines Orts: richtiger Hauptname, heute auch so bezeichnet (nicht "Altstadt ..."), mit Koordinaten,
     * Siedlung vor Verwaltungsobjekt.
     */
    private Evaluated representative(List<Evaluated> family, String spelledLeaf) {
        if (family.size() == 1) {
            return family.get(0);
        }
        Map<String, Boolean> calledSo = new java.util.HashMap<>();
        family.forEach(e -> calledSo.put(e.obj().govId(), strict(PlaceResolver
                .resolve(new GovPlaceGraph(gov), e.obj().govId(), null, null, LocalDate.now()).modernName()).equals(spelledLeaf)));
        return family.stream().min(Comparator.comparing((Evaluated e) -> !hasPrimaryName(e.obj(), spelledLeaf))
                .thenComparing(e -> !calledSo.get(e.obj().govId()))
                .thenComparing(e -> e.obj().latitude() == null)
                .thenComparingInt(e -> displayRank(e.obj()))
                .thenComparing(e -> e.obj().govId())).orElseThrow();
    }

    // ------------------------------------------------------------------ Bewertung

    private record Evaluated(GovObject obj, int matchedConcrete, boolean beyondState, int matchedStates) {
    }

    private Match matched(Evaluated e, boolean withLabels, String reason) {
        return new Match(Status.MATCHED, e.obj().govId(), List.of(toCandidate(e, withLabels)), reason);
    }

    /** Passt etwas zu den eigenen Angaben, werden Orte anderswo gar nicht erst angeboten. */
    private Match ambiguous(List<Evaluated> evaluated, List<String> concrete, List<String> states, boolean withLabels, String reason) {
        List<Evaluated> relevant = evaluated;
        if (!concrete.isEmpty() && evaluated.stream().anyMatch(e -> e.matchedConcrete() > 0)) {
            relevant = evaluated.stream().filter(e -> e.matchedConcrete() > 0).toList();
        } else if (!states.isEmpty() && evaluated.stream().anyMatch(e -> e.matchedStates() > 0)) {
            relevant = evaluated.stream().filter(e -> e.matchedStates() > 0).toList();
        }
        int hidden = evaluated.size() - relevant.size();
        if (hidden > 0) {
            reason = reason + (hidden == 1 ? " 1 gleichnamiges Objekt, das nicht zu Ihren Angaben passt, ist ausgeblendet."
                    : " " + hidden + " gleichnamige Objekte, die nicht zu Ihren Angaben passen, sind ausgeblendet.");
        }
        List<Candidate> shown = relevant.stream()
                .sorted(Comparator.comparingInt((Evaluated e) -> -e.matchedConcrete())
                        .thenComparingInt(e -> -e.matchedStates())
                        .thenComparingInt(e -> displayRank(e.obj()))
                        .thenComparing(e -> e.obj().govId()))
                .limit(SHOWN).map(e -> toCandidate(e, withLabels)).toList();
        return new Match(Status.AMBIGUOUS, null, shown, reason);
    }

    private Candidate toCandidate(Evaluated e, boolean withLabel) {
        String label = null;
        if (withLabel) {
            try {
                label = PlaceResolver.resolve(new GovPlaceGraph(gov), e.obj().govId(), null, null, LocalDate.now()).modernLabel();
            } catch (GovUnavailableException ex) {
                label = null;
            }
        }
        GovObject o = e.obj();
        return new Candidate(o.govId(), o.primaryName(), o.types().isEmpty() ? null : o.types().get(0).typeCode(), label,
                e.matchedConcrete(), o.latitude(), o.longitude());
    }

    /** Vergleicht die eigenen uebergeordneten Namen mit der heutigen Verwaltungskette des Objekts. */
    private Evaluated evaluate(GovObject o, List<String> concrete, List<String> states, String foldedLeaf) {
        if (concrete.isEmpty() && states.isEmpty()) {
            return new Evaluated(o, 0, false, 0);
        }
        PlaceContext c = PlaceResolver.resolve(new GovPlaceGraph(gov), o.govId(), null, null, LocalDate.now());
        var graph = new GovPlaceGraph(gov);
        Set<String> allNames = new HashSet<>();
        Set<String> namesBelowState = new HashSet<>();
        for (var link : c.modernChain()) {
            boolean pureState = gov.getObject(link.placeId())
                    .map(p -> !p.types().isEmpty() && p.types().stream().allMatch(t -> "COUNTRY".equals(t.typeCode())))
                    .orElse(false);
            graph.names(link.placeId()).forEach(n -> {
                String f = parentToken(n.name());
                if (!f.equals(foldedLeaf)) {
                    allNames.add(f);
                    if (!pureState && !STATES_AND_ABOVE.contains(f)) {
                        namesBelowState.add(f);
                    }
                }
            });
        }
        int matched = (int) concrete.stream().filter(allNames::contains).count();
        boolean beyondState = concrete.stream().anyMatch(namesBelowState::contains);
        int matchedStates = (int) states.stream().filter(allNames::contains).count();
        return new Evaluated(o, matched, beyondState, matchedStates);
    }

    private static String firstType(GovObject o) {
        return o.types().isEmpty() ? "OTHER" : o.types().get(0).typeCode();
    }

    /** Nur fuer die Anzeigereihenfolge der Kandidaten - keine Entscheidungsregel. */
    private static int displayRank(GovObject o) {
        return switch (firstType(o)) {
            case "VILLAGE", "LOCALITY", "TOWN" -> 0;
            case "MUNICIPALITY" -> 1;
            case "DISTRICT", "GOVERNMENT_REGION", "PROVINCE", "STATE", "KINGDOM", "COUNTRY" -> 2;
            case "PARISH", "CHURCH", "COURT" -> 4;
            default -> 3;
        };
    }

    private static boolean isNonPlace(GovObject o) {
        return NON_PLACE_TYPES.contains(firstType(o));
    }

    // ------------------------------------------------------------------ Namensvergleich

    /** Genaue Schreibweise: Umlaute werden ausgeschrieben (ö = oe, aber nicht o). */
    static String strict(String s) {
        if (s == null) {
            return "";
        }
        return fold(s.toLowerCase(Locale.ROOT).replace("ä", "ae").replace("ö", "oe").replace("ü", "ue"));
    }

    private static String withoutPrefix(String name) {
        return name.strip().replaceAll(PREFIXES, "");
    }

    /** Vergleichsform: ohne Umlaute/Akzente/Satzzeichen, klein; ss fuer sz. */
    static String fold(String s) {
        if (s == null) {
            return "";
        }
        String n = Normalizer.normalize(s.replace("ß", "ss"), Normalizer.Form.NFKD).replaceAll("\\p{M}", "");
        return n.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
    }

    /** Vergleichsform eines uebergeordneten Namens: Vorsilben wie "LK-"/"Landkreis" entfernt, bekannte Schreibvarianten angeglichen. */
    static String parentToken(String name) {
        if (name == null) {
            return "";
        }
        String f = fold(withoutPrefix(name));
        return VARIANTS.getOrDefault(f, f);
    }
}
