package de.vornfahren.person;

import de.vornfahren.common.web.PageDto;
import de.vornfahren.person.PersonDtos.PersonDetailDto;
import de.vornfahren.person.PersonDtos.PersonSearchCriteria;
import de.vornfahren.person.PersonDtos.PersonSummaryDto;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/persons")
@Tag(name = "Personen")
public class PersonController {

    private final PersonService service;

    public PersonController(PersonService service) {
        this.service = service;
    }

    @GetMapping
    @Operation(summary = "Personen suchen (serverseitige Pagination)",
            description = "q durchsucht alle Namen (Vorname, Nachname, Rufname, Namensvarianten); die Jahresfilter prüfen Überschneidung mit unscharfen Datumsangaben. "
                    + "sort: name | birthYear | deathYear | updated; dir: asc | desc.")
    public PageDto<PersonSummaryDto> search(
            @RequestParam UUID treeId,
            @RequestParam(required = false) String q,
            @RequestParam(required = false) String given,
            @RequestParam(required = false) String surname,
            @RequestParam(required = false) Integer birthYearFrom,
            @RequestParam(required = false) Integer birthYearTo,
            @RequestParam(required = false) Integer deathYearFrom,
            @RequestParam(required = false) Integer deathYearTo,
            @RequestParam(required = false) String birthPlace,
            @RequestParam(required = false) String deathPlace,
            @RequestParam(required = false) Sex sex,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "25") int size,
            @RequestParam(defaultValue = "name") String sort,
            @RequestParam(defaultValue = "asc") String dir) {
        var criteria = new PersonSearchCriteria(treeId, q, given, surname, birthYearFrom, birthYearTo, deathYearFrom,
                deathYearTo, birthPlace, deathPlace, sex);
        return service.search(criteria, page, size, sort, "desc".equalsIgnoreCase(dir));
    }

    @GetMapping("/suggest")
    @Operation(summary = "Autovervollständigung für Namen und Geburtsorte (field: given | surname | birthPlace | name)")
    public List<String> suggest(@RequestParam UUID treeId, @RequestParam String field, @RequestParam String q) {
        return service.suggestions(treeId, field, q);
    }

    @GetMapping("/recent")
    public List<PersonSummaryDto> recent(@RequestParam UUID treeId) {
        return service.recent(treeId);
    }

    @GetMapping("/{id}")
    public PersonDetailDto get(@PathVariable UUID id) {
        return service.detail(id);
    }
}
