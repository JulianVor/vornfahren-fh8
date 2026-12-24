package de.vornfahren.source;

import de.vornfahren.common.web.PageDto;
import de.vornfahren.source.SourceDtos.CitationDto;
import de.vornfahren.source.SourceDtos.SourceDto;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
@Tag(name = "Quellen")
public class SourceController {

    private final SourceService service;

    public SourceController(SourceService service) {
        this.service = service;
    }

    @GetMapping("/sources")
    public PageDto<SourceDto> search(@RequestParam UUID treeId, @RequestParam(required = false) String q,
                                     @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "25") int size) {
        return service.search(treeId, q, page, size);
    }

    @GetMapping("/sources/{id}")
    public SourceDto get(@PathVariable UUID id) {
        return service.get(id);
    }

    @GetMapping("/sources/{id}/citations")
    public List<CitationDto> citations(@PathVariable UUID id) {
        return service.forSource(id);
    }
}
