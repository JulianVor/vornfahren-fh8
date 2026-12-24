package de.vornfahren.event;

import de.vornfahren.common.date.GenealogicalDate;
import de.vornfahren.common.web.BusinessRuleException;
import de.vornfahren.common.web.NotFoundException;
import de.vornfahren.event.EventDtos.DateDto;
import de.vornfahren.event.EventDtos.EventDto;
import de.vornfahren.event.EventDtos.EventInput;
import de.vornfahren.event.EventDtos.PlaceRefDto;
import de.vornfahren.family.FamilyRepository;
import de.vornfahren.person.PersonRepository;
import de.vornfahren.person.PersonSummaryService;
import de.vornfahren.place.PlaceContextService;
import de.vornfahren.place.PlaceRepository;
import de.vornfahren.place.resolve.PlaceContext;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
public class EventService {

    private final EventRepository events;
    private final PersonRepository persons;
    private final FamilyRepository families;
    private final PlaceRepository places;
    private final PlaceContextService placeContexts;
    private final PersonSummaryService summaries;

    public EventService(EventRepository events, PersonRepository persons, FamilyRepository families,
                        PlaceRepository places, PlaceContextService placeContexts, PersonSummaryService summaries) {
        this.events = events;
        this.persons = persons;
        this.families = families;
        this.places = places;
        this.placeContexts = placeContexts;
        this.summaries = summaries;
    }

    @Transactional(readOnly = true)
    public List<EventDto> forPerson(UUID personId) {
        return events.findByPersonIdOrderBySortOrderAsc(personId).stream().map(this::toDto).toList();
    }

    @Transactional(readOnly = true)
    public List<EventDto> forFamily(UUID familyId) {
        return events.findByFamilyIdOrderBySortOrderAsc(familyId).stream().map(this::toDto).toList();
    }

    public EventDto createForPerson(UUID personId, EventInput in) {
        var person = persons.findById(personId).orElseThrow(() -> new NotFoundException("Person", personId));
        if (!in.type().forPerson()) {
            throw new BusinessRuleException("Der Ereignistyp „" + in.type().label() + "“ ist für Personen nicht möglich.");
        }
        Event e = new Event();
        e.setTreeId(person.getTreeId());
        e.setPersonId(personId);
        e.setSortOrder(events.findByPersonIdOrderBySortOrderAsc(personId).size());
        apply(e, in);
        e = events.save(e);
        summaries.refresh(personId);
        return toDto(e);
    }

    public EventDto createForFamily(UUID familyId, EventInput in) {
        var family = families.findById(familyId).orElseThrow(() -> new NotFoundException("Familie", familyId));
        if (!in.type().forFamily()) {
            throw new BusinessRuleException("Der Ereignistyp „" + in.type().label() + "“ ist für Familien nicht möglich.");
        }
        Event e = new Event();
        e.setTreeId(family.getTreeId());
        e.setFamilyId(familyId);
        e.setSortOrder(events.findByFamilyIdOrderBySortOrderAsc(familyId).size());
        apply(e, in);
        return toDto(events.save(e));
    }

    public EventDto update(UUID eventId, EventInput in) {
        Event e = events.findById(eventId).orElseThrow(() -> new NotFoundException("Ereignis", eventId));
        if (e.getPersonId() != null && !in.type().forPerson() || e.getFamilyId() != null && !in.type().forFamily()) {
            throw new BusinessRuleException("Der Ereignistyp „" + in.type().label() + "“ ist hier nicht möglich.");
        }
        apply(e, in);
        e = events.save(e);
        if (e.getPersonId() != null) {
            summaries.refresh(e.getPersonId());
        }
        return toDto(e);
    }

    public void delete(UUID eventId) {
        Event e = events.findById(eventId).orElseThrow(() -> new NotFoundException("Ereignis", eventId));
        events.delete(e);
        if (e.getPersonId() != null) {
            events.flush();
            summaries.refresh(e.getPersonId());
        }
    }

    /** Uebernimmt Eingabewerte; das Datum wird geparst (ungueltige Werte -> InvalidDateException, Freitext -> PHRASE). */
    public void apply(Event e, EventInput in) {
        e.setType(in.type());
        e.setCustomType(blankToNull(in.customType()));
        e.applyDate(GenealogicalDate.parse(in.date()));
        if (in.placeId() != null) {
            var place = places.findById(in.placeId()).orElseThrow(() -> new NotFoundException("Ort", in.placeId()));
            if (!place.getTreeId().equals(e.getTreeId())) {
                throw new BusinessRuleException("Der Ort gehört zu einem anderen Stammbaum.");
            }
        }
        e.setPlaceId(in.placeId());
        e.setPlaceOriginal(blankToNull(in.placeText()));
        e.setDescription(blankToNull(in.description()));
        e.setNotes(blankToNull(in.notes()));
    }

    public EventDto toDto(Event e) {
        return new EventDto(e.getId(), e.getPersonId(), e.getFamilyId(), e.getType(), e.getType().label(),
                e.getType().isAttribute(), e.getCustomType(), toDateDto(e), placeRef(e), e.getDescription(), e.getNotes(),
                e.getSortOrder());
    }

    static DateDto toDateDto(Event e) {
        if (e.getDateOriginal() == null) {
            return null;
        }
        GenealogicalDate d = e.date();
        return new DateDto(e.getDateOriginal(), e.getDateQualifier(), e.getDateCalendar(), e.getDateEarliest(),
                e.getDateLatest(), e.isDateParsed(), d == null ? null : d.toGedcom());
    }

    private PlaceRefDto placeRef(Event e) {
        if (e.getPlaceId() == null) {
            return e.getPlaceOriginal() == null ? null
                    : new PlaceRefDto(null, e.getPlaceOriginal(), null, null, PlaceContext.Certainty.UNKNOWN, false, List.of());
        }
        PlaceContext c = placeContexts.context(e.getPlaceId(), e.getDateEarliest(), e.getDateLatest());
        return new PlaceRefDto(e.getPlaceId(), e.getPlaceOriginal(), c.historicalLabel(), c.modernLabel(), c.certainty(),
                c.hasHistoricalData(), c.notes());
    }

    /** Fuer Zeitachsen: nach Datum sortieren (unbekannte Daten ans Ende, stabil). */
    public static Comparator<EventDto> byDate() {
        return Comparator.comparing((EventDto d) -> d.date() == null || d.date().earliest() == null
                        ? (d.date() == null || d.date().latest() == null ? null : d.date().latest()) : d.date().earliest(),
                Comparator.nullsLast(Comparator.naturalOrder()));
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.strip();
    }
}
