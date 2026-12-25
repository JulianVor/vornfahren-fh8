package de.vornfahren.gedcom;

import de.vornfahren.common.date.GenealogicalDate;
import de.vornfahren.common.date.InvalidDateException;
import de.vornfahren.event.EventType;
import de.vornfahren.family.ChildRelation;
import de.vornfahren.family.Family;
import de.vornfahren.family.FamilyStatus;
import de.vornfahren.family.MemberRole;
import de.vornfahren.family.PartnershipType;
import de.vornfahren.gedcom.GedcomModel.ChildLink;
import de.vornfahren.gedcom.GedcomModel.Raw;
import de.vornfahren.gedcom.parser.GedcomNode;
import de.vornfahren.gedcom.parser.GedcomParser;
import de.vornfahren.media.Media;
import de.vornfahren.media.MediaLink;
import de.vornfahren.person.Person;
import de.vornfahren.person.PersonName;
import de.vornfahren.place.PlaceAffiliationRepository;
import de.vornfahren.place.PlaceNameRepository;
import de.vornfahren.place.PlaceRepository;
import de.vornfahren.source.Citation;
import de.vornfahren.source.Source;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.Function;
import org.springframework.stereotype.Component;

/**
 * Schreibt die Daten einer bestaetigten Vorschau in die Datenbank. Die Datei wird in vier Stromdurchlaeufen
 * gelesen (Notizen/Repositories -> Quellen/Medien -> Personen -> Familien), damit Verweise unabhaengig von der
 * Reihenfolge in der Datei aufgeloest werden und nie die ganze Datei im Speicher liegt. Laeuft in der
 * Transaktion des Aufrufers (alles oder nichts).
 */
@Component
public class GedcomPersister {

    public static final class Counts {
        public int persons;
        public int families;
        public int events;
        public int sources;
        public int media;
        public int places;
        /** je Ort die erste in der Datei genannte Koordinate */
        public Map<UUID, GedcomModel.Coordinates> coordinates = Map.of();
    }

    private static final int FLUSH_EVERY = 200;

    @PersistenceContext
    private EntityManager em;

    private final GedcomParser parser;
    private final PlaceRepository places;
    private final PlaceNameRepository placeNames;
    private final PlaceAffiliationRepository placeAffiliations;

    public GedcomPersister(GedcomParser parser, PlaceRepository places, PlaceNameRepository placeNames,
                           PlaceAffiliationRepository placeAffiliations) {
        this.parser = parser;
        this.places = places;
        this.placeNames = placeNames;
        this.placeAffiliations = placeAffiliations;
    }

    private static final class Ctx {
        UUID treeId;
        UUID importId;
        WarningCollector warnings;
        Map<String, String> notes = new HashMap<>();
        Map<String, String> repositories = new HashMap<>();
        Map<String, UUID> sources = new HashMap<>();
        Map<String, UUID> media = new HashMap<>();
        Map<String, UUID> persons = new HashMap<>();
        Map<String, List<ChildLinkRef>> famc = new HashMap<>();
        Map<String, UUID> inlineSources = new HashMap<>();
        GedcomPlaceResolver places;
        GedcomMapper mapper;
        int order;
        int pending;
        /** Phase 2 (Ereignisse) und Phase 3 (Zitate, Medienlinks, Rohdaten) werden nach den Eltern-Zeilen geschrieben. */
        List<Runnable> phase2 = new ArrayList<>();
        List<Runnable> phase3 = new ArrayList<>();
        /** Phase 4: Medienverknuepfungen von Zitaten (brauchen die geschriebenen Zitate). */
        List<Runnable> phase4 = new ArrayList<>();
        Function<String, UUID> personIds;
        int currentLine;
        String currentXref;
        Counts counts = new Counts();
    }

    private record ChildLinkRef(String personXref, ChildRelation relation) {
    }

    public Counts persist(Path file, UUID treeId, UUID importId, WarningCollector warnings) throws IOException {
        return persist(file, treeId, importId, warnings, xref -> null, (done, total) -> { });
    }

    /** @param personIds vorgegebene Kennung je Datensatznummer; null = neu erzeugen */
    public Counts persist(Path file, UUID treeId, UUID importId, WarningCollector warnings, Function<String, UUID> personIds,
                          BiConsumer<Integer, Integer> progress) throws IOException {
        Ctx c = new Ctx();
        c.personIds = personIds;
        c.treeId = treeId;
        c.importId = importId;
        c.warnings = warnings;
        c.places = new GedcomPlaceResolver(treeId, em, places, placeNames, placeAffiliations);
        c.mapper = null;

        // Durchlauf 0: Notizen und Repositories; nebenbei zaehlen, was danach zu uebernehmen ist
        int[] records = new int[2]; // uebernommen, insgesamt
        Runnable done = () -> progress.accept(++records[0], records[1]);
        parser.parse(file, rec -> {
            if ("INDI".equals(rec.tag()) || "FAM".equals(rec.tag())
                    || (rec.xref() != null && ("SOUR".equals(rec.tag()) || "OBJE".equals(rec.tag())))) {
                records[1]++;
            }
            if ("NOTE".equals(rec.tag()) && rec.xref() != null) {
                c.notes.put(rec.xref(), rec.value());
            } else if ("REPO".equals(rec.tag()) && rec.xref() != null) {
                String name = rec.valueOrNull();
                GedcomNode n = rec.first("NAME");
                c.repositories.put(rec.xref(), n != null ? n.value() : name == null ? rec.xref() : name);
            }
        });
        c.mapper = new GedcomMapper(c.notes, (msg, line) ->
                c.warnings.warn("STRUCTURE", msg, line == null || line == 0 ? c.currentLine : line, c.currentXref));

        // Durchlauf 1: Quellen und Medien
        parser.parse(file, rec -> {
            c.currentLine = rec.lineNo();
            c.currentXref = rec.xref();
            if ("SOUR".equals(rec.tag()) && rec.xref() != null) {
                persistSource(c, c.mapper.source(rec));
                done.run();
            } else if ("OBJE".equals(rec.tag()) && rec.xref() != null) {
                persistMedia(c, c.mapper.media(rec));
                done.run();
            }
        });
        flush(c);

        // Durchlauf 2: Personen
        parser.parse(file, rec -> {
            if ("INDI".equals(rec.tag())) {
                c.currentLine = rec.lineNo();
                c.currentXref = rec.xref();
                persistPerson(c, c.mapper.person(rec));
                done.run();
            }
        });
        flush(c);

        // Durchlauf 3: Familien
        parser.parse(file, rec -> {
            if ("FAM".equals(rec.tag())) {
                c.currentLine = rec.lineNo();
                c.currentXref = rec.xref();
                persistFamily(c, c.mapper.family(rec));
                done.run();
            }
        });
        flush(c);
        c.counts.places = c.places.createdPlaces();
        c.counts.coordinates = c.places.fileCoordinates();
        return c.counts;
    }

    // ------------------------------------------------------------------ Quellen, Medien

    private void persistSource(Ctx c, GedcomModel.Source s) {
        Source e = new Source();
        e.setTreeId(c.treeId);
        e.setImportId(c.importId);
        e.setGedcomXref(s.xref());
        e.setTitle(cut(s.title(), 500));
        e.setAuthor(cut(s.author(), 300));
        e.setPublication(cut(s.publication(), 500));
        String repo = s.repository();
        if (repo != null && repo.startsWith("@") && repo.indexOf('@', 1) > 0) {
            int end = repo.indexOf('@', 1);
            String ptr = repo.substring(1, end);
            String resolved = c.repositories.get(ptr);
            repo = resolved == null ? repo : resolved + repo.substring(end + 1);
        }
        e.setRepository(cut(repo, 300));
        e.setUrl(cut(s.url(), 1000));
        e.setNotes(s.notes());
        em.persist(e);
        c.sources.put(s.xref(), e.getId());
        c.counts.sources++;
        raw(c, "SOUR", e.getId(), s.raw());
        tick(c);
    }

    private void persistMedia(Ctx c, GedcomModel.Media m) {
        Media e = new Media();
        e.setTreeId(c.treeId);
        e.setImportId(c.importId);
        e.setGedcomXref(m.xref());
        e.setOriginalFileRef(cut(m.fileRef(), 1000));
        e.setTitle(cut(m.title(), 500));
        e.setNotes(m.notes());
        em.persist(e);
        c.media.put(m.xref(), e.getId());
        c.counts.media++;
        raw(c, "OBJE", e.getId(), m.raw());
        tick(c);
    }

    // ------------------------------------------------------------------ Personen

    private void persistPerson(Ctx c, GedcomModel.Person gp) {
        Person p = new Person();
        if (gp.xref() != null && !c.persons.containsKey(gp.xref())) {
            p.setId(c.personIds.apply(gp.xref()));
        }
        p.setTreeId(c.treeId);
        p.setImportId(c.importId);
        p.setGedcomXref(gp.xref());
        p.setSex(gp.sex());
        p.setNotes(gp.notes());
        int order = 0;
        for (GedcomModel.Name gn : gp.names()) {
            PersonName n = new PersonName();
            n.setNameType(gn.type());
            n.setGiven(cut(gn.given(), 300));
            n.setSurname(cut(gn.surname(), 300));
            n.setPrefix(cut(gn.prefix(), 100));
            n.setSuffix(cut(gn.suffix(), 100));
            n.setNickname(cut(gn.nickname(), 200));
            n.setOriginalText(cut(gn.original(), 600));
            n.setNote(gn.note());
            n.setPrimary(order == 0);
            n.setSortOrder(order++);
            p.addName(n);
        }
        applySummary(p, gp);
        em.persist(p);
        if (gp.xref() != null) {
            if (c.persons.put(gp.xref(), p.getId()) != null) {
                c.warnings.warn("DUPLICATE_XREF", "Die Kennung @" + gp.xref() + "@ kommt mehrfach vor; Verweise zeigen auf den letzten Datensatz.",
                        gp.lineNo(), gp.xref());
            }
        }
        c.counts.persons++;

        for (int i = 0; i < gp.names().size(); i++) {
            final PersonName pn = p.getNames().get(i);
            final List<Raw> nameRaw = gp.names().get(i).raw();
            final List<GedcomModel.Citation> nameCites = gp.names().get(i).citations();
            c.phase3.add(() -> {
                raw(c, "NAME", pn.getId(), nameRaw);
                for (GedcomModel.Citation gc : nameCites) {
                    persistCitation(c, gc, p.getId(), null, null, pn.getId(), gp.lineNo(), gp.xref());
                }
            });
        }
        int eventOrder = 0;
        final Person person = p;
        for (GedcomModel.Event ge : gp.events()) {
            persistEvent(c, ge, person, null, eventOrder++);
        }
        c.phase3.add(() -> {
            for (GedcomModel.Citation gc : gp.citations()) {
                persistCitation(c, gc, person.getId(), null, null, null, gp.lineNo(), gp.xref());
            }
            for (String m : gp.mediaXrefs()) {
                linkMedia(c, m, person.getId(), null, null, null, gp.lineNo(), gp.xref());
            }
        });
        for (ChildLink l : gp.famc()) {
            c.famc.computeIfAbsent(l.familyXref(), k -> new ArrayList<>()).add(new ChildLinkRef(gp.xref(), l.relation()));
        }
        c.phase3.add(() -> raw(c, "INDI", person.getId(), gp.raw()));
        tick(c);
    }

    private void applySummary(Person p, GedcomModel.Person gp) {
        GedcomModel.Name primary = gp.names().isEmpty() ? null : gp.names().get(0);
        String given = primary == null || primary.given() == null ? "" : primary.given().strip();
        String sur = primary == null || primary.surname() == null ? "" : primary.surname().strip();
        String display = (given + " " + sur).strip();
        p.setDisplayName(display.isEmpty() ? "Unbekannt" : cut(display, 400));
        p.setSortSurname(cut(sur, 200));
        p.setSortGiven(cut(given, 200));
        GedcomModel.Event birth = gp.events().stream().filter(e -> e.type() == EventType.BIRT).findFirst().orElse(null);
        GedcomModel.Event death = gp.events().stream().filter(e -> e.type() == EventType.DEAT).findFirst().orElse(null);
        if (birth != null) {
            GenealogicalDate d = safeDate(birth.dateText(), null, null, null);
            p.setBirthOriginal(cut(birth.dateText(), 200));
            p.setBirthYearFrom(yearFrom(d));
            p.setBirthYearTo(yearTo(d));
            p.setBirthPlace(cut(birth.placeText(), 500));
        }
        if (death != null) {
            GenealogicalDate d = safeDate(death.dateText(), null, null, null);
            p.setDeathOriginal(cut(death.dateText(), 200));
            p.setDeathYearFrom(yearFrom(d));
            p.setDeathYearTo(yearTo(d));
            p.setDeathPlace(cut(death.placeText(), 500));
        }
        p.setImportFingerprint(GedcomAnalyzer.fingerprint(gp));
    }

    private static Integer yearFrom(GenealogicalDate d) {
        if (d == null) {
            return null;
        }
        if (d.earliest() != null) {
            return d.earliest().getYear();
        }
        return d.latest() == null ? null : Integer.valueOf(d.latest().getYear());
    }

    private static Integer yearTo(GenealogicalDate d) {
        if (d == null) {
            return null;
        }
        if (d.latest() != null) {
            return d.latest().getYear();
        }
        return d.earliest() == null ? null : Integer.valueOf(d.earliest().getYear());
    }

    // ------------------------------------------------------------------ Familien

    private void persistFamily(Ctx c, GedcomModel.Family gf) {
        Family f = new Family();
        f.setTreeId(c.treeId);
        f.setImportId(c.importId);
        f.setGedcomXref(gf.xref());
        f.setNotes(gf.notes());
        boolean married = gf.events().stream().anyMatch(e -> e.type() == EventType.MARR);
        boolean divorced = gf.events().stream().anyMatch(e -> e.type() == EventType.DIV);
        f.setPartnershipType(married ? PartnershipType.MARRIAGE : PartnershipType.UNKNOWN);
        f.setStatus(divorced ? FamilyStatus.DIVORCED : FamilyStatus.UNKNOWN);

        List<Raw> unresolved = new ArrayList<>();
        Set<UUID> seen = new HashSet<>();
        int pos = 0;
        for (String xref : new String[]{gf.husband(), gf.wife()}) {
            if (xref == null) {
                continue;
            }
            UUID pid = c.persons.get(xref);
            if (pid == null) {
                unresolved.add(new Raw("", (xref.equals(gf.husband()) ? "0 HUSB @" : "0 WIFE @") + xref + "@"));
                c.warnings.warn("UNRESOLVED_REFERENCE", "Familie @" + gf.xref() + "@: Partner @" + xref + "@ existiert nicht und wurde nicht verknüpft (Verweis bleibt als Rohtext erhalten).",
                        gf.lineNo(), gf.xref());
            } else if (seen.add(pid)) {
                f.addMember(pid, MemberRole.PARTNER, null, pos++);
            }
        }
        Map<String, ChildRelation> relations = new HashMap<>();
        for (ChildLinkRef l : c.famc.getOrDefault(gf.xref(), List.of())) {
            relations.put(l.personXref(), l.relation());
        }
        int childPos = 0;
        List<String> childXrefs = new ArrayList<>(gf.children());
        for (String listed : relations.keySet()) {
            if (!childXrefs.contains(listed)) {
                childXrefs.add(listed);
                c.warnings.warn("INCONSISTENT_LINK", "Person @" + listed + "@ verweist auf die Familie @" + gf.xref()
                        + "@ als Kind, ist dort aber nicht als Kind aufgeführt – sie wird als Kind übernommen.", gf.lineNo(), gf.xref());
            }
        }
        for (String xref : childXrefs) {
            UUID pid = c.persons.get(xref);
            if (pid == null) {
                unresolved.add(new Raw("", "0 CHIL @" + xref + "@"));
                c.warnings.warn("UNRESOLVED_REFERENCE", "Familie @" + gf.xref() + "@: Kind @" + xref + "@ existiert nicht und wurde nicht verknüpft (Verweis bleibt als Rohtext erhalten).",
                        gf.lineNo(), gf.xref());
            } else if (seen.add(pid)) {
                f.addMember(pid, MemberRole.CHILD, relations.getOrDefault(xref, ChildRelation.BIRTH), childPos++);
            } else {
                c.warnings.warn("DUPLICATE_MEMBER", "Familie @" + gf.xref() + "@: Person @" + xref + "@ ist mehrfach eingetragen; nur der erste Eintrag wird übernommen.",
                        gf.lineNo(), gf.xref());
            }
        }
        em.persist(f);
        c.counts.families++;
        int eventOrder = 0;
        for (GedcomModel.Event ge : gf.events()) {
            persistEvent(c, ge, null, f, eventOrder++);
        }
        c.phase3.add(() -> {
            for (GedcomModel.Citation gc : gf.citations()) {
                persistCitation(c, gc, null, f.getId(), null, null, gf.lineNo(), gf.xref());
            }
            for (String m : gf.mediaXrefs()) {
                linkMedia(c, m, null, f.getId(), null, null, gf.lineNo(), gf.xref());
            }
            List<Raw> all = new ArrayList<>(unresolved);
            all.addAll(gf.raw());
            raw(c, "FAM", f.getId(), all);
        });
        tick(c);
    }

    // ------------------------------------------------------------------ Ereignisse, Zitate, Medien

    /**
     * Ereignis: der Ort wird sofort aufgeloest (Phase 1), die Ereigniszeile selbst erst in Phase 2 geschrieben (nach
     * Person/Familie), Zitate und Rohdaten des Ereignisses in Phase 3 (nach dem Ereignis).
     */
    private void persistEvent(Ctx c, GedcomModel.Event ge, Person person, Family family, int order) {
        de.vornfahren.event.Event e = new de.vornfahren.event.Event();
        e.setTreeId(c.treeId);
        e.setType(ge.type());
        e.setCustomType(cut(ge.customType(), 200));
        e.applyDate(safeDate(ge.dateText(), ge.type(), c.currentLine, c.currentXref, c));
        if (e.getDateOriginal() != null && e.getDateOriginal().length() > 200) {
            e.setDateOriginal(e.getDateOriginal().substring(0, 200));
        }
        e.setPlaceOriginal(cut(ge.placeText(), 1000));
        e.setPlaceId(c.places.resolve(ge.placeText(), ge.coordinates()));
        e.setDescription(ge.description());
        e.setNotes(ge.note());
        e.setSortOrder(order);
        final int line = c.currentLine;
        final String xref = c.currentXref;
        c.phase2.add(() -> {
            e.setPersonId(person == null ? null : person.getId());
            e.setFamilyId(family == null ? null : family.getId());
            em.persist(e);
        });
        c.counts.events++;
        c.phase3.add(() -> {
            for (Raw r : ge.raw()) {
                addRaw(c, "EVENT", e.getId(), r);
            }
            for (GedcomModel.Citation gc : ge.citations()) {
                persistCitation(c, gc, null, null, e.getId(), null, line, xref);
            }
            for (String m : ge.mediaXrefs()) {
                linkMedia(c, m, null, null, e.getId(), null, line, xref);
            }
        });
    }

    private void persistCitation(Ctx c, GedcomModel.Citation gc, UUID personId, UUID familyId, UUID eventId, UUID nameId, int line,
                                 String xref) {
        UUID sourceId;
        if (gc.sourceXref() != null) {
            sourceId = c.sources.get(gc.sourceXref());
            if (sourceId == null) {
                c.warnings.warn("UNRESOLVED_REFERENCE", "Verweis auf die unbekannte Quelle @" + gc.sourceXref() + "@ wurde nicht verknüpft.", line, xref);
                return;
            }
        } else {
            String title = gc.inlineTitle() == null || gc.inlineTitle().isBlank() ? "(Quelle ohne Titel)" : gc.inlineTitle().strip();
            sourceId = c.inlineSources.get(title);
            if (sourceId == null) {
                Source s = new Source();
                s.setTreeId(c.treeId);
                s.setImportId(c.importId);
                s.setTitle(cut(title, 500));
                em.persist(s);
                em.flush();   // Quelle vor dem abhaengigen Zitat schreiben
                sourceId = s.getId();
                c.inlineSources.put(title, sourceId);
                c.counts.sources++;
            }
        }
        Citation ci = new Citation();
        ci.setTreeId(c.treeId);
        ci.setSourceId(sourceId);
        ci.setPersonId(personId);
        ci.setFamilyId(familyId);
        ci.setEventId(eventId);
        ci.setNameId(nameId);
        ci.setPage(cut(gc.page(), 500));
        ci.setQuality(gc.quality() != null && gc.quality() >= 0 && gc.quality() <= 3 ? gc.quality() : null);
        ci.setDataText(gc.dataText());
        ci.setNotes(gc.note());
        ci.setSortOrder(c.order++);
        em.persist(ci);
        raw(c, "CITA", ci.getId(), gc.raw());
        for (String m : gc.mediaXrefs()) {
            c.phase4.add(() -> linkMedia(c, m, null, null, null, ci.getId(), line, xref));
        }
    }

    private void linkMedia(Ctx c, String xref, UUID personId, UUID familyId, UUID eventId, UUID citationId, int line, String ownerXref) {
        UUID mediaId = c.media.get(xref);
        if (mediaId == null) {
            c.warnings.warn("UNRESOLVED_REFERENCE", "Verweis auf das unbekannte Medium @" + xref + "@ wurde nicht verknüpft.", line, ownerXref);
            return;
        }
        MediaLink l = new MediaLink();
        l.setMediaId(mediaId);
        l.setPersonId(personId);
        l.setFamilyId(familyId);
        l.setEventId(eventId);
        l.setCitationId(citationId);
        l.setSortOrder(c.order++);
        em.persist(l);
    }

    // ------------------------------------------------------------------ Hilfen

    private GenealogicalDate safeDate(String text, EventType type, Integer line, String xref, Ctx c) {
        try {
            return GenealogicalDate.parse(text);
        } catch (InvalidDateException ex) {
            if (c != null) {
                c.warnings.warn("INVALID_DATE", (type == null ? "" : type.label() + ": ") + ex.getMessage()
                        + " Der Originaltext wurde als Text übernommen.", line, xref);
            }
            return GenealogicalDate.phrase(text);
        }
    }

    private GenealogicalDate safeDate(String text, EventType type, Integer line, String xref) {
        return safeDate(text, type, line, xref, null);
    }

    private void raw(Ctx c, String ownerType, UUID ownerId, List<Raw> raws) {
        for (Raw r : raws) {
            addRaw(c, ownerType, ownerId, r);
        }
    }

    private void addRaw(Ctx c, String ownerType, UUID ownerId, Raw r) {
        RawRecord rr = new RawRecord();
        rr.setTreeId(c.treeId);
        rr.setOwnerType(ownerType);
        rr.setOwnerId(ownerId);
        rr.setParentPath(r.parentPath());
        rr.setRawText(r.text());
        rr.setSortOrder(c.order++);
        em.persist(rr);
    }

    private void tick(Ctx c) {
        if (++c.pending >= FLUSH_EVERY) {
            flush(c);
        }
    }

    /** Schreibt in Abhaengigkeitsreihenfolge: Eltern-Zeilen -> Ereignisse -> Zitate/Medienlinks/Rohdaten. */
    private void flush(Ctx c) {
        em.flush();
        for (Runnable r : new ArrayList<>(c.phase2)) {
            r.run();
        }
        c.phase2.clear();
        em.flush();
        for (Runnable r : new ArrayList<>(c.phase3)) {
            r.run();
        }
        c.phase3.clear();
        em.flush();
        for (Runnable r : new ArrayList<>(c.phase4)) {
            r.run();
        }
        c.phase4.clear();
        em.flush();
        em.clear();
        c.pending = 0;
    }

    private static String cut(String s, int max) {
        if (s == null) {
            return null;
        }
        return s.length() <= max ? s : s.substring(0, max);
    }
}
