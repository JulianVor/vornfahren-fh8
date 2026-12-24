package de.vornfahren.map;

import de.vornfahren.common.date.DateQualifier;
import de.vornfahren.common.web.NotFoundException;
import de.vornfahren.event.Event;
import de.vornfahren.event.EventRepository;
import de.vornfahren.event.EventType;
import de.vornfahren.family.Family;
import de.vornfahren.family.FamilyMember;
import de.vornfahren.family.FamilyRepository;
import de.vornfahren.family.MemberRole;
import de.vornfahren.map.MapDtos.LifeJourneyDto;
import de.vornfahren.map.MapDtos.StationDto;
import de.vornfahren.person.Person;
import de.vornfahren.person.PersonRepository;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Lebensstationen einer Person: eigene Ereignisse sowie Familienereignisse (Heirat ...) mit Ort, chronologisch sortiert und
 * mit historischem Ortskontext zum Ereigniszeitpunkt. Ereignisse ohne Koordinaten bleiben in der Liste, erzeugen aber keinen
 * Marker; unbekannte Daten werden nie geschaetzt.
 */
@Service
@Transactional(readOnly = true)
public class LifeJourneyService {

    /** Kernereignisse, die auch ohne Ortsangabe gelistet werden (so sind Luecken sichtbar). */
    private static final Set<EventType> CORE = EnumSet.of(EventType.BIRT, EventType.CHR, EventType.BAPM, EventType.MARR,
            EventType.DEAT, EventType.BURI, EventType.CREM);
    /** Ereignisse, die pro Person nur einmal vorkommen sollten - mehrere abweichende Eintraege sind ein Widerspruch. */
    private static final Set<EventType> SINGLE = EnumSet.of(EventType.BIRT, EventType.CHR, EventType.BAPM, EventType.DEAT,
            EventType.BURI, EventType.CREM);

    private static final Comparator<Event> CHRONOLOGICAL = Comparator
            .comparing(LifeJourneyService::sortDate, Comparator.nullsLast(Comparator.naturalOrder()))
            .thenComparingInt((Event e) -> typeRank(e.getType()))
            .thenComparingInt(Event::getSortOrder);

    private final PersonRepository persons;
    private final EventRepository events;
    private final FamilyRepository families;
    private final HistoricalContextService context;

    public LifeJourneyService(PersonRepository persons, EventRepository events, FamilyRepository families,
                              HistoricalContextService context) {
        this.persons = persons;
        this.events = events;
        this.families = families;
        this.context = context;
    }

    public LifeJourneyDto journey(UUID personId) {
        Person person = persons.findById(personId).orElseThrow(() -> new NotFoundException("Person", personId));
        List<Family> asPartner = families.findFamiliesOfPersons(List.of(personId), MemberRole.PARTNER);
        Map<UUID, Family> famById = asPartner.stream().collect(Collectors.toMap(Family::getId, Function.identity(), (a, b) -> a));

        Set<UUID> partnerIds = new LinkedHashSet<>();
        asPartner.forEach(f -> f.partners().forEach(m -> partnerIds.add(m.getPersonId())));
        partnerIds.remove(personId);
        Map<UUID, Person> partners = persons.findAllById(partnerIds).stream().collect(Collectors.toMap(Person::getId, Function.identity()));

        List<Event> relevant = new ArrayList<>();
        for (Event e : events.findByPersonIdOrderBySortOrderAsc(personId)) {
            if (relevant(e)) {
                relevant.add(e);
            }
        }
        if (!famById.isEmpty()) {
            for (Event e : events.findByFamilyIds(famById.keySet())) {
                if (relevant(e)) {
                    relevant.add(e);
                }
            }
        }
        relevant.sort(CHRONOLOGICAL);

        Set<UUID> placeIds = relevant.stream().map(Event::getPlaceId).filter(Objects::nonNull).collect(Collectors.toSet());
        var session = context.open(placeIds);
        Map<EventType, Set<String>> signatures = new HashMap<>();
        for (Event e : relevant) {
            if (SINGLE.contains(e.getType()) && e.getPersonId() != null) {
                signatures.computeIfAbsent(e.getType(), k -> new LinkedHashSet<>()).add(signature(e));
            }
        }

        List<StationDto> stations = new ArrayList<>();
        int withCoords = 0;
        int withoutCoords = 0;
        int withoutPlace = 0;
        int n = 1;
        for (Event e : relevant) {
            var place = session.info(e.getPlaceId(), e.getPlaceOriginal(), e.getDateEarliest(), e.getDateLatest());
            boolean coords = place != null && place.hasCoordinates();
            if (coords) {
                withCoords++;
            } else if (e.getPlaceId() != null || hasText(e.getPlaceOriginal())) {
                withoutCoords++;
            } else {
                withoutPlace++;
            }
            String partner = null;
            if (e.getFamilyId() != null && famById.containsKey(e.getFamilyId())) {
                partner = famById.get(e.getFamilyId()).partners().stream().map(FamilyMember::getPersonId)
                        .filter(id -> !id.equals(personId)).map(partners::get).filter(Objects::nonNull)
                        .map(Person::getDisplayName).collect(Collectors.joining(" & "));
                partner = partner.isBlank() ? null : partner;
            }
            String conflict = SINGLE.contains(e.getType()) && e.getPersonId() != null && signatures.get(e.getType()).size() > 1
                    ? "Widersprüchliche Angaben: Es gibt mehrere „" + e.getType().label() + "“-Einträge mit unterschiedlichem Datum oder Ort."
                    : null;
            LocalDate sd = sortDate(e);
            boolean dateKnown = sd != null;
            stations.add(new StationDto(n++, e.getId(), e.getFamilyId(), e.getType(), e.getType().label(), label(e),
                    e.getDateOriginal(), e.getDateQualifier(), e.getDateEarliest(), e.getDateLatest(), dateKnown,
                    dateKnown && approximate(e.getDateQualifier()), sd == null ? null : sd.getYear(), partner,
                    e.getPlaceOriginal(), place, coords, conflict));
        }
        return new LifeJourneyDto(personId, person.getDisplayName(), stations, withCoords, withoutCoords, withoutPlace);
    }

    private static boolean relevant(Event e) {
        return e.getPlaceId() != null || hasText(e.getPlaceOriginal()) || (!e.getType().isAttribute() && CORE.contains(e.getType()));
    }

    private static boolean hasText(String s) {
        return s != null && !s.isBlank();
    }

    private static boolean approximate(DateQualifier q) {
        return q != null && q != DateQualifier.EXACT;
    }

    private static String signature(Event e) {
        return e.getPlaceId() + "|" + (e.getPlaceOriginal() == null ? "" : e.getPlaceOriginal().strip().toLowerCase())
                + "|" + (e.getDateOriginal() == null ? "" : e.getDateOriginal().strip().toLowerCase());
    }

    private static String label(Event e) {
        String base = e.getType().label();
        if (hasText(e.getCustomType())) {
            base = base + " (" + e.getCustomType() + ")";
        }
        return e.getType().isAttribute() && hasText(e.getDescription()) ? base + ": " + e.getDescription().strip() : base;
    }

    static LocalDate sortDate(Event e) {
        return e.getDateEarliest() != null ? e.getDateEarliest() : e.getDateLatest();
    }

    /** Lebenslauf-Reihenfolge innerhalb eines Tages bzw. bei fehlendem Datum. */
    private static int typeRank(EventType t) {
        return switch (t) {
            case BIRT -> 0;
            case CHR, BAPM, CHRA -> 1;
            case DEAT -> 8;
            case CREM -> 9;
            case BURI -> 10;
            default -> 5;
        };
    }
}
