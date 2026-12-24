package de.vornfahren.gedcom;

import de.vornfahren.common.date.GenealogicalDate;
import de.vornfahren.common.date.InvalidDateException;
import de.vornfahren.gedcom.GedcomModel.Event;
import de.vornfahren.gedcom.GedcomModel.Name;
import de.vornfahren.gedcom.GedcomModel.Person;
import de.vornfahren.gedcom.parser.GedcomNode;
import de.vornfahren.gedcom.parser.GedcomParser;
import de.vornfahren.person.PersonRepository;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Vorschau-Analyse: liest die Datei zweimal im Strom (Definitionen sammeln, dann Datensaetze pruefen), schreibt
 * nichts in die Fachdaten und erzeugt Zaehlungen, Warnungen, Beispielpersonen und Duplikat-Hinweise.
 */
@Component
public class GedcomAnalyzer {

    public record SamplePerson(String xref, String name, String birth, String death) {
    }

    public static final class Result {
        public int persons;
        public int families;
        public int events;
        public int sources;
        public int media;
        public int notes;
        public int places;
        public int unknownTags;
        public int probableDuplicates;
        public final List<SamplePerson> sample = new ArrayList<>();
        public final List<String> duplicateNames = new ArrayList<>();
        public boolean anyRecord;
    }

    private static final int SAMPLE_SIZE = 20;

    private final GedcomParser parser;
    private final PersonRepository persons;

    public GedcomAnalyzer(GedcomParser parser, PersonRepository persons) {
        this.parser = parser;
        this.persons = persons;
    }

    public Result analyze(Path file, UUID treeId, WarningCollector warnings) throws IOException {
        Result result = new Result();
        Set<String> indi = new HashSet<>();
        Set<String> fam = new HashSet<>();
        Set<String> sour = new HashSet<>();
        Set<String> obje = new HashSet<>();
        Map<String, String> notes = new HashMap<>();

        // Durchlauf 1: Definitionen
        parser.parse(file, new GedcomParser.Handler() {
            @Override
            public void onRecord(GedcomNode r) {
                result.anyRecord = true;
                if (r.xref() == null) {
                    return;
                }
                switch (r.tag()) {
                    case "INDI" -> indi.add(r.xref());
                    case "FAM" -> fam.add(r.xref());
                    case "SOUR" -> sour.add(r.xref());
                    case "OBJE" -> obje.add(r.xref());
                    case "NOTE" -> notes.put(r.xref(), r.value());
                    default -> { }
                }
            }

            @Override
            public void onWarning(GedcomParser.ParseWarning w) {
                warnings.warn(w.code(), w.message(), w.lineNo(), null);
            }
        });
        result.notes = notes.size();

        // Durchlauf 2: Inhalte pruefen
        Set<String> placeTexts = new HashSet<>();
        Map<String, String> fingerprintNames = new HashMap<>();
        List<String> pendingFingerprints = new ArrayList<>();
        int[] currentLine = {0};
        String[] currentXref = {null};
        GedcomMapper mapper = new GedcomMapper(notes, (msg, line) ->
                warnings.warn("STRUCTURE", msg, line == null || line == 0 ? currentLine[0] : line, currentXref[0]));

        parser.parse(file, rec -> {
            currentLine[0] = rec.lineNo();
            currentXref[0] = rec.xref();
            switch (rec.tag()) {
                case "INDI" -> {
                    Person p = mapper.person(rec);
                    result.persons++;
                    result.events += p.events().size();
                    countRaw(result, p.raw(), p.names(), p.events());
                    p.events().forEach(e -> checkEvent(e, p.xref(), warnings, placeTexts, p.lineNo()));
                    checkReferences(p, fam, sour, obje, warnings);
                    if (p.names().isEmpty()) {
                        warnings.info("NO_NAME", "Person @" + p.xref() + "@ hat keinen Namen und erscheint als „Unbekannt“.", p.lineNo(), p.xref());
                    }
                    if (result.sample.size() < SAMPLE_SIZE) {
                        result.sample.add(sample(p));
                    }
                    String fp = fingerprint(p);
                    fingerprintNames.putIfAbsent(fp, displayName(p));
                    pendingFingerprints.add(fp);
                    if (pendingFingerprints.size() >= 500) {
                        flushFingerprints(treeId, pendingFingerprints, fingerprintNames, result);
                    }
                }
                case "FAM" -> {
                    var f = mapper.family(rec);
                    result.families++;
                    result.events += f.events().size();
                    f.raw().forEach(r -> result.unknownTags++);
                    f.events().forEach(e -> {
                        result.unknownTags += e.raw().size();
                        checkEvent(e, f.xref(), warnings, placeTexts, f.lineNo());
                    });
                    for (String ref : refs(f.husband(), f.wife(), f.children())) {
                        if (!indi.contains(ref)) {
                            warnings.warn("UNRESOLVED_REFERENCE", "Familie @" + f.xref() + "@ verweist auf die unbekannte Person @" + ref
                                    + "@. Der Verweis bleibt als Rohtext erhalten, die Person kann nicht verknüpft werden.", f.lineNo(), f.xref());
                        }
                    }
                    for (var c : f.citations()) {
                        if (c.sourceXref() != null && !sour.contains(c.sourceXref())) {
                            warnings.warn("UNRESOLVED_REFERENCE", "Familie @" + f.xref() + "@ verweist auf die unbekannte Quelle @"
                                    + c.sourceXref() + "@.", f.lineNo(), f.xref());
                        }
                    }
                }
                case "SOUR" -> {
                    var s = mapper.source(rec);
                    result.sources++;
                    result.unknownTags += s.raw().size();
                }
                case "OBJE" -> {
                    var m = mapper.media(rec);
                    result.media++;
                    result.unknownTags += m.raw().size();
                }
                case "HEAD", "TRLR", "NOTE" -> { }
                case "SUBM", "SUBN", "REPO" -> warnings.info("RECORD_IGNORED", "Datensatz " + rec.tag()
                        + (rec.xref() != null ? " @" + rec.xref() + "@" : "") + " wird nicht als eigene Struktur übernommen.", rec.lineNo(), rec.xref());
                default -> warnings.warn("UNKNOWN_RECORD", "Unbekannter Datensatztyp „" + rec.tag() + "“ wird nicht importiert (bleibt in der Originaldatei).",
                        rec.lineNo(), rec.xref());
            }
        });
        flushFingerprints(treeId, pendingFingerprints, fingerprintNames, result);
        result.places = placeTexts.size();
        return result;
    }

    private void countRaw(Result r, List<GedcomModel.Raw> recordRaw, List<Name> names, List<Event> events) {
        r.unknownTags += recordRaw.size();
        names.forEach(n -> {
            r.unknownTags += n.raw().size();
            n.citations().forEach(ci -> r.unknownTags += ci.raw().size());
        });
        events.forEach(e -> {
            r.unknownTags += e.raw().size();
            e.citations().forEach(c -> r.unknownTags += c.raw().size());
        });
    }

    private void checkEvent(Event e, String xref, WarningCollector w, Set<String> placeTexts, int line) {
        if (e.placeText() != null) {
            placeTexts.add(e.placeText().strip().toLowerCase(Locale.ROOT));
        }
        if (e.dateText() == null) {
            return;
        }
        try {
            GenealogicalDate d = GenealogicalDate.parse(e.dateText());
            if (d != null && !d.parsed()) {
                w.info("DATE_PHRASE", "Datum „" + e.dateText() + "“ (" + e.type().label() + ") wird als Text übernommen; es ist nicht sortier- und durchsuchbar.",
                        line, xref);
            }
        } catch (InvalidDateException ex) {
            w.warn("INVALID_DATE", e.type().label() + ": " + ex.getMessage() + " Der Originaltext wird als Text übernommen.", line, xref);
        }
    }

    private void checkReferences(Person p, Set<String> fam, Set<String> sour, Set<String> obje, WarningCollector w) {
        for (var c : p.famc()) {
            if (!fam.contains(c.familyXref())) {
                w.warn("UNRESOLVED_REFERENCE", "Person @" + p.xref() + "@ verweist als Kind auf die unbekannte Familie @" + c.familyXref() + "@.",
                        p.lineNo(), p.xref());
            }
        }
        for (String f : p.fams()) {
            if (!fam.contains(f)) {
                w.warn("UNRESOLVED_REFERENCE", "Person @" + p.xref() + "@ verweist als Partner auf die unbekannte Familie @" + f + "@.",
                        p.lineNo(), p.xref());
            }
        }
        for (String m : p.mediaXrefs()) {
            if (!obje.contains(m)) {
                w.warn("UNRESOLVED_REFERENCE", "Person @" + p.xref() + "@ verweist auf das unbekannte Medium @" + m + "@.", p.lineNo(), p.xref());
            }
        }
        List<GedcomModel.Citation> all = new ArrayList<>(p.citations());
        p.events().forEach(e -> all.addAll(e.citations()));
        p.names().forEach(n -> all.addAll(n.citations()));
        for (var c : all) {
            for (String m : c.mediaXrefs()) {
                if (!obje.contains(m)) {
                    w.warn("UNRESOLVED_REFERENCE", "Eine Quellenangabe von Person @" + p.xref() + "@ verweist auf das unbekannte Medium @" + m + "@.", p.lineNo(), p.xref());
                }
            }
            if (c.sourceXref() != null && !sour.contains(c.sourceXref())) {
                w.warn("UNRESOLVED_REFERENCE", "Person @" + p.xref() + "@ verweist auf die unbekannte Quelle @" + c.sourceXref() + "@.",
                        p.lineNo(), p.xref());
            }
        }
    }

    private static List<String> refs(String husb, String wife, List<String> children) {
        List<String> out = new ArrayList<>();
        if (husb != null) {
            out.add(husb);
        }
        if (wife != null) {
            out.add(wife);
        }
        out.addAll(children);
        return out;
    }

    static String fingerprint(Person p) {
        Name n = p.names().isEmpty() ? null : p.names().get(0);
        String birth = p.events().stream().filter(e -> e.type() == de.vornfahren.event.EventType.BIRT).map(Event::dateText)
                .filter(java.util.Objects::nonNull).findFirst().orElse(null);
        String death = p.events().stream().filter(e -> e.type() == de.vornfahren.event.EventType.DEAT).map(Event::dateText)
                .filter(java.util.Objects::nonNull).findFirst().orElse(null);
        return GedcomFingerprint.of(n == null ? null : n.given(), n == null ? null : n.surname(), birth, death);
    }

    private static String displayName(Person p) {
        if (p.names().isEmpty()) {
            return "Unbekannt (@" + p.xref() + "@)";
        }
        Name n = p.names().get(0);
        return ((n.given() == null ? "" : n.given()) + " " + (n.surname() == null ? "" : n.surname())).strip();
    }

    private static SamplePerson sample(Person p) {
        String birth = p.events().stream().filter(e -> e.type() == de.vornfahren.event.EventType.BIRT).map(Event::dateText)
                .filter(java.util.Objects::nonNull).findFirst().orElse(null);
        String death = p.events().stream().filter(e -> e.type() == de.vornfahren.event.EventType.DEAT).map(Event::dateText)
                .filter(java.util.Objects::nonNull).findFirst().orElse(null);
        return new SamplePerson(p.xref(), displayName(p), birth, death);
    }

    private void flushFingerprints(UUID treeId, List<String> pending, Map<String, String> names, Result result) {
        if (pending.isEmpty()) {
            return;
        }
        Set<String> existing = new HashSet<>(persons.findExistingFingerprints(treeId, new HashSet<>(pending)));
        for (String fp : pending) {
            if (existing.contains(fp)) {
                result.probableDuplicates++;
                if (result.duplicateNames.size() < 10) {
                    result.duplicateNames.add(names.get(fp));
                }
            }
        }
        pending.clear();
    }
}
