package de.vornfahren.fh;

import de.vornfahren.account.Access;
import de.vornfahren.account.SelfScoped;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Bilder und Dokumente vom Plugin: nachfragen, was fehlt, und Datei für Datei senden. */
@RestController
@RequestMapping("/api/fh/files")
public class FhFileController extends PluginEndpoints {

    private final FhFileService files;
    private final FhSyncService sync;
    private final SyncProgress progress;
    private final Access access;

    public FhFileController(FhFileService files, FhSyncService sync, SyncProgress progress, Access access) {
        this.files = files;
        this.sync = sync;
        this.progress = progress;
        this.access = access;
    }

    /**
     * Als reiner Text, damit das Plugin ihn ohne Umwege liest: erste Zeile "frei TAB größteDatei", danach je verknüpfter
     * Datei "Größe TAB Änderungsstand TAB Pfad" (Pfad prozent-kodiert).
     */
    @SelfScoped
    @GetMapping(produces = "text/plain;charset=UTF-8")
    @Operation(summary = "Vom Plugin, mit seinem Schlüssel: Was verknüpft das Projekt, und was davon liegt schon hier?",
            description = "project = Pfad der Projektdatei. Größe -1: fehlt, -2: Dateityp wird nicht angenommen.")
    public String list(@RequestParam String project) {
        FhFileService.Listing listing = files.list(sync.treeOf(project));
        StringBuilder text = new StringBuilder().append(listing.free()).append('\t').append(listing.maxFile()).append('\n');
        listing.files().forEach(f -> text.append(f.size()).append('\t').append(f.modified()).append('\t')
                .append(ascii(f.path())).append('\n'));
        return text.toString();
    }

    @SelfScoped
    @PutMapping
    @Operation(summary = "Vom Plugin, mit seinem Schlüssel: eine verknüpfte Datei senden (Inhalt unverändert)",
            description = "file = Pfad wie in der Liste; modified = Änderungsstand, den die Liste später wieder nennt.")
    public ResponseEntity<Void> upload(@RequestParam String project, @RequestParam String file, @RequestParam long modified,
                                       HttpServletRequest request) throws IOException {
        long expected = request.getContentLengthLong();
        try (SyncProgress.Run run = progress.start(access.currentAccountId())) {
            files.store(sync.treeOf(project), file, modified, expected, request.getInputStream(),
                    received -> run.upload(received, expected));
        }
        return ResponseEntity.noContent().build();
    }
}
