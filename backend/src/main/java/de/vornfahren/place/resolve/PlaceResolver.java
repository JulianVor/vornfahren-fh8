package de.vornfahren.place.resolve;

import de.vornfahren.common.date.PeriodStatus;
import de.vornfahren.place.PlaceEnums.AffiliationKind;
import de.vornfahren.place.PlaceEnums.Confidence;
import de.vornfahren.place.PlaceEnums.PlaceNameType;
import de.vornfahren.place.PlaceEnums.Validity;
import de.vornfahren.place.resolve.PlaceContext.Certainty;
import de.vornfahren.place.resolve.PlaceContext.Conflict;
import de.vornfahren.place.resolve.PlaceContext.Evidence;
import de.vornfahren.place.resolve.PlaceContext.Link;
import de.vornfahren.place.graph.PlaceGraphMemo;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Loest einen Ort fuer einen Zeitpunkt (oder Zeitraum) auf: Name, politische/administrative
 * Zugehoerigkeitskette, Gewissheit. Regeln:
 * <ul>
 *   <li>Es werden nur datierte Angaben fuer die historische Sicht verwendet.</li>
 *   <li>Sicher gueltige Angaben gehen vor moeglichen (Unschaerfe der Zeitraumsgrenzen).</li>
 *   <li>Gelten mehrere gleichzeitig, gehen Verwaltungs- und Ortsebenen (Gemeinde, Amt, Kreis, Land ...) vor Eintraegen
 *       vom Typ "Sonstiges" wie Standesamtsbezirken.</li>
 *   <li>Bei fehlender Datenlage wird nichts ergaenzt - nur der Ortsname wird angezeigt.</li>
 *   <li>Mehrere sichere Zugehoerigkeiten derselben Art werden als Widerspruch gemeldet.</li>
 * </ul>
 */
public final class PlaceResolver {

    private static final int MAX_DEPTH = 12;
    private static final List<AffiliationKind> CHAIN_KINDS = List.of(AffiliationKind.ADMINISTRATIVE, AffiliationKind.POLITICAL);

    private PlaceResolver() {
    }

    /** Aufloesung zu einem Zeitpunkt/Zeitraum. qe/ql duerfen beide null sein (kein Datum bekannt). */
    public static PlaceContext resolve(PlaceGraph graph, String placeId, LocalDate qe, LocalDate ql, LocalDate today) {
        PlaceGraph g = new PlaceGraphMemo(graph);
        List<String> notes = new ArrayList<>();
        List<Conflict> conflicts = new ArrayList<>();

        // --- moderne Sicht (heute, ggf. mit undatierten Angaben als Rueckfall)
        NameChoice modernName = chooseName(g, placeId, today, today);
        List<Link> modernChain = chain(g, placeId, today, today, true, new ArrayList<>());
        String modernLabel = label(modernName.name, modernChain);

        // --- historische Sicht
        String histName = null;
        String histLang = null;
        Evidence nameEv = Evidence.NOT_ATTESTED;
        List<Link> histChain = List.of();
        String histLabel = null;
        boolean hasHist = hasDatedData(g, placeId);
        Certainty certainty = Certainty.UNKNOWN;

        if (qe == null || ql == null) {
            notes.add("Kein Datum bekannt – die historische Ansicht ist nicht möglich.");
        } else {
            NameChoice n = chooseName(g, placeId, qe, ql);
            histName = n.name;
            histLang = n.language;
            nameEv = n.evidence;
            histChain = chain(g, placeId, qe, ql, false, conflicts);
            histLabel = label(histName, histChain);

            boolean anyPossible = nameEv == Evidence.POSSIBLE || nameEv == Evidence.NOT_ATTESTED
                    || histChain.stream().anyMatch(l -> l.evidence() != Evidence.CERTAIN) || !conflicts.isEmpty();
            if (histChain.isEmpty()) {
                certainty = Certainty.UNKNOWN;
                notes.add(hasHist
                        ? "Für dieses Datum ist keine historische Zugehörigkeit belegt."
                        : "Keine historischen Daten zu diesem Ort vorhanden – es wird keine Zugehörigkeit angenommen.");
            } else {
                certainty = anyPossible ? Certainty.POSSIBLE : Certainty.CERTAIN;
            }
            if (nameEv == Evidence.NOT_ATTESTED && hasDatedNames(g, placeId)) {
                notes.add("Der Name „" + histName + "“ ist für dieses Datum nicht belegt (nächstliegende Angabe).");
            } else if (nameEv == Evidence.UNDATED) {
                notes.add("Der Name hat keine Zeitangabe.");
            }
            if (!conflicts.isEmpty()) {
                notes.add("Widersprüchliche Angaben zur Zugehörigkeit – bitte prüfen.");
            }
        }
        return new PlaceContext(placeId, qe, ql, histName, histLang, nameEv, histChain, histLabel, modernChain,
                modernName.name, modernLabel, hasHist, certainty, conflicts, notes);
    }

    // ------------------------------------------------------------------ Namen

    private record NameChoice(String name, String language, Evidence evidence) {
    }

    /**
     * Name zum Zeitpunkt. Deutsche (bzw. sprachlose) Namen haben Vorrang vor Namen anderer Sprachen, solange sie fuer
     * den Zeitpunkt belegt oder zumindest undatiert sind; sonst entscheidet allein die Belegsituation.
     */
    private static NameChoice chooseName(PlaceGraph g, String id, LocalDate qe, LocalDate ql) {
        List<PlaceGraph.NameEntry> all = g.names(id);
        if (all.isEmpty()) {
            return new NameChoice("(ohne Namen)", null, Evidence.NOT_ATTESTED);
        }
        List<PlaceGraph.NameEntry> preferredLanguage = all.stream()
                .filter(e -> e.language() == null || e.language().isBlank() || "de".equalsIgnoreCase(e.language())).toList();
        if (!preferredLanguage.isEmpty() && preferredLanguage.size() < all.size()) {
            NameChoice c = pickName(preferredLanguage, qe, ql);
            if (c.evidence != Evidence.NOT_ATTESTED) {
                return c;
            }
        }
        return pickName(all, qe, ql);
    }

    private static NameChoice pickName(List<PlaceGraph.NameEntry> all, LocalDate qe, LocalDate ql) {
        Comparator<PlaceGraph.NameEntry> pref = Comparator
                .comparing((PlaceGraph.NameEntry e) -> e.type() == PlaceNameType.OFFICIAL ? 0 : 1)
                .thenComparing(e -> confidenceRank(e.confidence()))
                .thenComparing(e -> "de".equalsIgnoreCase(e.language()) ? 0 : 1);

        List<PlaceGraph.NameEntry> dated = all.stream().filter(e -> e.validity() == Validity.DATED).toList();
        for (PeriodStatus wanted : List.of(PeriodStatus.CERTAIN, PeriodStatus.POSSIBLE)) {
            var hit = dated.stream().filter(e -> e.period().statusAt(qe, ql) == wanted).min(pref);
            if (hit.isPresent()) {
                return new NameChoice(hit.get().name(), hit.get().language(),
                        wanted == PeriodStatus.CERTAIN ? Evidence.CERTAIN : Evidence.POSSIBLE);
            }
        }
        var undated = all.stream().filter(e -> e.validity() == Validity.UNDATED).min(pref);
        if (undated.isPresent() && dated.isEmpty()) {
            return new NameChoice(undated.get().name(), undated.get().language(), Evidence.UNDATED);
        }
        // datierte Namen vorhanden, aber keiner gilt zum Zeitpunkt: zeitlich naechsten waehlen
        PlaceGraph.NameEntry nearest = dated.stream()
                .min(Comparator.comparing((PlaceGraph.NameEntry e) -> distance(e.period().getStartEarliest(), e.period().getEndLatest(), qe))
                        .thenComparing(pref))
                .orElse(all.get(0));
        return new NameChoice(nearest.name(), nearest.language(), Evidence.NOT_ATTESTED);
    }

    private static long distance(LocalDate start, LocalDate end, LocalDate q) {
        if (q == null) {
            return 0;
        }
        if (start != null && q.isBefore(start)) {
            return start.toEpochDay() - q.toEpochDay();
        }
        if (end != null && q.isAfter(end)) {
            return q.toEpochDay() - end.toEpochDay();
        }
        return 0;
    }

    // ------------------------------------------------------------------ Kette

    private static List<Link> chain(PlaceGraph g, String startId, LocalDate qe, LocalDate ql, boolean allowUndated,
                                    List<Conflict> conflicts) {
        List<Link> links = new ArrayList<>();
        Set<String> visited = new HashSet<>();
        visited.add(startId);
        String current = startId;
        for (int depth = 0; depth < MAX_DEPTH; depth++) {
            Pick pick = pickParent(g, current, qe, ql, allowUndated, conflicts);
            if (pick == null || !visited.add(pick.aff.parentId())) {
                break;
            }
            NameChoice n = chooseName(g, pick.aff.parentId(), qe, ql);
            links.add(new Link(pick.aff.parentId(), n.name, n.language, g.typeCode(pick.aff.parentId()),
                    pick.aff.kind(), pick.evidence, pick.aff.confidence()));
            current = pick.aff.parentId();
        }
        return links;
    }

    private record Pick(PlaceGraph.AffiliationEntry aff, Evidence evidence) {
    }

    private static Pick pickParent(PlaceGraph g, String placeId, LocalDate qe, LocalDate ql, boolean allowUndated,
                                   List<Conflict> conflicts) {
        List<PlaceGraph.AffiliationEntry> all = g.affiliations(placeId).stream()
                .filter(a -> CHAIN_KINDS.contains(a.kind())).toList();
        Comparator<PlaceGraph.AffiliationEntry> pref = Comparator
                .comparing((PlaceGraph.AffiliationEntry a) -> CHAIN_KINDS.indexOf(a.kind()))
                .thenComparing(a -> confidenceRank(a.confidence()))
                // vor dem Alter: ein Standesamtsbezirk "seit 1876" darf die heutige Gemeinde nicht verdraengen
                .thenComparing(a -> isMiscellaneous(g, a.parentId()))
                .thenComparing(a -> a.period().getStartEarliest(), Comparator.nullsFirst(Comparator.naturalOrder()))
                .thenComparing(PlaceGraph.AffiliationEntry::id);

        for (PeriodStatus wanted : List.of(PeriodStatus.CERTAIN, PeriodStatus.POSSIBLE)) {
            List<PlaceGraph.AffiliationEntry> hits = all.stream()
                    .filter(a -> a.validity() == Validity.DATED && a.period().statusAt(qe, ql) == wanted)
                    .sorted(pref).toList();
            if (!hits.isEmpty()) {
                detectConflicts(g, placeId, hits, conflicts, wanted == PeriodStatus.CERTAIN);
                return new Pick(hits.get(0), wanted == PeriodStatus.CERTAIN ? Evidence.CERTAIN : Evidence.POSSIBLE);
            }
        }
        if (allowUndated) {
            var undated = all.stream().filter(a -> a.validity() == Validity.UNDATED).min(pref);
            if (undated.isPresent()) {
                return new Pick(undated.get(), Evidence.UNDATED);
            }
        }
        return null;
    }

    /**
     * Mehrere Zugehoerigkeiten derselben Art zum gleichen Zeitpunkt: bei sicherer Gueltigkeit ein Widerspruch,
     * bei moeglicher Gueltigkeit (unscharfe Zeitraumsgrenzen, z. B. Jahr des Wechsels) eine Unsicherheit.
     */
    private static void detectConflicts(PlaceGraph g, String placeId, List<PlaceGraph.AffiliationEntry> hits,
                                        List<Conflict> out, boolean certain) {
        for (AffiliationKind kind : CHAIN_KINDS) {
            List<PlaceGraph.AffiliationEntry> sameKind = hits.stream().filter(a -> a.kind() == kind).toList();
            // ein Standesamtsbezirk neben der Gemeinde ist kein Widerspruch
            if (sameKind.stream().anyMatch(a -> !isMiscellaneous(g, a.parentId()))) {
                sameKind = sameKind.stream().filter(a -> !isMiscellaneous(g, a.parentId())).toList();
            }
            Set<String> parents = sameKind.stream().map(PlaceGraph.AffiliationEntry::parentId).collect(Collectors.toSet());
            if (parents.size() > 1) {
                List<String> names = parents.stream().map(p -> g.names(p).stream().findFirst().map(PlaceGraph.NameEntry::name).orElse(p)).sorted().toList();
                out.add(new Conflict(placeId, kind, names, (certain
                        ? "Mehrere gleichzeitig gültige Zugehörigkeiten ("
                        : "Zum Zeitpunkt sind mehrere Zugehörigkeiten möglich (Zeitraumgrenzen unscharf) (") + String.join(", ", names) + ")."));
            }
        }
    }

    // ------------------------------------------------------------------ Hilfen

    /** Typ "Sonstiges". Ein unbekannter Typ (z. B. Orte aus GEDCOM-Angaben) zaehlt nicht dazu. */
    private static boolean isMiscellaneous(PlaceGraph g, String id) {
        return "OTHER".equals(g.typeCode(id));
    }

    private static int confidenceRank(Confidence c) {
        return switch (c) {
            case CERTAIN -> 0;
            case PROBABLE -> 1;
            case UNVERIFIED -> 2;
            case DISPUTED -> 3;
        };
    }

    private static String label(String name, List<Link> chain) {
        StringBuilder sb = new StringBuilder(name);
        String previous = name;
        for (Link l : chain) {
            if (l.name().equalsIgnoreCase(previous)) {
                continue;   // z. B. Ort und gleichnamige Gemeinde: Name nicht doppelt anzeigen
            }
            sb.append(", ").append(l.name());
            previous = l.name();
        }
        return sb.toString();
    }

    private static boolean hasDatedNames(PlaceGraph g, String id) {
        return g.names(id).stream().anyMatch(n -> n.validity() == Validity.DATED
                && (n.period().getStartText() != null || n.period().getEndText() != null));
    }

    /** Gibt es fuer diesen Ort irgendeine datierte Zugehoerigkeit oder datierte Namen (Hinweis: Datenlage vorhanden)? */
    private static boolean hasDatedData(PlaceGraph g, String id) {
        return g.affiliations(id).stream().anyMatch(a -> a.validity() == Validity.DATED
                && (a.period().getStartText() != null || a.period().getEndText() != null))
                || hasDatedNames(g, id);
    }
}
