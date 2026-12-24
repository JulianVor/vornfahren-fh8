package de.vornfahren.gedcom;

import de.vornfahren.event.EventType;
import de.vornfahren.family.ChildRelation;
import de.vornfahren.gedcom.GedcomModel.ChildLink;
import de.vornfahren.gedcom.GedcomModel.Citation;
import de.vornfahren.gedcom.GedcomModel.Coordinates;
import de.vornfahren.gedcom.GedcomModel.Event;
import de.vornfahren.gedcom.GedcomModel.Family;
import de.vornfahren.gedcom.GedcomModel.Media;
import de.vornfahren.gedcom.GedcomModel.Name;
import de.vornfahren.gedcom.GedcomModel.Person;
import de.vornfahren.gedcom.GedcomModel.Raw;
import de.vornfahren.gedcom.GedcomModel.Source;
import de.vornfahren.gedcom.parser.GedcomNode;
import de.vornfahren.gedcom.parser.GedcomWriter;
import de.vornfahren.person.NameType;
import de.vornfahren.person.Sex;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Uebersetzt GEDCOM-Datensaetze in das Zwischenmodell. Jeder ausgewertete Knoten wird als "consumed"
 * markiert; nicht ausgewertete Teilbaeume landen als {@link Raw} beim jeweiligen Eigentuemer (Datensatz, Name,
 * Ereignis, Zitat) und werden beim Export unveraendert wieder ausgegeben. Unterstrukturen, die sich nicht an einem
 * Eigentuemer ablegen lassen (z. B. unter NOTE), werden als Warnung gemeldet - die Originaldatei bleibt gespeichert.
 */
public final class GedcomMapper {

    private static final Pattern NAME_VALUE = Pattern.compile("^(.*?)\\s*/([^/]*)/\\s*(.*)$");
    private static final Pattern COORD = Pattern.compile("^([NSEWnsew])\\s*(-?\\d+(?:[.,]\\d+)?)$");

    private final Map<String, String> notes;
    private final BiConsumer<String, Integer> warn;

    /**
     * @param notes NOTE-Datensaetze (Kennung -> Text) zum Aufloesen von "NOTE @N1@"
     * @param warn  Meldung (Text, Zeilennummer) fuer Auffaelligkeiten
     */
    public GedcomMapper(Map<String, String> notes, BiConsumer<String, Integer> warn) {
        this.notes = notes;
        this.warn = warn;
    }

    // ------------------------------------------------------------------ Person

    public Person person(GedcomNode rec) {
        Sex sex = Sex.fromGedcom(rec.takeValue("SEX"));
        List<Name> names = new ArrayList<>();
        for (GedcomNode n : rec.takeAll("NAME")) {
            names.add(name(n));
        }
        List<Event> events = new ArrayList<>();
        for (GedcomNode c : new ArrayList<>(rec.children())) {
            EventType t = EventType.fromTag(c.tag());
            if (t != null && t.forPerson() && !c.consumed()) {
                events.add(event(c.consume(), t));
            }
        }
        List<ChildLink> famc = new ArrayList<>();
        for (GedcomNode n : rec.children()) {
            if (n.tag().equals("FAMC") && n.pointer() != null && !n.consumed()) {
                n.consume();
                famc.add(new ChildLink(n.pointer(), ChildRelation.fromGedcom(n.takeValue("PEDI"))));
                n.takeValue("STAT");
                lossCheck(n);
            }
        }
        List<String> fams = pointers(rec, "FAMS");
        List<String> media = pointers(rec, "OBJE");
        String noteText = notes(rec);
        List<Citation> cites = citations(rec);
        return new Person(rec.xref(), rec.lineNo(), sex, names, events, noteText, cites, famc, fams, media, raw(rec, ""));
    }

    private Name name(GedcomNode n) {
        String value = n.value();
        String given = n.takeValue("GIVN");
        String surname = n.takeValue("SURN");
        String prefix = n.takeValue("NPFX");
        String suffix = n.takeValue("NSFX");
        String nick = n.takeValue("NICK");
        String type = n.takeValue("TYPE");
        Matcher m = NAME_VALUE.matcher(value);
        if (m.matches()) {
            String before = m.group(1).strip();
            String sur = m.group(2).strip();
            String after = m.group(3).strip();
            if (given == null && !before.isEmpty()) {
                given = before;
            }
            if (surname == null && !sur.isEmpty()) {
                surname = sur;
            }
            if (suffix == null && !after.isEmpty()) {
                suffix = after;
            }
        } else if (given == null && surname == null && !value.isBlank()) {
            given = value.strip();
        }
        String note = notes(n);
        return new Name(NameType.fromGedcom(type), given, surname, prefix, suffix, nick, value.isBlank() ? null : value, note,
                citations(n), raw(n, ""));
    }

    // ------------------------------------------------------------------ Familie

    public Family family(GedcomNode rec) {
        String husb = pointerValue(rec.take("HUSB"));
        String wife = pointerValue(rec.take("WIFE"));
        List<String> children = pointers(rec, "CHIL");
        List<Event> events = new ArrayList<>();
        for (GedcomNode c : new ArrayList<>(rec.children())) {
            EventType t = EventType.fromTag(c.tag());
            if (t != null && t.forFamily() && !c.consumed()) {
                events.add(event(c.consume(), t));
            }
        }
        List<String> media = pointers(rec, "OBJE");
        return new Family(rec.xref(), rec.lineNo(), husb, wife, children, events, notes(rec), citations(rec), media, raw(rec, ""));
    }

    // ------------------------------------------------------------------ Quelle, Medium

    public Source source(GedcomNode rec) {
        String title = rec.takeValue("TITL");
        String author = rec.takeValue("AUTH");
        String publ = rec.takeValue("PUBL");
        String abbr = rec.takeValue("ABBR");
        String text = null;
        GedcomNode data = rec.take("DATA");
        if (data != null) {
            text = data.takeValue("TEXT");
            data.takeValue("AGNC");
            lossCheck(data);
        }
        String repo = null;
        GedcomNode r = rec.take("REPO");
        if (r != null) {
            String ptr = r.pointer();
            repo = ptr != null ? "@" + ptr + "@" : r.valueOrNull();
            String caln = r.takeValue("CALN");
            if (caln != null) {
                repo = (repo == null ? "" : repo + ", ") + "Signatur " + caln;
            }
            lossCheck(r);
        }
        String url = rec.takeValue("_URL");
        String n = notes(rec);
        StringBuilder noteText = new StringBuilder(n == null ? "" : n);
        if (text != null) {
            noteText.append(noteText.isEmpty() ? "" : "\n\n").append(text);
        }
        if (title == null) {
            title = abbr != null ? abbr : "(ohne Titel)";
        }
        return new Source(rec.xref(), rec.lineNo(), title, author, publ, repo, url, noteText.isEmpty() ? null : noteText.toString(),
                raw(rec, ""));
    }

    public Media media(GedcomNode rec) {
        String file = null;
        String form = null;
        String title = rec.takeValue("TITL");
        GedcomNode f = rec.take("FILE");
        if (f != null) {
            file = f.valueOrNull();
            form = f.takeValue("FORM");
            String t = f.takeValue("TITL");
            if (title == null) {
                title = t;
            }
        } else {
            form = rec.takeValue("FORM");
        }
        return new Media(rec.xref(), rec.lineNo(), file, form, title, notes(rec), raw(rec, ""));
    }

    // ------------------------------------------------------------------ Ereignis

    private Event event(GedcomNode n, EventType type) {
        String value = n.valueOrNull();
        String custom = n.takeValue("TYPE");
        String date = n.takeValue("DATE");
        String place = null;
        Coordinates coords = null;
        GedcomNode plac = n.take("PLAC");
        if (plac != null) {
            place = plac.valueOrNull();
            coords = coordinates(plac);
            plac.takeValue("FORM");
        }
        n.takeValue("TIME");
        String description = null;
        if (value != null && !"Y".equalsIgnoreCase(value.strip())) {
            description = value;
        }
        String note = notes(n);
        List<Citation> cites = citations(n);
        List<String> media = pointers(n, "OBJE");
        return new Event(type, custom, date, place, coords, description, note, cites, media, raw(n, ""));
    }

    private Coordinates coordinates(GedcomNode plac) {
        GedcomNode map = plac.take("MAP");
        if (map == null) {
            return null;
        }
        Double lat = coord(map.takeValue("LATI"), 'N', 'S', map);
        Double lon = coord(map.takeValue("LONG"), 'E', 'W', map);
        lossCheck(map);
        return lat == null || lon == null ? null : new Coordinates(lat, lon);
    }

    private Double coord(String v, char pos, char neg, GedcomNode at) {
        if (v == null) {
            return null;
        }
        Matcher m = COORD.matcher(v.strip());
        if (!m.matches()) {
            warn.accept("Koordinate nicht lesbar: „" + v + "“", at.lineNo());
            return null;
        }
        double d = Double.parseDouble(m.group(2).replace(',', '.'));
        char h = Character.toUpperCase(m.group(1).charAt(0));
        return h == neg ? -d : h == pos ? d : null;
    }

    // ------------------------------------------------------------------ Hilfen

    /** NOTE-Unterknoten (inline oder Verweis) zu einem Text zusammenfassen. */
    private String notes(GedcomNode parent) {
        List<String> parts = new ArrayList<>();
        for (GedcomNode n : parent.takeAll("NOTE")) {
            String ptr = n.pointer();
            if (ptr != null) {
                String text = notes.get(ptr);
                if (text == null) {
                    warn.accept("Verweis auf unbekannte Notiz @" + ptr + "@", n.lineNo());
                    parts.add("[Notiz @" + ptr + "@ fehlt im Original]");
                } else {
                    parts.add(text);
                }
            } else if (n.valueOrNull() != null) {
                parts.add(n.value());
            }
        }
        return parts.isEmpty() ? null : String.join("\n\n", parts);
    }

    private List<Citation> citations(GedcomNode parent) {
        List<Citation> out = new ArrayList<>();
        for (GedcomNode s : parent.takeAll("SOUR")) {
            String ptr = s.pointer();
            String page = s.takeValue("PAGE");
            Short quality = null;
            String q = s.takeValue("QUAY");
            if (q != null) {
                try {
                    quality = Short.parseShort(q.strip());
                } catch (NumberFormatException e) {
                    warn.accept("Ungültige Quellenqualität (QUAY): „" + q + "“", s.lineNo());
                }
            }
            String data = null;
            GedcomNode d = s.take("DATA");
            if (d != null) {
                data = d.takeValue("TEXT");
            }
            String note = notes(s);
            String inline = ptr == null ? s.valueOrNull() : null;
            List<String> media = pointers(s, "OBJE");
            out.add(new Citation(ptr, inline, page, quality, data, note, media, raw(s, "")));
        }
        return out;
    }

    /** Nur Verweise (@X@) werden ausgewertet; eingebettete Strukturen bleiben unausgewertet (-> Rohtext). */
    private List<String> pointers(GedcomNode parent, String tag) {
        List<String> out = new ArrayList<>();
        for (GedcomNode n : parent.children()) {
            if (n.tag().equals(tag) && n.pointer() != null && !n.consumed()) {
                n.consume();
                out.add(n.pointer());
                if (tag.equals("OBJE")) {
                    n.takeValue("_SEQ");   // Reihenfolge-Hinweis: die Reihenfolge bleibt ueber die Sortierung erhalten
                }
                lossCheck(n);
            }
        }
        return out;
    }

    private static String pointerValue(GedcomNode n) {
        return n == null ? null : n.pointer();
    }

    /**
     * Rohtext aller nicht ausgewerteten Teilbaeume unterhalb von owner. Ausgewertete Kinder werden nicht
     * betreten, ausser PLAC, NOTE, FILE und DATA (Pfad = Tag, z. B. Zusatzangaben am Ort oder Notiz).
     */
    public List<Raw> raw(GedcomNode owner, String path) {
        List<Raw> out = new ArrayList<>();
        for (GedcomNode c : owner.children()) {
            if (!c.consumed()) {
                out.add(new Raw(path, GedcomWriter.serialize(c)));
            } else if (path.isEmpty() && (c.tag().equals("PLAC") || c.tag().equals("NOTE") || c.tag().equals("FILE")
                    || c.tag().equals("DATA"))) {
                out.addAll(raw(c, c.tag()));
            }
        }
        return out;
    }

    /** Meldet nicht ausgewertete Unterknoten eines ausgewerteten Knotens (sie koennen nicht am Eigentuemer erhalten werden). */
    private void lossCheck(GedcomNode consumed) {
        for (GedcomNode c : consumed.children()) {
            if (!c.consumed()) {
                warn.accept("Unterstruktur „" + c.tag() + "“ unter „" + consumed.tag() + "“ wird nicht übernommen (bleibt in der Originaldatei erhalten).",
                        c.lineNo());
            } else {
                lossCheck(c);
            }
        }
    }
}
