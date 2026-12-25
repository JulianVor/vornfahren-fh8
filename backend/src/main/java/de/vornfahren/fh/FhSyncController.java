package de.vornfahren.fh;

import de.vornfahren.account.Access;
import de.vornfahren.account.LocalOnly;
import de.vornfahren.account.SelfScoped;
import de.vornfahren.common.web.BusinessRuleException;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.servlet.http.HttpServletRequest;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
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
public class FhSyncController extends PluginEndpoints {

    public record FileRequest(String path) {
    }

    private final FhSyncService service;
    private final SyncProgress progress;
    private final Access access;

    public FhSyncController(FhSyncService service, SyncProgress progress, Access access) {
        this.service = service;
        this.progress = progress;
        this.access = access;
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
                                               HttpServletRequest request) throws IOException {
        // Selbst lesen statt @RequestBody: so laesst sich melden, wie viel schon angekommen ist
        try (SyncProgress.Run run = progress.start(access.currentAccountId())) {
            byte[] content = read(request, run);
            return service.sync(path, "base64".equalsIgnoreCase(encoding) ? fromBase64(content) : content, Instant.now(),
                    run::imported);
        }
    }

    @SelfScoped
    @GetMapping("/sync/progress")
    @Operation(summary = "Vom Plugin, mit seinem Schlüssel: Wie weit ist das laufende Senden?",
            description = "Ohne laufendes Senden leer (204).")
    public ResponseEntity<SyncProgress.State> syncProgress() {
        return progress.of(access.currentAccountId()).map(ResponseEntity::ok).orElseGet(() -> ResponseEntity.noContent().build());
    }

    private static byte[] read(HttpServletRequest request, SyncProgress.Run run) throws IOException {
        long expected = request.getContentLengthLong();
        InputStream in = request.getInputStream();
        ByteArrayOutputStream content = new ByteArrayOutputStream();
        byte[] chunk = new byte[64 * 1024];
        for (int n = in.read(chunk); n >= 0; n = in.read(chunk)) {
            content.write(chunk, 0, n);
            run.upload(content.size(), expected);
        }
        return content.toByteArray();
    }

    @LocalOnly
    @SelfScoped
    @PostMapping(value = "/sync-file", consumes = MediaType.APPLICATION_JSON_VALUE)
    @Operation(summary = "Aus der Oberfläche: die Projektdatei selbst lesen (gespeicherter Stand)")
    public FhSyncService.SyncResult fromFile(@RequestBody FileRequest request) {
        return service.syncFile(request.path());
    }

    private static byte[] fromBase64(byte[] content) {
        try {
            return Base64.getMimeDecoder().decode(content);
        } catch (IllegalArgumentException e) {
            throw new BusinessRuleException("Die Daten sind unvollständig angekommen. Bitte erneut synchronisieren.");
        }
    }
}
