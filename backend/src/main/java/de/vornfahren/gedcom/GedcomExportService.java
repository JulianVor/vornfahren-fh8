package de.vornfahren.gedcom;

import de.vornfahren.common.web.NotFoundException;
import de.vornfahren.event.Event;
import de.vornfahren.event.EventRepository;
import de.vornfahren.event.EventType;
import de.vornfahren.family.ChildRelation;
import de.vornfahren.family.Family;
import de.vornfahren.family.FamilyLink;
import de.vornfahren.family.FamilyMemberRepository;
import de.vornfahren.family.FamilyRepository;
import de.vornfahren.family.FamilyStatus;
import de.vornfahren.family.MemberRole;
import de.vornfahren.family.PartnershipType;
import de.vornfahren.gedcom.parser.GedcomWriter;
import de.vornfahren.media.Media;
import de.vornfahren.media.MediaLink;
import de.vornfahren.media.MediaLinkRepository;
import de.vornfahren.media.MediaRepository;
import de.vornfahren.person.Person;
import de.vornfahren.person.PersonName;
import de.vornfahren.person.PersonRepository;
import de.vornfahren.person.PersonSex;
import de.vornfahren.person.Sex;
import de.vornfahren.place.Place;
import de.vornfahren.place.PlaceContextService;
import de.vornfahren.place.PlaceRepository;
import de.vornfahren.source.Citation;
import de.vornfahren.source.CitationRepository;
import de.vornfahren.source.Source;
import de.vornfahren.source.SourceRepository;
import de.vornfahren.tree.Tree;
import de.vornfahren.tree.TreeRepository;
import java.io.IOException;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * GEDCOM-5.5.1-Export (UTF-8 mit BOM). Streamt in Bloecken, damit auch grosse Staemme wenig Speicher brauchen.
 * Urspruengliche Kennungen (@I1@), Originalorte, Originaldaten (neu als GEDCOM-Datum formuliert) und alle beim
 * Import erhaltenen unbekannten Strukturen werden wieder ausgegeben.
 */
@Service
@Transactional(readOnly = true)
public class GedcomExportService {

    private static final int CHUNK = 200;

    private final TreeRepository trees;
    private final PersonRepository persons;
    private final FamilyRepository families;
    private final FamilyMemberRepository members;
    private final EventRepository events;
    private final SourceRepository sources;
    private final CitationRepository citations;
    private final MediaRepository media;
    private final MediaLinkRepository mediaLinks;
    private final RawRecordRepository rawRecords;
    private final PlaceRepository places;
    private final PlaceContextService placeContexts;

    public GedcomExportService(TreeRepository trees, PersonRepository persons, FamilyRepository families,
                               FamilyMemberRepository members, EventRepository events, SourceRepository sources,
                               CitationRepository citations, MediaRepository media, MediaLinkRepository mediaLinks,
                               RawRecordRepository rawRecords, PlaceRepository places, PlaceContextService placeContexts) {
        this.trees = trees;
        this.persons = persons;
        this.families = families;
        this.members = members;
        this.events = events;
        this.sources = sources;
        this.citations = citations;
        this.media = media;
        this.mediaLinks = mediaLinks;
        this.rawRecords = rawRecords;
        this.places = places;
        this.placeContexts = placeContexts;
    }

    public String fileName(UUID treeId) {
        Tree t = trees.findById(treeId).orElseThrow(() -> new NotFoundException("Stammbaum", treeId));
        String base = t.getName().replaceAll("[^\\p{L}\\p{N}_-]+", "_");
        return (base.isBlank() ? "stammbaum" : base) + ".ged";
    }

    /** Schreibt den kompletten Stammbaum als GEDCOM. */
    public void export(UUID treeId, OutputStream os) throws IOException {
        Tree tree = trees.findById(treeId).orElseThrow(() -> new NotFoundException("Stammbaum", treeId));
        os.write(new byte[]{(byte) 0xEF, (byte) 0xBB, (byte) 0xBF});
        Writer out = new OutputStreamWriter(os, StandardCharsets.UTF_8);
        GedcomWriter w = new GedcomWriter(out);
        Ctx c = prepare(treeId);

        header(w, tree, c.xrefs.submitter);
        List<UUID> personIds = sortedByXref(c.xrefs.persons);
        for (int i = 0; i < personIds.size(); i += CHUNK) {
            List<UUID> chunk = personIds.subList(i, Math.min(personIds.size(), i + CHUNK));
            writePersons(w, c, chunk);
        }
        List<UUID> familyIds = sortedByXref(c.xrefs.families);
        for (int i = 0; i < familyIds.size(); i += CHUNK) {
            writeFamilies(w, c, familyIds.subList(i, Math.min(familyIds.size(), i + CHUNK)));
        }
        List<UUID> sourceIds = sortedByXref(c.xrefs.sources);
        for (int i = 0; i < sourceIds.size(); i += CHUNK) {
            writeSources(w, c, sourceIds.subList(i, Math.min(sourceIds.size(), i + CHUNK)));
        }
        for (Map.Entry<String, String> r : c.repositories.entrySet()) {
            w.record(r.getValue(), "REPO");
            w.line(1, "NAME", r.getKey());
        }
        List<UUID> mediaIds = sortedByXref(c.xrefs.media);
        for (int i = 0; i < mediaIds.size(); i += CHUNK) {
            writeMedia(w, c, mediaIds.subList(i, Math.min(mediaIds.size(), i + CHUNK)));
        }
        w.raw("0 TRLR");
        out.flush();
    }

    /** Stabile, "natuerliche" Reihenfolge nach kuenstlicher Kennung (I2 vor I10): gleiche Daten -> gleiche Datei. */
    private static List<UUID> sortedByXref(Map<UUID, String> xrefs) {
        List<UUID> sorted = new ArrayList<>(xrefs.keySet());
        sorted.sort(Comparator.comparing((UUID id) -> prefixOf(xrefs.get(id))).thenComparingLong(id -> numberOf(xrefs.get(id)))
                .thenComparing(id -> xrefs.get(id)));
        return sorted;
    }

    private static String prefixOf(String xref) {
        int i = 0;
        while (i < xref.length() && !Character.isDigit(xref.charAt(i))) {
            i++;
        }
        return xref.substring(0, i);
    }

    private static long numberOf(String xref) {
        String digits = xref.substring(prefixOf(xref).length()).replaceAll("[^0-9].*$", "");
        try {
            return digits.isEmpty() ? Long.MAX_VALUE : Long.parseLong(digits);
        } catch (NumberFormatException e) {
            return Long.MAX_VALUE;
        }
    }

    // ------------------------------------------------------------------ Vorbereitung

    private static final class Ctx {
        final ExportXrefs xrefs;

        Ctx(ExportXrefs xrefs) {
            this.xrefs = xrefs;
        }

        Map<UUID, Sex> sex = new HashMap<>();
        Map<UUID, List<FamilyLink>> linksByPerson = new HashMap<>();
        Map<UUID, List<FamilyLink>> linksByFamily = new HashMap<>();
        Map<UUID, java.time.LocalDate> marriageDate = new HashMap<>();
        Map<UUID, List<MediaLink>> citationMedia = new HashMap<>();
        Map<String, String> repositories = new LinkedHashMap<>();   // Text -> Kennung
        Map<UUID, String> placeText = new HashMap<>();
        Map<UUID, Place> placeEntities = new HashMap<>();
    }

    private Ctx prepare(UUID treeId) {
        Ctx c = new Ctx(new ExportXrefs(persons.findXrefsByTreeId(treeId), families.findXrefsByTreeId(treeId),
                sources.findXrefsByTreeId(treeId), media.findXrefsByTreeId(treeId)));
        persons.findSexByTreeId(treeId).forEach((PersonSex s) -> c.sex.put(s.id(), s.sex()));
        for (FamilyLink l : members.findLinksByTreeId(treeId)) {
            c.linksByPerson.computeIfAbsent(l.personId(), k -> new ArrayList<>()).add(l);
            c.linksByFamily.computeIfAbsent(l.familyId(), k -> new ArrayList<>()).add(l);
        }
        events.findMarriageDates(treeId).forEach(d -> {
            if (d.date() != null) {
                c.marriageDate.put(d.familyId(), d.date());
            }
        });
        // Mehrere Familien einer Person: Ehen nach Heiratsdatum (ohne Datum zuletzt), sonst nach Kennung - stabile Ausgabe
        Comparator<FamilyLink> byMarriage = Comparator
                .comparing((FamilyLink l) -> c.marriageDate.get(l.familyId()), Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(l -> prefixOf(c.xrefs.families.get(l.familyId())))
                .thenComparingLong(l -> numberOf(c.xrefs.families.get(l.familyId())))
                .thenComparing(l -> c.xrefs.families.get(l.familyId()));
        c.linksByPerson.values().forEach(list -> list.sort(byMarriage));
        return c;
    }

    private void header(GedcomWriter w, Tree tree, String submitter) {
        LocalDateTime now = LocalDateTime.now();
        w.raw("0 HEAD");
        w.line(1, "SOUR", "VORNFAHREN");
        w.line(2, "NAME", "Vornfahren");
        w.line(2, "VERS", "0.1.0");
        w.line(1, "DEST", "ANY");
        w.line(1, "DATE", now.format(DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)).toUpperCase(Locale.ROOT));
        w.line(2, "TIME", now.format(DateTimeFormatter.ofPattern("HH:mm:ss")));
        w.pointer(1, "SUBM", submitter);
        w.line(1, "FILE", fileName(tree.getId()));
        w.raw("1 GEDC");
        w.line(2, "VERS", "5.5.1");
        w.line(2, "FORM", "LINEAGE-LINKED");
        w.line(1, "CHAR", "UTF-8");
        w.line(1, "LANG", "German");
        w.record(submitter, "SUBM");
        w.line(1, "NAME", "Vornfahren Export");
    }

    // ------------------------------------------------------------------ Personen

    private void writePersons(GedcomWriter w, Ctx c, List<UUID> ids) {
        Map<UUID, Person> byId = persons.findAllById(ids).stream().collect(Collectors.toMap(Person::getId, p -> p));
        Map<UUID, List<Event>> evs = events.findByPersonIdIn(ids).stream().collect(Collectors.groupingBy(Event::getPersonId));
        List<Citation> allPersonCites = citations.findByPersonIdIn(ids).stream().sorted(Comparator.comparingInt(Citation::getSortOrder)).toList();
        Map<UUID, List<Citation>> personCites = allPersonCites.stream().filter(ci -> ci.getNameId() == null).collect(Collectors.groupingBy(Citation::getPersonId));
        Map<UUID, List<Citation>> nameCites = allPersonCites.stream().filter(ci -> ci.getNameId() != null).collect(Collectors.groupingBy(Citation::getNameId));
        List<UUID> eventIds = evs.values().stream().flatMap(List::stream).map(Event::getId).toList();
        Map<UUID, List<Citation>> eventCites = eventIds.isEmpty() ? Map.of()
                : citations.findByEventIdIn(eventIds).stream().sorted(Comparator.comparingInt(Citation::getSortOrder)).collect(Collectors.groupingBy(Citation::getEventId));
        Map<UUID, List<MediaLink>> personMedia = mediaLinks.findByPersonIdIn(ids).stream().sorted(Comparator.comparingInt(MediaLink::getSortOrder)).collect(Collectors.groupingBy(MediaLink::getPersonId));
        Map<UUID, List<MediaLink>> eventMedia = eventIds.isEmpty() ? Map.of()
                : mediaLinks.findByEventIdIn(eventIds).stream().sorted(Comparator.comparingInt(MediaLink::getSortOrder)).collect(Collectors.groupingBy(MediaLink::getEventId));

        List<UUID> owners = new ArrayList<>(ids);
        byId.values().forEach(p -> p.getNames().forEach(n -> owners.add(n.getId())));
        owners.addAll(eventIds);
        personCites.values().forEach(l -> l.forEach(ci -> owners.add(ci.getId())));
        nameCites.values().forEach(l -> l.forEach(ci -> owners.add(ci.getId())));
        eventCites.values().forEach(l -> l.forEach(ci -> owners.add(ci.getId())));
        Map<UUID, List<RawRecord>> raw = rawBy(owners);
        List<UUID> citationIds = new ArrayList<>();
        personCites.values().forEach(l -> l.forEach(ci -> citationIds.add(ci.getId())));
        nameCites.values().forEach(l -> l.forEach(ci -> citationIds.add(ci.getId())));
        eventCites.values().forEach(l -> l.forEach(ci -> citationIds.add(ci.getId())));
        loadCitationMedia(c, citationIds);
        loadPlaces(c, evs.values().stream().flatMap(List::stream).toList());

        for (UUID id : ids) {
            Person p = byId.get(id);
            if (p == null) {
                continue;
            }
            w.record(c.xrefs.persons.get(id), "INDI");
            List<PersonName> names = new ArrayList<>(p.getNames());
            names.sort(Comparator.comparing((PersonName n) -> !n.isPrimary()).thenComparingInt(PersonName::getSortOrder));
            for (PersonName n : names) {
                writeName(w, c, n, raw.getOrDefault(n.getId(), List.of()), nameCites.getOrDefault(n.getId(), List.of()), raw);
            }
            if (p.getSex() != Sex.UNKNOWN) {
                w.line(1, "SEX", p.getSex().toGedcom());
            }
            for (Event e : sortEvents(evs.getOrDefault(id, List.of()))) {
                writeEvent(w, c, e, 1, eventCites.getOrDefault(e.getId(), List.of()), eventMedia.getOrDefault(e.getId(), List.of()),
                        raw.getOrDefault(e.getId(), List.of()), raw);
            }
            List<FamilyLink> links = c.linksByPerson.getOrDefault(id, List.of());
            for (FamilyLink l : links) {
                if (l.role() == MemberRole.CHILD) {
                    w.pointer(1, "FAMC", c.xrefs.families.get(l.familyId()));
                    String pedi = l.childRelation() == null ? null : l.childRelation().toGedcomPedi();
                    if (pedi != null && l.childRelation() != ChildRelation.BIRTH) {
                        w.line(2, "PEDI", pedi);
                    }
                }
            }
            for (FamilyLink l : links) {
                if (l.role() == MemberRole.PARTNER) {
                    w.pointer(1, "FAMS", c.xrefs.families.get(l.familyId()));
                }
            }
            writeNote(w, 1, p.getNotes(), raw.getOrDefault(id, List.of()));
            for (Citation ci : personCites.getOrDefault(id, List.of())) {
                writeCitation(w, c, ci, 1, raw.getOrDefault(ci.getId(), List.of()));
            }
            for (MediaLink ml : personMedia.getOrDefault(id, List.of())) {
                String x = c.xrefs.media.get(ml.getMediaId());
                if (x != null) {
                    w.pointer(1, "OBJE", x);
                }
            }
            writeRaw(w, raw.getOrDefault(id, List.of()), "", 1);
        }
    }

    private void writeName(GedcomWriter w, Ctx c, PersonName n, List<RawRecord> raws, List<Citation> cites, Map<UUID, List<RawRecord>> rawByOwner) {
        StringBuilder value = new StringBuilder();
        if (n.getPrefix() != null) {
            value.append(n.getPrefix()).append(' ');
        }
        if (n.getGiven() != null) {
            value.append(n.getGiven());
        }
        value.append(" /").append(n.getSurname() == null ? "" : n.getSurname()).append('/');
        if (n.getSuffix() != null) {
            value.append(' ').append(n.getSuffix());
        }
        w.line(1, "NAME", value.toString().strip());
        String type = n.getNameType().toGedcomType();
        if (type != null) {
            w.line(2, "TYPE", type);
        }
        if (n.getPrefix() != null) {
            w.line(2, "NPFX", n.getPrefix());
        }
        if (n.getGiven() != null) {
            w.line(2, "GIVN", n.getGiven());
        }
        if (n.getNickname() != null) {
            w.line(2, "NICK", n.getNickname());
        }
        if (n.getSurname() != null) {
            w.line(2, "SURN", n.getSurname());
        }
        if (n.getSuffix() != null) {
            w.line(2, "NSFX", n.getSuffix());
        }
        writeNote(w, 2, n.getNote(), raws);
        for (Citation ci : cites) {
            writeCitation(w, c, ci, 2, rawByOwner.getOrDefault(ci.getId(), List.of()));
        }
        writeRaw(w, raws, "", 2);
    }

    // ------------------------------------------------------------------ Familien

    private void writeFamilies(GedcomWriter w, Ctx c, List<UUID> ids) {
        Map<UUID, Family> byId = families.findAllById(ids).stream().collect(Collectors.toMap(Family::getId, f -> f));
        Map<UUID, List<Event>> evs = events.findByFamilyIdIn(ids).stream().collect(Collectors.groupingBy(Event::getFamilyId));
        Map<UUID, List<Citation>> famCites = citations.findByFamilyIdIn(ids).stream().sorted(Comparator.comparingInt(Citation::getSortOrder)).collect(Collectors.groupingBy(Citation::getFamilyId));
        List<UUID> eventIds = evs.values().stream().flatMap(List::stream).map(Event::getId).toList();
        Map<UUID, List<Citation>> eventCites = eventIds.isEmpty() ? Map.of()
                : citations.findByEventIdIn(eventIds).stream().sorted(Comparator.comparingInt(Citation::getSortOrder)).collect(Collectors.groupingBy(Citation::getEventId));
        Map<UUID, List<MediaLink>> famMedia = mediaLinks.findByFamilyIdIn(ids).stream().sorted(Comparator.comparingInt(MediaLink::getSortOrder)).collect(Collectors.groupingBy(MediaLink::getFamilyId));
        Map<UUID, List<MediaLink>> eventMedia = eventIds.isEmpty() ? Map.of()
                : mediaLinks.findByEventIdIn(eventIds).stream().sorted(Comparator.comparingInt(MediaLink::getSortOrder)).collect(Collectors.groupingBy(MediaLink::getEventId));
        List<UUID> owners = new ArrayList<>(ids);
        owners.addAll(eventIds);
        famCites.values().forEach(l -> l.forEach(ci -> owners.add(ci.getId())));
        eventCites.values().forEach(l -> l.forEach(ci -> owners.add(ci.getId())));
        Map<UUID, List<RawRecord>> raw = rawBy(owners);
        List<UUID> citationIds = new ArrayList<>();
        famCites.values().forEach(l -> l.forEach(ci -> citationIds.add(ci.getId())));
        eventCites.values().forEach(l -> l.forEach(ci -> citationIds.add(ci.getId())));
        loadCitationMedia(c, citationIds);
        loadPlaces(c, evs.values().stream().flatMap(List::stream).toList());

        for (UUID id : ids) {
            Family f = byId.get(id);
            if (f == null) {
                continue;
            }
            w.record(c.xrefs.families.get(id), "FAM");
            List<FamilyLink> links = c.linksByFamily.getOrDefault(id, List.of());
            List<FamilyLink> partners = links.stream().filter(l -> l.role() == MemberRole.PARTNER)
                    .sorted(Comparator.comparingInt(FamilyLink::position)).toList();
            writePartners(w, c, partners);
            for (FamilyLink l : links.stream().filter(l -> l.role() == MemberRole.CHILD).sorted(Comparator.comparingInt(FamilyLink::position)).toList()) {
                w.pointer(1, "CHIL", c.xrefs.persons.get(l.personId()));
            }
            List<Event> famEvents = sortEvents(evs.getOrDefault(id, List.of()));
            for (Event e : famEvents) {
                writeEvent(w, c, e, 1, eventCites.getOrDefault(e.getId(), List.of()), eventMedia.getOrDefault(e.getId(), List.of()),
                        raw.getOrDefault(e.getId(), List.of()), raw);
            }
            if (f.getPartnershipType() == PartnershipType.MARRIAGE && famEvents.stream().noneMatch(e -> e.getType() == EventType.MARR)) {
                w.line(1, "MARR", "Y");
            }
            if (f.getStatus() == FamilyStatus.DIVORCED && famEvents.stream().noneMatch(e -> e.getType() == EventType.DIV)) {
                w.line(1, "DIV", "Y");
            }
            writeNote(w, 1, f.getNotes(), raw.getOrDefault(id, List.of()));
            for (Citation ci : famCites.getOrDefault(id, List.of())) {
                writeCitation(w, c, ci, 1, raw.getOrDefault(ci.getId(), List.of()));
            }
            for (MediaLink ml : famMedia.getOrDefault(id, List.of())) {
                String x = c.xrefs.media.get(ml.getMediaId());
                if (x != null) {
                    w.pointer(1, "OBJE", x);
                }
            }
            writeRaw(w, raw.getOrDefault(id, List.of()), "", 1);
        }
    }

    /** GEDCOM 5.5.1 kennt nur HUSB/WIFE: nach Geschlecht zuordnen, sonst in Reihenfolge. */
    private void writePartners(GedcomWriter w, Ctx c, List<FamilyLink> partners) {
        UUID husband = null;
        UUID wife = null;
        List<UUID> rest = new ArrayList<>();
        for (FamilyLink l : partners) {
            Sex s = c.sex.getOrDefault(l.personId(), Sex.UNKNOWN);
            if (s == Sex.MALE && husband == null) {
                husband = l.personId();
            } else if (s == Sex.FEMALE && wife == null) {
                wife = l.personId();
            } else {
                rest.add(l.personId());
            }
        }
        for (UUID r : rest) {
            if (husband == null) {
                husband = r;
            } else if (wife == null) {
                wife = r;
            }
        }
        if (husband != null) {
            w.pointer(1, "HUSB", c.xrefs.persons.get(husband));
        }
        if (wife != null) {
            w.pointer(1, "WIFE", c.xrefs.persons.get(wife));
        }
    }

    // ------------------------------------------------------------------ Quellen, Medien

    private void writeSources(GedcomWriter w, Ctx c, List<UUID> ids) {
        Map<UUID, Source> byId = sources.findAllById(ids).stream().collect(Collectors.toMap(Source::getId, s -> s));
        Map<UUID, List<RawRecord>> raw = rawBy(ids);
        for (UUID id : ids) {
            Source s = byId.get(id);
            if (s == null) {
                continue;
            }
            w.record(c.xrefs.sources.get(id), "SOUR");
            w.line(1, "TITL", s.getTitle());
            if (s.getAuthor() != null) {
                w.line(1, "AUTH", s.getAuthor());
            }
            if (s.getPublication() != null) {
                w.line(1, "PUBL", s.getPublication());
            }
            if (s.getRepository() != null) {
                String x = c.repositories.computeIfAbsent(s.getRepository(), k -> c.xrefs.next("R"));
                w.pointer(1, "REPO", x);
            }
            if (s.getUrl() != null) {
                w.line(1, "_URL", s.getUrl());
            }
            writeNote(w, 1, s.getNotes(), raw.getOrDefault(id, List.of()));
            writeRaw(w, raw.getOrDefault(id, List.of()), "", 1);
        }
    }

    private void writeMedia(GedcomWriter w, Ctx c, List<UUID> ids) {
        Map<UUID, Media> byId = media.findAllById(ids).stream().collect(Collectors.toMap(Media::getId, m -> m));
        Map<UUID, List<RawRecord>> raw = rawBy(ids);
        for (UUID id : ids) {
            Media m = byId.get(id);
            if (m == null) {
                continue;
            }
            w.record(c.xrefs.media.get(id), "OBJE");
            String file = m.getOriginalFileRef() != null ? m.getOriginalFileRef() : m.getStoredFile();
            if (file != null) {
                w.line(1, "FILE", file);
                int dot = file.lastIndexOf('.');
                if (dot >= 0 && dot < file.length() - 1) {
                    w.line(2, "FORM", file.substring(dot + 1).toLowerCase(Locale.ROOT));
                }
                if (m.getTitle() != null) {
                    w.line(2, "TITL", m.getTitle());
                }
                writeRaw(w, raw.getOrDefault(id, List.of()), "FILE", 2);
            } else if (m.getTitle() != null) {
                w.line(1, "TITL", m.getTitle());
            }
            writeNote(w, 1, m.getNotes(), raw.getOrDefault(id, List.of()));
            writeRaw(w, raw.getOrDefault(id, List.of()), "", 1);
        }
    }

    // ------------------------------------------------------------------ Ereignisse, Zitate

    private List<Event> sortEvents(List<Event> list) {
        return list.stream().sorted(Comparator.comparingInt(Event::getSortOrder)).toList();
    }

    private void loadPlaces(Ctx c, List<Event> evs) {
        Set<UUID> missing = evs.stream().map(Event::getPlaceId).filter(id -> id != null && !c.placeEntities.containsKey(id))
                .collect(Collectors.toSet());
        if (missing.isEmpty()) {
            return;
        }
        places.findAllById(missing).forEach(p -> c.placeEntities.put(p.getId(), p));
    }

    private String placeText(Ctx c, Event e) {
        if (e.getPlaceOriginal() != null) {
            return e.getPlaceOriginal();
        }
        if (e.getPlaceId() == null) {
            return null;
        }
        return c.placeText.computeIfAbsent(e.getPlaceId(), id -> placeContexts.context(id, null, null).modernLabel());
    }

    private void writeEvent(GedcomWriter w, Ctx c, Event e, int level, List<Citation> cites, List<MediaLink> mediaLinkList,
                            List<RawRecord> eventRaw, Map<UUID, List<RawRecord>> rawByOwner) {
        String value = e.getDescription();
        boolean hasData = e.getDateOriginal() != null || e.getPlaceOriginal() != null || e.getPlaceId() != null
                || e.getCustomType() != null || e.getNotes() != null || !cites.isEmpty() || !eventRaw.isEmpty();
        if (value == null && !e.getType().isAttribute() && !hasData && e.getType() != EventType.EVEN && e.getType() != EventType.FACT) {
            value = "Y";
        }
        w.line(level, e.getType().name(), value);
        int sub = level + 1;
        if (e.getCustomType() != null) {
            w.line(sub, "TYPE", e.getCustomType());
        }
        if (e.getDateOriginal() != null) {
            var d = e.date();
            w.line(sub, "DATE", d == null ? e.getDateOriginal() : d.toGedcom());
        }
        String place = placeText(c, e);
        if (place != null) {
            w.line(sub, "PLAC", place);
            Place p = e.getPlaceId() == null ? null : c.placeEntities.get(e.getPlaceId());
            if (p != null && p.getLatitude() != null && p.getLongitude() != null) {
                w.raw((sub + 1) + " MAP");
                w.line(sub + 2, "LATI", coordinate(p.getLatitude(), 'N', 'S'));
                w.line(sub + 2, "LONG", coordinate(p.getLongitude(), 'E', 'W'));
            }
            writeRaw(w, eventRaw, "PLAC", sub + 1);
        }
        writeNote(w, sub, e.getNotes(), eventRaw);
        for (Citation ci : cites) {
            writeCitation(w, c, ci, sub, rawByOwner.getOrDefault(ci.getId(), List.of()));
        }
        for (MediaLink ml : mediaLinkList) {
            String x = c.xrefs.media.get(ml.getMediaId());
            if (x != null) {
                w.pointer(sub, "OBJE", x);
            }
        }
        writeRaw(w, withoutDanglingParticipants(c, eventRaw), "", sub);
    }

    /** Beteiligte ("_SHAR @I1@"), deren Person nicht mehr exportiert wird, entfallen - sonst zeigte der Verweis ins Leere. */
    private static List<RawRecord> withoutDanglingParticipants(Ctx c, List<RawRecord> raws) {
        return raws.stream().filter(r -> {
            var pointer = SHARED_PARTICIPANT.matcher(r.getRawText());
            return !pointer.lookingAt() || c.xrefs.contains(pointer.group(1));
        }).toList();
    }

    private static final java.util.regex.Pattern SHARED_PARTICIPANT = java.util.regex.Pattern.compile("0 _SHAR @([^@]+)@");

    private static String coordinate(BigDecimal v, char pos, char neg) {
        char hemi = v.signum() >= 0 ? pos : neg;
        return hemi + v.abs().stripTrailingZeros().toPlainString();
    }

    private void writeCitation(GedcomWriter w, Ctx c, Citation ci, int level, List<RawRecord> raws) {
        String x = c.xrefs.sources.get(ci.getSourceId());
        if (x == null) {
            return;
        }
        w.pointer(level, "SOUR", x);
        if (ci.getPage() != null) {
            w.line(level + 1, "PAGE", ci.getPage());
        }
        if (ci.getQuality() != null) {
            w.line(level + 1, "QUAY", String.valueOf(ci.getQuality()));
        }
        boolean dataRaw = !at(raws, "DATA").isEmpty();
        if (ci.getDataText() != null || dataRaw) {
            w.raw((level + 1) + " DATA");
            if (ci.getDataText() != null) {
                w.line(level + 2, "TEXT", ci.getDataText());
            }
            writeRaw(w, raws, "DATA", level + 2);
        }
        writeNote(w, level + 1, ci.getNotes(), raws);
        for (MediaLink ml : c.citationMedia.getOrDefault(ci.getId(), List.of())) {
            String mx = c.xrefs.media.get(ml.getMediaId());
            if (mx != null) {
                w.pointer(level + 1, "OBJE", mx);
            }
        }
        writeRaw(w, raws, "", level + 1);
    }

    private void loadCitationMedia(Ctx c, List<UUID> citationIds) {
        c.citationMedia.clear();
        if (citationIds.isEmpty()) {
            return;
        }
        mediaLinks.findByCitationIdIn(citationIds).stream().sorted(Comparator.comparingInt(MediaLink::getSortOrder))
                .forEach(ml -> c.citationMedia.computeIfAbsent(ml.getCitationId(), k -> new ArrayList<>()).add(ml));
    }

    /** Rohdaten mit dem angegebenen Eltern-Pfad ("" = direkt am Eigentuemer). */
    private static List<RawRecord> at(List<RawRecord> raws, String path) {
        return raws.stream().filter(r -> path.equals(r.getParentPath())).toList();
    }

    private static void writeRaw(GedcomWriter w, List<RawRecord> raws, String path, int level) {
        for (RawRecord r : at(raws, path)) {
            w.rawBlock(r.getRawText(), level);
        }
    }

    /** Notiz plus die dazu erhaltenen Unterstrukturen. */
    private static void writeNote(GedcomWriter w, int level, String text, List<RawRecord> raws) {
        if (text != null) {
            w.line(level, "NOTE", text);
            writeRaw(w, raws, "NOTE", level + 1);
        }
    }

    private Map<UUID, List<RawRecord>> rawBy(List<UUID> owners) {
        if (owners.isEmpty()) {
            return Map.of();
        }
        return rawRecords.findByOwnerIdInOrderBySortOrderAsc(owners).stream()
                .collect(Collectors.groupingBy(RawRecord::getOwnerId, LinkedHashMap::new, Collectors.toList()));
    }
}
