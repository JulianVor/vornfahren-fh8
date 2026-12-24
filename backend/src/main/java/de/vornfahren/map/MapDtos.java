package de.vornfahren.map;

import de.vornfahren.common.date.DateQualifier;
import de.vornfahren.event.EventType;
import de.vornfahren.place.PlaceEnums;
import de.vornfahren.place.resolve.PlaceContext;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Datenstrukturen der Kartenfunktionen (Lebensstationen einer Person und Familienlandkarte). */
public final class MapDtos {
    private MapDtos() {
    }

    /**
     * Ort einer Station mit historischer und heutiger Sicht. historicalLabel/historicalName sind nur gesetzt, wenn das
     * Ereignisdatum bekannt ist und belegte (datierte) Angaben vorliegen - nie erfundene.
     */
    public record PlaceInfoDto(UUID placeId, String name, String original, Double latitude, Double longitude,
                               String historicalName, String historicalLabel, String modernLabel,
                               PlaceContext.Evidence nameEvidence, PlaceContext.Certainty certainty, boolean hasHistoricalData,
                               List<String> notes, PlaceEnums.Origin origin, List<String> sources, boolean positionFromGov) {
        public boolean hasCoordinates() {
            return latitude != null && longitude != null;
        }
    }

    /** Eine Lebensstation = ein Ereignis der Person (oder ihrer Familie, z. B. Heirat). */
    public record StationDto(int number, UUID eventId, UUID familyId, EventType eventType, String typeLabel, String label,
                             String dateOriginal, DateQualifier dateQualifier, LocalDate dateEarliest, LocalDate dateLatest,
                             boolean dateKnown, boolean dateApproximate, Integer sortYear, String withPartner,
                             String placeOriginal, PlaceInfoDto place, boolean hasCoordinates, String conflict) {
    }

    public record LifeJourneyDto(UUID personId, String personName, List<StationDto> stations, int withCoordinates,
                                 int withoutCoordinates, int withoutPlace) {
    }

    // ------------------------------------------------------------------ Familienlandkarte

    public record MapEventDto(UUID eventId, EventType type, String typeLabel, String dateOriginal, Integer sortYear,
                              List<UUID> personIds, String personNames, String historicalName, String historicalLabel,
                              PlaceContext.Certainty certainty) {
    }

    public record MapPlaceDto(UUID placeId, String name, double latitude, double longitude, String modernLabel,
                              List<String> historicalLabels, int eventCount, int personCount, List<MapEventDto> events,
                              boolean moreEvents, boolean positionFromGov) {
    }

    public record MapEventsDto(UUID treeId, List<MapPlaceDto> places, int eventCount, int personCount,
                               int withoutCoordinates, boolean truncated) {
    }
}
