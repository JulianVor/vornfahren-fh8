package de.vornfahren.event;

import de.vornfahren.common.date.DateCalendar;
import de.vornfahren.common.date.DateQualifier;
import de.vornfahren.place.resolve.PlaceContext;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public final class EventDtos {
    private EventDtos() {
    }

    /**
     * Eingabe eines Ereignisses. date ist ein freier Datumstext (z. B. "um 1854"); placeText der frei
     * eingegebene Ort (bleibt als Originaltext erhalten); placeId die bestaetigte Ortsverknuepfung.
     */
    public record EventInput(
            UUID id,
            @NotNull(message = "Bitte einen Ereignistyp wählen") EventType type,
            @Size(max = 200) String customType,
            @Size(max = 200) String date,
            UUID placeId,
            @Size(max = 1000) String placeText,
            String description,
            String notes) {
    }

    public record DateDto(String original, DateQualifier qualifier, DateCalendar calendar, LocalDate earliest,
                          LocalDate latest, boolean parsed, String gedcom) {
    }

    /** Ortsangabe eines Ereignisses mit beiden Anzeigearten (historisch zum Ereignisdatum / heute). */
    public record PlaceRefDto(UUID placeId, String original, String historicalLabel, String modernLabel,
                              PlaceContext.Certainty certainty, boolean hasHistoricalData, List<String> notes) {
    }

    public record EventDto(UUID id, UUID personId, UUID familyId, EventType type, String typeLabel, boolean attribute,
                           String customType, DateDto date, PlaceRefDto place, String description, String notes,
                           int sortOrder) {
    }
}
