package de.vornfahren.person;

import de.vornfahren.common.web.BusinessRuleException;
import de.vornfahren.common.web.NotFoundException;
import de.vornfahren.common.web.PageDto;
import de.vornfahren.event.Event;
import de.vornfahren.event.EventDtos.EventInput;
import de.vornfahren.event.EventRepository;
import de.vornfahren.event.EventService;
import de.vornfahren.event.EventType;
import de.vornfahren.family.Family;
import de.vornfahren.family.FamilyMemberRepository;
import de.vornfahren.family.FamilyRepository;
import de.vornfahren.family.RelativesService;
import de.vornfahren.gedcom.RawRecordRepository;
import de.vornfahren.media.MediaService;
import de.vornfahren.person.PersonDtos.LifeEventInput;
import de.vornfahren.person.PersonDtos.NameInput;
import de.vornfahren.person.PersonDtos.PersonDetailDto;
import de.vornfahren.person.PersonDtos.PersonInput;
import de.vornfahren.person.PersonDtos.PersonSearchCriteria;
import de.vornfahren.person.PersonDtos.PersonSummaryDto;
import de.vornfahren.source.SourceService;
import de.vornfahren.tree.TreeRepository;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
public class PersonService {

    private final PersonRepository persons;
    private final TreeRepository trees;
    private final EventRepository events;
    private final EventService eventService;
    private final PersonSummaryService summaries;
    private final RelativesService relativesService;
    private final SourceService sourceService;
    private final MediaService mediaService;
    private final PersonFilesService files;
    private final TimelineService timeline;
    private final FamilyRepository families;
    private final FamilyMemberRepository members;
    private final RawRecordRepository rawRecords;

    public PersonService(PersonRepository persons, TreeRepository trees, EventRepository events, EventService eventService,
                         PersonSummaryService summaries, RelativesService relativesService, SourceService sourceService,
                         MediaService mediaService, TimelineService timeline, FamilyRepository families,
                         FamilyMemberRepository members, RawRecordRepository rawRecords, PersonFilesService files) {
        this.persons = persons;
        this.trees = trees;
        this.events = events;
        this.eventService = eventService;
        this.summaries = summaries;
        this.relativesService = relativesService;
        this.sourceService = sourceService;
        this.mediaService = mediaService;
        this.files = files;
        this.timeline = timeline;
        this.families = families;
        this.members = members;
        this.rawRecords = rawRecords;
    }

    // ------------------------------------------------------------------ Lesen

    @Transactional(readOnly = true)
    public PageDto<PersonSummaryDto> search(PersonSearchCriteria c, int page, int size, String sortKey, boolean descending) {
        Sort sort = sortFor(sortKey, descending);
        var result = persons.findAll(PersonSpecs.from(c), PageRequest.of(Math.max(page, 0), Math.min(Math.max(size, 1), 200), sort));
        return PageDto.of(result, PersonMapper::toSummary);
    }

    private static Sort sortFor(String key, boolean desc) {
        Sort.Direction dir = desc ? Sort.Direction.DESC : Sort.Direction.ASC;
        String k = key == null ? "name" : key;
        return switch (k) {
            case "birthYear" -> Sort.by(new Sort.Order(dir, "birthYearFrom").nullsLast(), Sort.Order.asc("sortSurname").ignoreCase());
            case "deathYear" -> Sort.by(new Sort.Order(dir, "deathYearFrom").nullsLast(), Sort.Order.asc("sortSurname").ignoreCase());
            case "updated" -> Sort.by(new Sort.Order(dir, "updatedAt"));
            default -> Sort.by(new Sort.Order(dir, "sortSurname").ignoreCase(), new Sort.Order(dir, "sortGiven").ignoreCase());
        };
    }

    @Transactional(readOnly = true)
    public PersonSummaryDto summary(UUID id) {
        return PersonMapper.toSummary(require(id));
    }

    @Transactional(readOnly = true)
    public PersonDetailDto detail(UUID id) {
        Person p = require(id);
        return new PersonDetailDto(PersonMapper.toSummary(p), p.getNotes(), p.getVersion(),
                p.getNames().stream().map(PersonMapper::toNameDto).toList(), eventService.forPerson(id),
                relativesService.relatives(id), timeline.timeline(p), sourceService.forPerson(id), mediaService.forPerson(id),
                files.forPerson(id));
    }

    @Transactional(readOnly = true)
    public List<PersonSummaryDto> recent(UUID treeId) {
        return persons.findTop8ByTreeIdOrderByUpdatedAtDesc(treeId).stream().map(PersonMapper::toSummary).toList();
    }

    // ------------------------------------------------------------------ Schreiben

    public PersonDetailDto create(PersonInput in) {
        if (in.treeId() == null) {
            throw new BusinessRuleException("Stammbaum fehlt.");
        }
        trees.findById(in.treeId()).orElseThrow(() -> new NotFoundException("Stammbaum", in.treeId()));
        Person p = new Person();
        p.setTreeId(in.treeId());
        p.setSex(in.sex() == null ? Sex.UNKNOWN : in.sex());
        p.setNotes(blankToNull(in.notes()));
        applyNames(p, in.names());
        summaries.refresh(p);          // vergibt die ID
        p = persons.save(p);
        upsertLifeEvent(p, EventType.BIRT, in.birth());
        upsertLifeEvent(p, EventType.DEAT, in.death());
        summaries.refresh(p);
        return detail(p.getId());
    }

    public PersonDetailDto update(UUID id, PersonInput in) {
        Person p = require(id);
        if (in.version() != null && !in.version().equals(p.getVersion())) {
            throw new OptimisticLockingFailureException("Die Person wurde zwischenzeitlich von anderer Stelle geändert. Bitte neu laden.");
        }
        if (in.sex() != null) {
            p.setSex(in.sex());
        }
        p.setNotes(blankToNull(in.notes()));
        if (in.names() != null) {
            applyNames(p, in.names());
        }
        persons.save(p);
        if (in.birth() != null) {
            upsertLifeEvent(p, EventType.BIRT, in.birth());
        }
        if (in.death() != null) {
            upsertLifeEvent(p, EventType.DEAT, in.death());
        }
        summaries.refresh(p);
        return detail(id);
    }

    public void delete(UUID id) {
        Person p = require(id);
        List<UUID> ownerIds = new ArrayList<>(events.findByPersonIdOrderBySortOrderAsc(id).stream().map(Event::getId).toList());
        ownerIds.add(id);
        rawRecords.deleteByOwnerIdIn(ownerIds);
        List<Family> touched = families.findByMember(id);
        persons.delete(p);
        persons.flush();
        // Familien ohne Mitglieder bereinigen
        for (Family f : touched) {
            families.findById(f.getId()).ifPresent(fam -> {
                if (fam.getMembers().stream().noneMatch(m -> !m.getPersonId().equals(id))) {
                    families.delete(fam);
                }
            });
        }
    }

    private void applyNames(Person p, List<NameInput> inputs) {
        List<NameInput> list = inputs == null ? List.of() : inputs;
        Map<UUID, PersonName> existing = new HashMap<>();
        p.getNames().forEach(n -> existing.put(n.getId(), n));
        List<PersonName> result = new ArrayList<>();
        int order = 0;
        boolean primarySeen = false;
        for (NameInput in : list) {
            if (isBlank(in.given()) && isBlank(in.surname()) && isBlank(in.nickname())) {
                continue; // leere Namenszeile ignorieren
            }
            PersonName n = in.id() != null && existing.containsKey(in.id()) ? existing.get(in.id()) : new PersonName();
            n.setNameType(in.type() == null ? NameType.BIRTH : in.type());
            n.setGiven(blankToNull(in.given()));
            n.setSurname(blankToNull(in.surname()));
            n.setPrefix(blankToNull(in.prefix()));
            n.setSuffix(blankToNull(in.suffix()));
            n.setNickname(blankToNull(in.nickname()));
            n.setNote(blankToNull(in.note()));
            boolean primary = Boolean.TRUE.equals(in.primary()) && !primarySeen;
            primarySeen |= primary;
            n.setPrimary(primary);
            n.setSortOrder(order++);
            result.add(n);
        }
        if (!result.isEmpty() && !primarySeen) {
            result.get(0).setPrimary(true);
        }
        p.getNames().removeIf(n -> !result.contains(n));
        for (PersonName n : result) {
            if (!p.getNames().contains(n)) {
                p.addName(n);
            }
        }
        p.getNames().sort(java.util.Comparator.comparingInt(PersonName::getSortOrder));
    }

    private void upsertLifeEvent(Person p, EventType type, LifeEventInput in) {
        if (in == null) {
            return;
        }
        List<Event> existing = events.findByPersonIdsAndTypes(List.of(p.getId()), List.of(type));
        if (in.isEmpty()) {
            existing.forEach(events::delete);
            events.flush();
            return;
        }
        EventInput ei = new EventInput(null, type, null, in.date(), in.placeId(), in.placeText(), null, null);
        if (existing.isEmpty()) {
            eventService.createForPerson(p.getId(), ei);
        } else {
            eventService.update(existing.get(0).getId(), ei);
        }
    }

    private Person require(UUID id) {
        return persons.findById(id).orElseThrow(() -> new NotFoundException("Person", id));
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.strip();
    }

    public List<String> suggestions(UUID treeId, String field, String q) {
        if (q == null || q.isBlank()) {
            return List.of();
        }
        return switch (field) {
            case "given" -> persons.suggestGivenNames(treeId, q.strip());
            case "surname" -> persons.suggestSurnames(treeId, q.strip());
            case "birthPlace" -> persons.suggestBirthPlaces(treeId, q.strip());
            default -> persons.suggestNames(treeId, q.strip());
        };
    }

    public long count(UUID treeId) {
        return persons.countByTreeId(treeId);
    }

    @SuppressWarnings("unused")
    private static <T> List<T> distinct(List<T> l) {
        return l.stream().distinct().collect(Collectors.toList());
    }
}
