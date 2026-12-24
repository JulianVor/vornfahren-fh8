package de.vornfahren.gedcom;

import de.vornfahren.common.web.PageDto;
import de.vornfahren.gedcom.GedcomDtos.ConfirmRequest;
import de.vornfahren.gedcom.GedcomDtos.ImportDto;
import de.vornfahren.gedcom.GedcomDtos.PreviewDto;
import de.vornfahren.gedcom.GedcomDtos.WarningDto;
import io.swagger.v3.oas.annotations.Operation;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

/** Nur für Tests: GEDCOM-Import und -Export gibt es im Programm nicht mehr. */
@RestController
@RequestMapping("/api/gedcom")
public class GedcomTestEndpoints {

    private final GedcomImportService importService;
    private final GedcomExportService exportService;

    public GedcomTestEndpoints(GedcomImportService importService, GedcomExportService exportService) {
        this.importService = importService;
        this.exportService = exportService;
    }

    @de.vornfahren.account.SelfScoped
    @PostMapping(value = "/imports", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "GEDCOM-Datei hochladen und analysieren",
            description = "Es werden noch keine Daten übernommen. Entweder treeId (vorhandener Stammbaum) oder newTreeName (neuer Stammbaum) angeben.")
    public ImportDto upload(@RequestParam("file") MultipartFile file, @RequestParam(required = false) UUID treeId,
                            @RequestParam(required = false) String newTreeName) {
        return importService.upload(treeId, newTreeName, file);
    }

    @GetMapping("/imports")
    public List<ImportDto> list(@RequestParam UUID treeId) {
        return importService.list(treeId);
    }

    @GetMapping("/imports/{id}")
    public ImportDto get(@PathVariable UUID id) {
        return importService.get(id);
    }

    @GetMapping("/imports/{id}/preview")
    @Operation(summary = "Vorschau: Zählungen, Beispielpersonen, Warnungen, Duplikat-Hinweise")
    public PreviewDto preview(@PathVariable UUID id) {
        return importService.preview(id);
    }

    @GetMapping("/imports/{id}/warnings")
    public PageDto<WarningDto> warnings(@PathVariable UUID id, @RequestParam(required = false) ImportWarning.Severity severity,
                                        @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "100") int size) {
        return importService.warnings(id, severity, page, size);
    }

    @PostMapping("/imports/{id}/confirm")
    @Operation(summary = "Import bestätigen und Daten übernehmen",
            description = "Bei wiederholten Importen oder wahrscheinlichen Duplikaten ist acknowledgeDuplicates=true nötig. Es wird nie automatisch zusammengeführt.")
    public ImportDto confirm(@PathVariable UUID id, @RequestBody(required = false) ConfirmRequest request) {
        return importService.confirm(id, request != null && request.acknowledgeDuplicates());
    }

    @DeleteMapping("/imports/{id}")
    @Operation(summary = "Import verwerfen (nur vor der Bestätigung)")
    public ImportDto cancel(@PathVariable UUID id) {
        return importService.cancel(id);
    }

    @GetMapping("/exports/{treeId}")
    @Operation(summary = "Stammbaum als GEDCOM 5.5.1 (UTF-8) exportieren")
    public ResponseEntity<StreamingResponseBody> export(@PathVariable UUID treeId) {
        String name = exportService.fileName(treeId);
        StreamingResponseBody body = out -> exportService.export(treeId, out);
        return ResponseEntity.ok()
                .contentType(new MediaType("text", "vnd.familysearch.gedcom", StandardCharsets.UTF_8))
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(name, StandardCharsets.UTF_8).build().toString())
                .body(body);
    }
}
