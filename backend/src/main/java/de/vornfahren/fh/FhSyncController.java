package de.vornfahren.fh;

import de.vornfahren.account.LocalOnly;
import de.vornfahren.account.SelfScoped;
import de.vornfahren.common.web.BusinessRuleException;
import de.vornfahren.common.web.ForbiddenException;
import io.swagger.v3.oas.annotations.Operation;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Synchronisieren mit Family Historian: das Plugin mit seinem Schluessel (auch von einem anderen Rechner), die
 * Oberflaeche nur auf dem Rechner, auf dem die Projektdatei liegt.
 */
@RestController
@RequestMapping("/api/fh")
public class FhSyncController {

    public record FileRequest(String path) {
    }

    private final FhSyncService service;

    public FhSyncController(FhSyncService service) {
        this.service = service;
    }

    @GetMapping("/mirrors")
    @Operation(summary = "Gespiegelte Family-Historian-Projekte, zuletzt synchronisiertes zuerst")
    public List<FhSyncService.Mirror> mirrors() {
        return service.mirrors();
    }

    @SelfScoped
    @PostMapping(value = "/sync", consumes = {MediaType.APPLICATION_OCTET_STREAM_VALUE, MediaType.TEXT_PLAIN_VALUE})
    @Operation(summary = "Vom Plugin, mit seinem Schlüssel: Inhalt der Projektdatei senden",
            description = "path = Pfad der Datei im FH-Projekt. Das Plugin sendet den Inhalt als Base64.")
    public FhSyncService.SyncResult fromPlugin(@RequestParam String path,
                                               @RequestHeader(name = "Content-Transfer-Encoding", required = false) String encoding,
                                               @RequestBody byte[] content) {
        return service.sync(path, "base64".equalsIgnoreCase(encoding) ? fromBase64(content) : content, Instant.now());
    }

    @LocalOnly
    @SelfScoped
    @PostMapping(value = "/sync-file", consumes = MediaType.APPLICATION_JSON_VALUE)
    @Operation(summary = "Aus der Oberfläche: die Projektdatei selbst lesen (gespeicherter Stand)")
    public FhSyncService.SyncResult fromFile(@RequestBody FileRequest request) {
        return service.syncFile(request.path());
    }

    /**
     * Die Meldung zusaetzlich im Kopf, nur aus ASCII-Zeichen: So kommen Umlaute in Family Historian richtig an,
     * gleichgueltig wie dort Antworttexte umgewandelt werden.
     */
    @ExceptionHandler({BusinessRuleException.class, ForbiddenException.class})
    public ResponseEntity<ProblemDetail> refused(RuntimeException e) {
        boolean forbidden = e instanceof ForbiddenException;
        HttpStatus status = forbidden ? HttpStatus.FORBIDDEN : HttpStatus.UNPROCESSABLE_ENTITY;
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, e.getMessage());
        problem.setTitle(forbidden ? "Nicht erlaubt" : "Regel verletzt");
        return ResponseEntity.status(status)
                .header("X-Vornfahren-Message", URLEncoder.encode(e.getMessage(), StandardCharsets.UTF_8).replace("+", "%20"))
                .body(problem);
    }

    private static byte[] fromBase64(byte[] content) {
        try {
            return Base64.getMimeDecoder().decode(content);
        } catch (IllegalArgumentException e) {
            throw new BusinessRuleException("Die Daten sind unvollständig angekommen. Bitte erneut synchronisieren.");
        }
    }
}
