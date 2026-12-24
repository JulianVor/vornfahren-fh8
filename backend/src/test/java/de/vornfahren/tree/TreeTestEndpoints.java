package de.vornfahren.tree;

import de.vornfahren.tree.TreeDtos.TreeDto;
import de.vornfahren.tree.TreeDtos.TreeGraphDto;
import de.vornfahren.tree.TreeDtos.TreeInput;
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
@RequestMapping("/api/trees")
public class TreeTestEndpoints {

    private final TreeService service;

    public TreeTestEndpoints(TreeService service) {
        this.service = service;
    }

    @de.vornfahren.account.SelfScoped
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public TreeDto create(@Valid @RequestBody TreeInput in) {
        return service.create(in);
    }
}
