package de.vornfahren.account;

import io.swagger.v3.oas.annotations.Operation;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Family-Historian-Plugin verbinden und wieder trennen. Jeder Aufruf betrifft nur das eigene Konto. */
@SelfScoped
@RestController
@RequestMapping("/api/fh")
public class PluginController {

    private final PluginKeyService service;
    private final Access access;

    public PluginController(PluginKeyService service, Access access) {
        this.service = service;
        this.access = access;
    }

    @PostMapping("/connect")
    @Operation(summary = "Vom Plugin, ohne Anmeldung: Verbindung anfragen")
    public PluginKeyService.Started start(@RequestParam(required = false) String name) {
        return service.start(name);
    }

    @PostMapping("/connect/key")
    @Operation(summary = "Vom Plugin, ohne Anmeldung: Schlüssel abholen; 202, solange noch nicht erlaubt")
    public ResponseEntity<Map<String, String>> collect(@RequestHeader("X-Vornfahren-Device") String device) {
        return service.collect(device)
                .map(key -> ResponseEntity.ok(Map.of("key", key)))
                .orElseGet(() -> ResponseEntity.status(HttpStatus.ACCEPTED).body(Map.of("status", "pending")));
    }

    @GetMapping("/plugin")
    @Operation(summary = "Das Family-Historian-Plugin herunterladen")
    public ResponseEntity<Resource> plugin() {
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename("Vornfahren FH synchronisieren.fh_lua", StandardCharsets.UTF_8).build().toString())
                .body(new ClassPathResource("plugin/Vornfahren FH synchronisieren.fh_lua"));
    }

    @GetMapping("/connect/{code}")
    @Operation(summary = "Offene Anfrage zum Code ansehen")
    public PluginKeyService.Request request(@PathVariable String code) {
        return service.request(code);
    }

    @PostMapping("/connect/{code}/approve")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Anfrage erlauben")
    public void approve(@PathVariable String code) {
        service.approve(code, access.currentAccountId());
    }

    @GetMapping("/keys")
    @Operation(summary = "Verbundene Plugins des eigenen Kontos")
    public List<PluginKeyService.Key> keys() {
        return service.keys(access.currentAccountId());
    }

    @DeleteMapping("/keys/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Plugin trennen")
    public void remove(@PathVariable UUID id) {
        service.remove(id, access.currentAccountId());
    }
}
