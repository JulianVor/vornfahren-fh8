package de.vornfahren.media;

import de.vornfahren.media.MediaDtos.MediaDto;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
@Tag(name = "Medien", description = "Fotos und Dokumente")
public class MediaController {

    private final MediaService service;

    private final Thumbnails thumbnails;

    public MediaController(MediaService service, Thumbnails thumbnails) {
        this.service = service;
        this.thumbnails = thumbnails;
    }

    @GetMapping(value = "/media/{id}/thumbnail", produces = MediaType.IMAGE_JPEG_VALUE)
    @io.swagger.v3.oas.annotations.Operation(summary = "Verkleinertes Vorschaubild eines Bildes", description = "404, wenn es keine gibt.")
    public ResponseEntity<byte[]> thumbnail(@PathVariable UUID id) {
        return service.thumbnailSource(id).flatMap(s -> thumbnails.of(s.path(), s.sha256()))
                .map(image -> ResponseEntity.ok()
                        .header("X-Content-Type-Options", "nosniff")
                        .cacheControl(CacheControl.maxAge(java.time.Duration.ofDays(365)).cachePrivate())
                        .body(image))
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    public record LinkFolderRequest(@jakarta.validation.constraints.NotNull UUID treeId,
                                    @jakarta.validation.constraints.NotBlank String folder, Boolean copy) {
    }

    @de.vornfahren.account.LocalOnly
    @PostMapping("/media/link-folder")
    @io.swagger.v3.oas.annotations.Operation(summary = "Medien-Einträge ohne Datei einem lokalen Ordner zuordnen (nach Dateiname)",
            description = "folder ist ein Pfad auf dem Rechner, auf dem das Backend läuft. copy=false verknüpft nur (Standard).")
    public MediaService.LinkResult linkFolder(@jakarta.validation.Valid @RequestBody LinkFolderRequest in) {
        return service.linkFolder(in.treeId(), in.folder(), Boolean.TRUE.equals(in.copy()));
    }

    @GetMapping("/media/{id}/file")
    public ResponseEntity<org.springframework.core.io.Resource> download(@PathVariable UUID id) {
        return service.file(id).map(f -> ResponseEntity.ok()
                        .contentType(MediaType.parseMediaType(f.contentType()))
                        .header("X-Content-Type-Options", "nosniff")
                        .header(HttpHeaders.CONTENT_DISPOSITION, (isInline(f.contentType()) ? ContentDisposition.inline() : ContentDisposition.attachment())
                                .filename(safe(f.title())).build().toString())
                        .cacheControl(CacheControl.noCache())
                        .body(f.resource()))
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @GetMapping("/persons/{personId}/media")
    public List<MediaDto> forPerson(@PathVariable UUID personId) {
        return service.forPerson(personId);
    }

    /** Bilder, PDF und Text werden angezeigt, alle anderen Dateitypen (Office, DjVu ...) heruntergeladen. */
    private static boolean isInline(String contentType) {
        return contentType != null && (contentType.startsWith("image/") && !contentType.contains("djvu") && !contentType.contains("svg")
                || contentType.equals("application/pdf") || contentType.equals("text/plain"));
    }

    private static String safe(String s) {
        return s == null ? "datei" : s.replaceAll("[^\\p{L}\\p{N}._ -]", "_");
    }
}
