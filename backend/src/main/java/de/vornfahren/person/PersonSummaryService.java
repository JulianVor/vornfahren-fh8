package de.vornfahren.person;

import de.vornfahren.event.Event;
import de.vornfahren.event.EventRepository;
import de.vornfahren.event.EventType;
import de.vornfahren.place.PlaceContextService;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Pflegt die abgeleitete Lese-Zusammenfassung einer Person (Anzeigename, Geburt/Tod fuer Liste, Suche, Sortierung).
 * Quelle der Wahrheit bleiben PersonName und Event.
 */
@Service
@Transactional
public class PersonSummaryService {

    private final PersonRepository persons;
    private final EventRepository events;
    private final PlaceContextService places;

    public PersonSummaryService(PersonRepository persons, EventRepository events, PlaceContextService places) {
        this.persons = persons;
        this.events = events;
        this.places = places;
    }

    public void refresh(UUID personId) {
        persons.findById(personId).ifPresent(this::refresh);
    }

    public void refresh(Person p) {
        PersonName name = p.primaryName();
        p.setDisplayName(name == null || name.fullName().isBlank() ? "Unbekannt" : name.fullName());
        p.setSortSurname(name == null || name.getSurname() == null ? "" : name.getSurname().strip());
        p.setSortGiven(name == null || name.getGiven() == null ? "" : name.getGiven().strip());

        List<Event> lifeEvents = p.getId() == null ? List.of()
                : events.findByPersonIdsAndTypes(List.of(p.getId()), List.of(EventType.BIRT, EventType.DEAT));
        Event birth = lifeEvents.stream().filter(e -> e.getType() == EventType.BIRT).findFirst().orElse(null);
        Event death = lifeEvents.stream().filter(e -> e.getType() == EventType.DEAT).findFirst().orElse(null);

        p.setBirthOriginal(birth == null ? null : birth.getDateOriginal());
        p.setBirthYearFrom(birth == null ? null : yearFrom(birth));
        p.setBirthYearTo(birth == null ? null : yearTo(birth));
        p.setBirthPlace(birth == null ? null : placeText(birth));
        p.setDeathOriginal(death == null ? null : death.getDateOriginal());
        p.setDeathYearFrom(death == null ? null : yearFrom(death));
        p.setDeathYearTo(death == null ? null : yearTo(death));
        p.setDeathPlace(death == null ? null : placeText(death));
        persons.save(p);
    }

    private static Integer yearFrom(Event e) {
        if (e.getDateEarliest() != null) {
            return e.getDateEarliest().getYear();
        }
        return e.getDateLatest() == null ? null : e.getDateLatest().getYear();
    }

    private static Integer yearTo(Event e) {
        if (e.getDateLatest() != null) {
            return e.getDateLatest().getYear();
        }
        return e.getDateEarliest() == null ? null : e.getDateEarliest().getYear();
    }

    private String placeText(Event e) {
        if (e.getPlaceOriginal() != null) {
            return e.getPlaceOriginal();
        }
        return e.getPlaceId() == null ? null : places.context(e.getPlaceId(), null, null).modernName();
    }
}
