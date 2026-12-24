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
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/trees")
@Tag(name = "Stammbäume")
public class TreeController {

    private final TreeService service;
    private final TreeGraphService graph;

    public TreeController(TreeService service, TreeGraphService graph) {
        this.service = service;
        this.graph = graph;
    }

    @GetMapping
    public List<TreeDto> list() {
        return service.list();
    }

    @GetMapping("/{id}")
    public TreeDto get(@PathVariable UUID id) {
        return service.get(id);
    }

    @PutMapping("/{id}")
    public TreeDto update(@PathVariable UUID id, @Valid @RequestBody TreeInput in) {
        return service.update(id, in);
    }

    @de.vornfahren.account.MemberAllowed
    @PutMapping("/{id}/root-person")
    @Operation(summary = "Wurzelperson festlegen oder entfernen")
    public TreeDto rootPerson(@PathVariable UUID id, @RequestBody de.vornfahren.tree.TreeDtos.RootPersonInput in) {
        return service.setRootPerson(id, in.personId());
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable UUID id) {
        service.delete(id);
    }

    @GetMapping("/{id}/ancestors")
    @Operation(summary = "Vorfahren einer Person (generationsweise)",
            description = "Liefert nur die benötigten Personen und Familien. hasMoreAncestors markiert Personen an der Ladegrenze.")
    public TreeGraphDto ancestors(@PathVariable UUID id, @RequestParam UUID personId,
                                  @RequestParam(defaultValue = "4") int generations) {
        return graph.ancestors(id, personId, generations);
    }

    @GetMapping("/{id}/descendants")
    @Operation(summary = "Nachkommen einer Person samt Partnern (generationsweise)")
    public TreeGraphDto descendants(@PathVariable UUID id, @RequestParam UUID personId,
                                    @RequestParam(defaultValue = "3") int generations) {
        return graph.descendants(id, personId, generations);
    }

    @GetMapping("/{id}/selection")
    @Operation(summary = "Ausgewählte Personen samt ihren Eltern (z. B. für einen Verwandtschaftsweg)")
    public TreeGraphDto selection(@PathVariable UUID id, @RequestParam List<UUID> persons) {
        return graph.selection(id, persons);
    }

    @GetMapping("/{id}/family")
    @Operation(summary = "Familienansicht: Eltern, Geschwister, Partner, Kinder")
    public TreeGraphDto family(@PathVariable UUID id, @RequestParam UUID personId) {
        return graph.family(id, personId);
    }
}
