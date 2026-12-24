package de.vornfahren.media;

import de.vornfahren.media.MediaDtos.MediaDto;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/** Nur für Tests: Schreibzugriffe, die es im Programm nicht mehr gibt (Family Historian hat die Datenhoheit). */
@RestController
@RequestMapping("/api")
public class MediaTestEndpoints {

    private final MediaService service;

    public MediaTestEndpoints(MediaService service) {
        this.service = service;
    }

    @PostMapping(value = "/media", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public MediaDto upload(@RequestParam UUID treeId, @RequestParam("file") MultipartFile file,
                           @RequestParam(required = false) String title, @RequestParam(required = false) UUID personId) {
        return service.upload(treeId, file, title, personId);
    }

    @PutMapping(value = "/media/{id}/file", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public MediaDto attach(@PathVariable UUID id, @RequestParam("file") MultipartFile file) {
        return service.attachFile(id, file);
    }

    @DeleteMapping("/media/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable UUID id) {
        service.delete(id);
    }

    @PostMapping("/persons/{personId}/media/{mediaId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void link(@PathVariable UUID personId, @PathVariable UUID mediaId) {
        service.link(mediaId, personId);
    }

    @DeleteMapping("/persons/{personId}/media/{mediaId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void unlink(@PathVariable UUID personId, @PathVariable UUID mediaId) {
        service.unlink(mediaId, personId);
    }

    @PostMapping("/persons/{personId}/media/{mediaId}/primary")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void primary(@PathVariable UUID personId, @PathVariable UUID mediaId) {
        service.setPrimary(personId, mediaId);
    }
}
