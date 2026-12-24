package de.vornfahren.place;

import de.vornfahren.place.PlaceEnums.AffiliationKind;
import de.vornfahren.place.PlaceEnums.Confidence;
import de.vornfahren.place.PlaceEnums.HistoryEventType;
import de.vornfahren.place.PlaceEnums.Origin;
import de.vornfahren.place.PlaceEnums.PlaceNameType;
import de.vornfahren.place.PlaceEnums.SourceTarget;
import de.vornfahren.place.PlaceEnums.Validity;
import de.vornfahren.place.resolve.PlaceContext;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/** DTOs der Ortsverwaltung (keine JPA-Entitaeten in der REST-Schnittstelle). */
public final class PlaceDtos {
    private PlaceDtos() {
    }

    public record PlaceCreate(
            @NotNull(message = "Stammbaum fehlt") UUID treeId,
            @NotBlank(message = "Bitte einen Ortsnamen angeben") @Size(max = 300) String name,
            @Size(max = 10) String language,
            @Size(max = 30) String typeCode,
            BigDecimal latitude,
            BigDecimal longitude,
            String notes) {
    }

    public record PlaceUpdate(@Size(max = 30) String typeCode, BigDecimal latitude, BigDecimal longitude, String notes) {
    }

    /** from/to: Datumstexte, z. B. "1814", "1937-04-01", "um 1800". Leer = offen. */
    public record NameInput(
            @NotBlank(message = "Bitte einen Namen angeben") @Size(max = 300) String name,
            @Size(max = 10) String language,
            PlaceNameType type,
            String from,
            String to,
            Validity validity,
            Confidence confidence,
            String note) {
    }

    public record AffiliationInput(
            @NotNull(message = "Übergeordneter Ort fehlt") UUID parentPlaceId,
            AffiliationKind kind,
            String from,
            String to,
            Validity validity,
            Confidence confidence,
            String note) {
    }

    public record HistoryInput(
            @NotNull(message = "Ereignistyp fehlt") HistoryEventType eventType,
            String date,
            String description,
            UUID relatedPlaceId) {
    }

    public record ExternalIdInput(
            @NotBlank @Size(max = 30) String system,
            @NotBlank @Size(max = 100) String identifier,
            @Size(max = 500) String uri) {
    }

    public record PlaceSourceInput(
            SourceTarget targetType,
            UUID targetId,
            UUID sourceId,
            @Size(max = 1000) String reference,
            @Size(max = 1000) String url,
            String attribution) {
    }

    public record PeriodDto(String from, String to) {
    }

    public record NameDto(UUID id, String name, String language, PlaceNameType type, Validity validity,
                          PeriodDto period, Origin origin, Confidence confidence, String note) {
    }

    public record AffiliationDto(UUID id, UUID parentPlaceId, String parentName, AffiliationKind kind,
                                 String kindLabel, Validity validity, PeriodDto period, Origin origin,
                                 Confidence confidence, String note) {
    }

    public record HistoryDto(UUID id, HistoryEventType eventType, String eventLabel, String date,
                             String description, UUID relatedPlaceId, String relatedPlaceName, Origin origin) {
    }

    public record ExternalIdDto(UUID id, String system, String identifier, String uri) {
    }

    public record PlaceSourceDto(UUID id, SourceTarget targetType, UUID targetId, UUID sourceId,
                                 String reference, String url, String attribution) {
    }

    public record PlaceDto(UUID id, UUID treeId, String typeCode, String typeLabel, BigDecimal latitude,
                           BigDecimal longitude, String notes, Origin origin, String modernLabel,
                           List<NameDto> names, List<AffiliationDto> affiliations, List<HistoryDto> history,
                           List<ExternalIdDto> externalIds, List<PlaceSourceDto> sources) {
    }

    public record PlaceListItem(UUID id, String typeCode, String typeLabel, String modernLabel, Origin origin,
                                int nameCount, boolean hasHistoricalData) {
    }

    public record PlaceTypeDto(String code, String label, int rank) {
    }

    /** Ortsvorschlag zu einer Eingabe (lokal oder aus GOV). */
    public record PlaceCandidateDto(
            String source,
            UUID placeId,
            String govId,
            String name,
            String matchedName,
            String typeCode,
            String typeLabel,
            String historicalLabel,
            String modernLabel,
            PlaceContext.Certainty certainty,
            boolean hasHistoricalData,
            boolean imported,
            List<String> notes) {
    }

    public record PlaceSearchResponse(List<PlaceCandidateDto> candidates, boolean govEnabled, boolean govAvailable,
                                      String govMessage, String attribution) {
    }

    public record ContextLinkDto(String placeId, String name, String typeCode, AffiliationKind kind,
                                 PlaceContext.Evidence evidence, Confidence confidence) {
    }

    public record HistoricalContextDto(
            UUID placeId,
            String requestedDate,
            String historicalName,
            PlaceContext.Evidence nameEvidence,
            String historicalLabel,
            List<ContextLinkDto> historicalChain,
            String modernName,
            String modernLabel,
            boolean hasHistoricalData,
            PlaceContext.Certainty certainty,
            List<PlaceContext.Conflict> conflicts,
            List<String> notes) {
    }
}
