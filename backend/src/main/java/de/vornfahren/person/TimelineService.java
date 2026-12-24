package de.vornfahren.person;

import de.vornfahren.event.Event;
import de.vornfahren.event.EventDtos.EventDto;
import de.vornfahren.event.EventRepository;
import de.vornfahren.event.EventService;
import de.vornfahren.event.EventType;
import de.vornfahren.family.Family;
import de.vornfahren.family.FamilyMember;
import de.vornfahren.family.FamilyRepository;
import de.vornfahren.family.MemberRole;
import de.vornfahren.person.PersonDtos.TimelineItemDto;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Lebenslauf als Zeitachse: eigene Ereignisse, Heiraten/Scheidungen, Geburten der Kinder sowie
 * Tod von Eltern und Partnern - sortiert nach dem fruehestmoeglichen Datum.
 */
@Service
@Transactional(readOnly = true)
public class TimelineService {

    private final EventRepository events;
    private final FamilyRepository families;
    private final PersonRepository persons;
    private final EventService eventService;

    public TimelineService(EventRepository events, FamilyRepository families, PersonRepository persons, EventService eventService) {
        this.events = events;
        this.families = families;
        this.persons = persons;
        this.eventService = eventService;
    }

    public List<TimelineItemDto> timeline(Person p) {
        List<TimelineItemDto> items = new ArrayList<>();
        for (Event e : events.findByPersonIdOrderBySortOrderAsc(p.getId())) {
            items.add(item("OWN", label(e), e, null));
        }
        List<Family> asPartner = families.findFamiliesOfPersons(List.of(p.getId()), MemberRole.PARTNER);
        List<Family> asChild = families.findFamiliesOfPersons(List.of(p.getId()), MemberRole.CHILD);

        Set<UUID> related = new LinkedHashSet<>();
        asPartner.forEach(f -> f.getMembers().forEach(m -> related.add(m.getPersonId())));
        asChild.forEach(f -> f.partners().forEach(m -> related.add(m.getPersonId())));
        related.remove(p.getId());
        Map<UUID, Person> people = persons.findAllById(related).stream().collect(Collectors.toMap(Person::getId, x -> x));

        // Familienereignisse (Heirat, Scheidung, ...)
        List<UUID> famIds = asPartner.stream().map(Family::getId).toList();
        if (!famIds.isEmpty()) {
            Map<UUID, Family> byId = asPartner.stream().collect(Collectors.toMap(Family::getId, f -> f));
            for (Event e : events.findByFamilyIds(famIds)) {
                Family f = byId.get(e.getFamilyId());
                UUID partner = f.partners().stream().map(FamilyMember::getPersonId).filter(id -> !id.equals(p.getId())).findFirst().orElse(null);
                String with = partner != null && people.containsKey(partner) ? " mit " + people.get(partner).getDisplayName() : "";
                items.add(item("FAMILY", e.getType().label() + with, e, partner));
            }
        }

        // Geburten der Kinder, Tod von Partnern und Eltern
        Set<UUID> children = new LinkedHashSet<>();
        asPartner.forEach(f -> f.children().forEach(m -> children.add(m.getPersonId())));
        Map<UUID, Person> childPeople = persons.findAllById(children).stream().collect(Collectors.toMap(Person::getId, x -> x));
        for (Event e : events.findByPersonIdsAndTypes(children, List.of(EventType.BIRT))) {
            Person c = childPeople.get(e.getPersonId());
            items.add(item("CHILD_BIRTH", "Geburt des Kindes " + (c == null ? "" : c.getDisplayName()), e, e.getPersonId()));
        }
        Set<UUID> partnerIds = asPartner.stream().flatMap(f -> f.partners().stream()).map(FamilyMember::getPersonId)
                .filter(id -> !id.equals(p.getId())).collect(Collectors.toSet());
        Set<UUID> parentIds = asChild.stream().flatMap(f -> f.partners().stream()).map(FamilyMember::getPersonId).collect(Collectors.toSet());
        Set<UUID> deathOf = new LinkedHashSet<>(partnerIds);
        deathOf.addAll(parentIds);
        for (Event e : events.findByPersonIdsAndTypes(deathOf, List.of(EventType.DEAT))) {
            Person o = people.get(e.getPersonId());
            String role = parentIds.contains(e.getPersonId()) ? "Elternteils" : "Partners";
            items.add(item("RELATIVE_DEATH", "Tod des " + role + " " + (o == null ? "" : o.getDisplayName()), e, e.getPersonId()));
        }
        items.sort(Comparator.comparing(TimelineItemDto::sortDate, Comparator.nullsLast(Comparator.naturalOrder())));
        return items;
    }

    private TimelineItemDto item(String kind, String label, Event e, UUID related) {
        EventDto dto = eventService.toDto(e);
        LocalDate sort = e.getDateEarliest() != null ? e.getDateEarliest() : e.getDateLatest();
        return new TimelineItemDto(kind, label, e.getDateOriginal(), sort, related, dto);
    }

    private static String label(Event e) {
        String base = e.getType().label();
        if (e.getCustomType() != null) {
            base = base + " (" + e.getCustomType() + ")";
        }
        if (e.getType().isAttribute() && e.getDescription() != null) {
            return base + ": " + e.getDescription();
        }
        return base;
    }
}
