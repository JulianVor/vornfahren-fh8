package de.vornfahren.media;

import java.util.UUID;

public final class MediaDtos {
    private MediaDtos() {
    }

    /** hasFile=false: Eintrag stammt aus dem GEDCOM, die Datei wurde noch nicht hochgeladen. */
    public record MediaDto(UUID id, String title, String contentType, Long fileSize, boolean hasFile,
                           String originalFileRef, boolean primary, boolean image, String url, String thumbnailUrl) {
    }
}
