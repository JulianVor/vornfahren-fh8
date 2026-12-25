package de.vornfahren.person;

import de.vornfahren.event.EventDtos.EventDto;
import de.vornfahren.family.FamilyDtos.RelativesDto;
import de.vornfahren.media.MediaDtos.MediaDto;
import de.vornfahren.source.SourceDtos.CitationDto;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public final class PersonDtos {
    private PersonDtos() {
    }

    public record NameInput(
            UUID id,
            NameType type,
            @Size(max = 300, message = "Vorname ist zu lang") String given,
            @Size(max = 300, message = "Nachname ist zu lang") String surname,
            @Size(max = 100) String prefix,
            @Size(max = 100) String suffix,
            @Size(max = 200) String nickname,
            String note,
            Boolean primary) {
    }

    /** Kurzform fuer Geburt/Tod bei der schnellen Erfassung. Leere Angaben loeschen das Ereignis. */
    public record LifeEventInput(@Size(max = 200) String date, UUID placeId, @Size(max = 1000) String placeText) {
        public boolean isEmpty() {
            return (date == null || date.isBlank()) && placeId == null && (placeText == null || placeText.isBlank());
        }
    }

    /** treeId nur beim Anlegen noetig. Es gibt bewusst keine Pflichtfelder ausser dem Stammbaum. */
    public record PersonInput(
            UUID treeId,
            Sex sex,
            String notes,
            @Valid List<NameInput> names,
            @Valid LifeEventInput birth,
            @Valid LifeEventInput death,
            Long version) {
    }

    public record NameDto(UUID id, NameType type, String typeLabel, String given, String surname, String prefix,
                          String suffix, String nickname, String originalText, boolean primary, String note) {
    }

    public record PersonSummaryDto(UUID id, UUID treeId, String displayName, Sex sex, String birthDate, Integer birthYear,
                                   String birthPlace, String deathDate, Integer deathYear, String deathPlace) {
    }

    public record TimelineItemDto(String kind, String label, String dateOriginal, LocalDate sortDate, UUID relatedPersonId,
                                  EventDto event) {
    }

    public record PersonDetailDto(PersonSummaryDto summary, String notes, Long version, List<NameDto> names,
                                  List<EventDto> events, RelativesDto relatives, List<TimelineItemDto> timeline,
                                  List<CitationDto> citations, List<MediaDto> media, List<PersonFileDto> files) {
    }

    /** @param contexts woran die Datei hängt, z. B. „Geburt 1901 · Kirchenbuch“; leer: an der Person selbst */
    public record PersonFileDto(MediaDto media, List<String> contexts) {
    }

    public record PersonSearchCriteria(UUID treeId, String q, String given, String surname, Integer birthYearFrom,
                                       Integer birthYearTo, Integer deathYearFrom, Integer deathYearTo, String birthPlace,
                                       String deathPlace, Sex sex) {
    }
}
