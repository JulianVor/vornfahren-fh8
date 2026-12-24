package de.vornfahren.source;

import de.vornfahren.common.web.PageDto;
import de.vornfahren.source.SourceDtos.CitationDto;
import de.vornfahren.source.SourceDtos.CitationInput;
import de.vornfahren.source.SourceDtos.SourceDto;
import de.vornfahren.source.SourceDtos.SourceInput;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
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
@RequestMapping("/api")
public class SourceTestEndpoints {

    private final SourceService service;

    public SourceTestEndpoints(SourceService service) {
        this.service = service;
    }

    @PostMapping("/sources")
    @ResponseStatus(HttpStatus.CREATED)
    public SourceDto create(@Valid @RequestBody SourceInput in) {
        return service.create(in);
    }

    @PutMapping("/sources/{id}")
    public SourceDto update(@PathVariable UUID id, @Valid @RequestBody SourceInput in) {
        return service.update(id, in);
    }

    @DeleteMapping("/sources/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable UUID id) {
        service.delete(id);
    }

    @PostMapping("/citations")
    @ResponseStatus(HttpStatus.CREATED)
    public CitationDto addCitation(@Valid @RequestBody CitationInput in) {
        return service.addCitation(in);
    }

    @DeleteMapping("/citations/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteCitation(@PathVariable UUID id) {
        service.deleteCitation(id);
    }
}
