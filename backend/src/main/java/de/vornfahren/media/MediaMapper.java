package de.vornfahren.media;

import de.vornfahren.media.MediaDtos.MediaDto;

public final class MediaMapper {
    private MediaMapper() {
    }

    public static MediaDto toDto(Media m, boolean primary) {
        boolean image = m.getContentType() != null && m.getContentType().startsWith("image/");
        return new MediaDto(m.getId(), m.getTitle(), m.getContentType(), m.getFileSize(), m.hasFile(), m.getOriginalFileRef(),
                primary, image, m.hasFile() ? "/api/media/" + m.getId() + "/file" : null);
    }
}
