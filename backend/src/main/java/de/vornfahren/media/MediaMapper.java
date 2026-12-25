package de.vornfahren.media;

import de.vornfahren.media.MediaDtos.MediaDto;

public final class MediaMapper {
    private MediaMapper() {
    }

    public static MediaDto toDto(Media m, boolean primary) {
        // DjVu heißt zwar image/…, kann aber kein Browser zeigen
        boolean image = m.getContentType() != null && m.getContentType().startsWith("image/") && !m.getContentType().contains("djvu");
        // die Prüfsumme in der Adresse: so darf der Browser die Vorschau lange behalten und merkt trotzdem eine neue Datei
        String thumbnail = m.hasFile() && Thumbnails.readable(m.getContentType()) ? "/api/media/" + m.getId() + "/thumbnail"
                + (m.getSha256() == null ? "" : "?v=" + m.getSha256().substring(0, 12)) : null;
        return new MediaDto(m.getId(), m.getTitle(), m.getContentType(), m.getFileSize(), m.hasFile(), m.getOriginalFileRef(),
                primary, image, m.hasFile() ? "/api/media/" + m.getId() + "/file" : null, thumbnail);
    }
}
