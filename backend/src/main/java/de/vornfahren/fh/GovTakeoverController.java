package de.vornfahren.fh;

import io.swagger.v3.oas.annotations.Operation;
import java.util.UUID;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Einmalige Uebernahme der GOV-Zuordnungen aus der bisherigen Anwendung. */
@RestController
@RequestMapping("/api/fh/gov-takeover")
@de.vornfahren.account.LocalOnly
@de.vornfahren.account.OwnerOnly
public class GovTakeoverController {

    public record TreeRequest(UUID treeId) {
    }

    private final GovTakeoverService service;

    public GovTakeoverController(GovTakeoverService service) {
        this.service = service;
    }

    @GetMapping
    @Operation(summary = "Was eine Übernahme brächte (liest nur)")
    public GovTakeoverService.Preview preview(@RequestParam UUID treeId) {
        return service.preview(treeId);
    }

    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    @Operation(summary = "GOV-Zuordnungen aus der bisherigen Anwendung übernehmen")
    public GovTakeoverService.Result takeOver(@RequestBody TreeRequest request) {
        return service.takeOver(request.treeId());
    }
}
