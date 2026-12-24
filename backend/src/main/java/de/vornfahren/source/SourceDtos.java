package de.vornfahren.source;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.UUID;

public final class SourceDtos {
    private SourceDtos() {
    }

    public record SourceInput(
            UUID treeId,
            @NotBlank(message = "Bitte einen Titel angeben") @Size(max = 500) String title,
            @Size(max = 300) String author,
            @Size(max = 500) String publication,
            @Size(max = 300) String repository,
            @Size(max = 1000) String url,
            String notes) {
    }

    public record SourceDto(UUID id, UUID treeId, String title, String author, String publication, String repository,
                            String url, String notes, long citationCount) {
    }

    /** Zitat an genau einem Ziel (person, family oder event). */
    public record CitationInput(
            @NotNull(message = "Quelle fehlt") UUID sourceId,
            UUID personId,
            UUID familyId,
            UUID eventId,
            @Size(max = 500) String page,
            @jakarta.validation.constraints.Min(0) @jakarta.validation.constraints.Max(3) Short quality,
            String dataText,
            String notes) {
    }

    public record CitationDto(UUID id, UUID sourceId, String sourceTitle, UUID personId, UUID familyId, UUID eventId,
                              String page, Short quality, String dataText, String notes,
                              java.util.List<de.vornfahren.media.MediaDtos.MediaDto> media) {
    }
}
