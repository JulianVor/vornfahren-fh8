package de.vornfahren.place;

import de.vornfahren.gov.GovImportService;
import de.vornfahren.place.PlaceDtos.*;
import de.vornfahren.place.resolve.PlaceContext;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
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

/** Nur für Tests: Schreibzugriffe, die es im Programm nicht mehr gibt (Family Historian hat die Datenhoheit). */
@RestController
@RequestMapping("/api/places")
public class PlaceTestEndpoints {

    private final PlaceService service;
    private final GovImportService govImport;

    public PlaceTestEndpoints(PlaceService service, GovImportService govImport) {
        this.service = service;
        this.govImport = govImport;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public PlaceDto create(@Valid @RequestBody PlaceCreate in) {
        return service.create(in);
    }

    public record GovImportRequest(@NotNull UUID treeId, @NotBlank String govId) {
    }

    @PostMapping("/from-gov")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "GOV-Objekt mit historischen Namen und Zugehörigkeiten als lokalen Ort übernehmen")
    public PlaceDto fromGov(@Valid @RequestBody GovImportRequest in) {
        return service.get(govImport.importPlace(in.treeId(), in.govId().strip()));
    }

    @PutMapping("/{id}")
    public PlaceDto update(@PathVariable UUID id, @Valid @RequestBody PlaceUpdate in) {
        return service.update(id, in);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable UUID id) {
        service.delete(id);
    }

    // ---- Namen
    @PostMapping("/{id}/names")
    @ResponseStatus(HttpStatus.CREATED)
    public PlaceDto addName(@PathVariable UUID id, @Valid @RequestBody NameInput in) {
        return service.addName(id, in);
    }

    @PutMapping("/{id}/names/{nameId}")
    public PlaceDto updateName(@PathVariable UUID id, @PathVariable UUID nameId, @Valid @RequestBody NameInput in) {
        return service.updateName(id, nameId, in);
    }

    @DeleteMapping("/{id}/names/{nameId}")
    public PlaceDto deleteName(@PathVariable UUID id, @PathVariable UUID nameId) {
        return service.deleteName(id, nameId);
    }

    // ---- Zugehoerigkeiten
    @PostMapping("/{id}/affiliations")
    @ResponseStatus(HttpStatus.CREATED)
    public PlaceDto addAffiliation(@PathVariable UUID id, @Valid @RequestBody AffiliationInput in) {
        return service.addAffiliation(id, in);
    }

    @PutMapping("/{id}/affiliations/{affId}")
    public PlaceDto updateAffiliation(@PathVariable UUID id, @PathVariable UUID affId, @Valid @RequestBody AffiliationInput in) {
        return service.updateAffiliation(id, affId, in);
    }

    @DeleteMapping("/{id}/affiliations/{affId}")
    public PlaceDto deleteAffiliation(@PathVariable UUID id, @PathVariable UUID affId) {
        return service.deleteAffiliation(id, affId);
    }

    // ---- Ortsgeschichte
    @PostMapping("/{id}/history")
    @ResponseStatus(HttpStatus.CREATED)
    public PlaceDto addHistory(@PathVariable UUID id, @Valid @RequestBody HistoryInput in) {
        return service.addHistory(id, in);
    }

    @PutMapping("/{id}/history/{hid}")
    public PlaceDto updateHistory(@PathVariable UUID id, @PathVariable UUID hid, @Valid @RequestBody HistoryInput in) {
        return service.updateHistory(id, hid, in);
    }

    @DeleteMapping("/{id}/history/{hid}")
    public PlaceDto deleteHistory(@PathVariable UUID id, @PathVariable UUID hid) {
        return service.deleteHistory(id, hid);
    }

    // ---- Kennungen, Belege
    @PostMapping("/{id}/external-ids")
    @ResponseStatus(HttpStatus.CREATED)
    public PlaceDto addExternalId(@PathVariable UUID id, @Valid @RequestBody ExternalIdInput in) {
        return service.addExternalId(id, in);
    }

    @DeleteMapping("/{id}/external-ids/{eid}")
    public PlaceDto deleteExternalId(@PathVariable UUID id, @PathVariable UUID eid) {
        return service.deleteExternalId(id, eid);
    }

    @PostMapping("/{id}/sources")
    @ResponseStatus(HttpStatus.CREATED)
    public PlaceDto addSource(@PathVariable UUID id, @Valid @RequestBody PlaceSourceInput in) {
        return service.addSource(id, in);
    }

    @DeleteMapping("/{id}/sources/{sid}")
    public PlaceDto deleteSource(@PathVariable UUID id, @PathVariable UUID sid) {
        return service.deleteSource(id, sid);
    }
}
