package de.vornfahren.person;

import de.vornfahren.common.web.PageDto;
import de.vornfahren.person.PersonDtos.PersonDetailDto;
import de.vornfahren.person.PersonDtos.PersonInput;
import de.vornfahren.person.PersonDtos.PersonSearchCriteria;
import de.vornfahren.person.PersonDtos.PersonSummaryDto;
import io.swagger.v3.oas.annotations.Operation;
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
@RequestMapping("/api/persons")
public class PersonTestEndpoints {

    private final PersonService service;

    public PersonTestEndpoints(PersonService service) {
        this.service = service;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public PersonDetailDto create(@Valid @RequestBody PersonInput in) {
        return service.create(in);
    }

    @PutMapping("/{id}")
    public PersonDetailDto update(@PathVariable UUID id, @Valid @RequestBody PersonInput in) {
        return service.update(id, in);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable UUID id) {
        service.delete(id);
    }
}
