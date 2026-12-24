package de.vornfahren.family;

import de.vornfahren.common.web.NotFoundException;
import de.vornfahren.event.Event;
import de.vornfahren.event.EventRepository;
import de.vornfahren.event.EventService;
import de.vornfahren.event.EventType;
import de.vornfahren.family.FamilyDtos.ChildDto;
import de.vornfahren.family.FamilyDtos.ParentFamilyDto;
import de.vornfahren.family.FamilyDtos.PartnerFamilyDto;
import de.vornfahren.family.FamilyDtos.RelativesDto;
import de.vornfahren.family.FamilyDtos.SiblingDto;
import de.vornfahren.person.Person;
import de.vornfahren.person.PersonDtos.PersonSummaryDto;
import de.vornfahren.person.PersonMapper;
import de.vornfahren.person.PersonRepository;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Verwandtschaft einer Person: Eltern, Partner, Kinder, Geschwister (voll/halb), Stiefeltern. */
@Service
@Transactional(readOnly = true)
public class RelativesService {

    private final PersonRepository persons;
    private final FamilyRepository families;
    private final FamilyMemberRepository members;
    private final EventRepository events;
    private final EventService eventService;

    public RelativesService(PersonRepository persons, FamilyRepository families, FamilyMemberRepository members,
                            EventRepository events, EventService eventService) {
        this.persons = persons;
        this.families = families;
        this.members = members;
        this.events = events;
        this.eventService = eventService;
    }

    public RelativesDto relatives(UUID personId) {
        persons.findById(personId).orElseThrow(() -> new NotFoundException("Person", personId));

        // Familien, in denen die Person Kind bzw. Partner ist
        // deterministische Reihenfolge (Anlagezeitpunkt); die Ehen werden danach stabil nach Heiratsdatum sortiert
        Comparator<Family> byCreation = Comparator.comparing(Family::getCreatedAt, Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(Family::getId);
        List<Family> childOf = new ArrayList<>(families.findFamiliesOfPersons(List.of(personId), MemberRole.CHILD));
        List<Family> partnerIn = new ArrayList<>(families.findFamiliesOfPersons(List.of(personId), MemberRole.PARTNER));
        childOf.sort(byCreation);
        partnerIn.sort(byCreation);

        // Eltern: weitere Familien der Eltern fuer Halbgeschwister/Stiefeltern
        Set<UUID> parentIds = childOf.stream().flatMap(f -> f.partners().stream()).map(FamilyMember::getPersonId)
                .collect(Collectors.toCollection(LinkedHashSet::new));
        List<Family> parentsFamilies = parentIds.isEmpty() ? List.of()
                : families.findFamiliesOfPersons(parentIds, MemberRole.PARTNER);

        Set<UUID> allPersonIds = new LinkedHashSet<>();
        Stream.of(childOf, partnerIn, parentsFamilies).flatMap(List::stream)
                .forEach(f -> f.getMembers().forEach(m -> allPersonIds.add(m.getPersonId())));
        Map<UUID, PersonSummaryDto> sums = persons.findAllById(allPersonIds).stream()
                .collect(Collectors.toMap(Person::getId, PersonMapper::toSummary));

        Set<UUID> famIds = partnerIn.stream().map(Family::getId).collect(Collectors.toSet());
        Map<UUID, List<Event>> famEvents = famIds.isEmpty() ? Map.of()
                : events.findByFamilyIds(famIds).stream().collect(Collectors.groupingBy(Event::getFamilyId));

        // --- Eltern
        List<ParentFamilyDto> parentFamilies = new ArrayList<>();
        for (Family f : childOf) {
            FamilyMember me = f.getMembers().stream().filter(m -> m.getPersonId().equals(personId)).findFirst().orElseThrow();
            List<PersonSummaryDto> parents = f.partners().stream().sorted(Comparator.comparingInt(FamilyMember::getPosition))
                    .map(m -> sums.get(m.getPersonId())).filter(java.util.Objects::nonNull).toList();
            ChildRelation rel = me.getChildRelation();
            parentFamilies.add(new ParentFamilyDto(f.getId(), rel, rel.label(), parents));
        }

        // --- Partner und Kinder
        List<PartnerFamilyDto> partnerFamilies = new ArrayList<>();
        for (Family f : partnerIn) {
            PersonSummaryDto partner = f.partners().stream().filter(m -> !m.getPersonId().equals(personId)).findFirst()
                    .map(m -> sums.get(m.getPersonId())).orElse(null);
            List<ChildDto> kids = f.children().stream().map(m -> new ChildDto(sums.get(m.getPersonId()), m.getChildRelation(),
                    m.getChildRelation().label())).filter(c -> c.person() != null)
                    .sorted(Comparator.comparing((ChildDto c) -> c.person().birthYear(), Comparator.nullsLast(Comparator.naturalOrder())))
                    .toList();
            List<Event> fe = famEvents.getOrDefault(f.getId(), List.of());
            partnerFamilies.add(new PartnerFamilyDto(f.getId(), partner, f.getPartnershipType(), f.getStatus(),
                    f.getStatus().label(), firstEvent(fe, EventType.MARR), firstEvent(fe, EventType.DIV), kids));
        }
        partnerFamilies.sort(Comparator.comparing((PartnerFamilyDto p) -> p.marriage() == null || p.marriage().date() == null
                ? null : p.marriage().date().earliest(), Comparator.nullsLast(Comparator.naturalOrder())));

        // --- Geschwister
        Map<UUID, SiblingDto> siblings = new LinkedHashMap<>();
        for (Family f : childOf) {
            for (FamilyMember c : f.children()) {
                if (!c.getPersonId().equals(personId) && sums.get(c.getPersonId()) != null) {
                    siblings.put(c.getPersonId(), new SiblingDto(sums.get(c.getPersonId()), "FULL"));
                }
            }
        }
        Set<UUID> ownFamilies = childOf.stream().map(Family::getId).collect(Collectors.toSet());
        for (Family f : parentsFamilies) {
            if (ownFamilies.contains(f.getId())) {
                continue;
            }
            for (FamilyMember c : f.children()) {
                if (!c.getPersonId().equals(personId) && !siblings.containsKey(c.getPersonId()) && sums.get(c.getPersonId()) != null) {
                    siblings.put(c.getPersonId(), new SiblingDto(sums.get(c.getPersonId()), "HALF"));
                }
            }
        }

        // --- Stiefeltern: weitere Partner der Eltern + Partner von Familien mit Stiefkind-Beziehung
        Map<UUID, PersonSummaryDto> stepParents = new LinkedHashMap<>();
        for (Family f : parentsFamilies) {
            if (ownFamilies.contains(f.getId())) {
                continue;
            }
            for (FamilyMember m : f.partners()) {
                if (!parentIds.contains(m.getPersonId()) && sums.get(m.getPersonId()) != null) {
                    stepParents.put(m.getPersonId(), sums.get(m.getPersonId()));
                }
            }
        }
        for (Family f : childOf) {
            boolean stepRel = f.getMembers().stream().anyMatch(m -> m.getPersonId().equals(personId)
                    && m.getChildRelation() == ChildRelation.STEP);
            if (stepRel) {
                f.partners().forEach(m -> {
                    if (sums.get(m.getPersonId()) != null) {
                        stepParents.put(m.getPersonId(), sums.get(m.getPersonId()));
                    }
                });
            }
        }
        return new RelativesDto(parentFamilies, partnerFamilies, new ArrayList<>(siblings.values()),
                new ArrayList<>(stepParents.values()));
    }

    private de.vornfahren.event.EventDtos.EventDto firstEvent(List<Event> list, EventType type) {
        return list.stream().filter(e -> e.getType() == type).findFirst().map(eventService::toDto).orElse(null);
    }
}
