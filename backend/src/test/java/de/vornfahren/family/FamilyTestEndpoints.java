package de.vornfahren.family;

import de.vornfahren.family.FamilyDtos.AddRelativeRequest;
import de.vornfahren.family.FamilyDtos.FamilyCreate;
import de.vornfahren.family.FamilyDtos.FamilyDto;
import de.vornfahren.family.FamilyDtos.FamilyUpdate;
import de.vornfahren.family.FamilyDtos.MemberInput;
import de.vornfahren.family.FamilyDtos.RelativeAdded;
import de.vornfahren.family.FamilyDtos.RelativesDto;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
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
public class FamilyTestEndpoints {

    private final FamilyService families;
    private final RelationshipService relationships;

    public FamilyTestEndpoints(FamilyService families, RelationshipService relationships) {
        this.families = families;
        this.relationships = relationships;
    }

    @PostMapping("/families")
    @ResponseStatus(HttpStatus.CREATED)
    public FamilyDto create(@Valid @RequestBody FamilyCreate in) {
        return families.create(in);
    }

    @PutMapping("/families/{id}")
    public FamilyDto update(@PathVariable UUID id, @Valid @RequestBody FamilyUpdate in) {
        return families.update(id, in);
    }

    @DeleteMapping("/families/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable UUID id) {
        families.delete(id);
    }

    @PostMapping("/families/{id}/members")
    @ResponseStatus(HttpStatus.CREATED)
    public FamilyDto addMember(@PathVariable UUID id, @Valid @RequestBody MemberInput in) {
        return families.addMember(id, in);
    }

    @PutMapping("/families/{id}/members/{personId}/relation")
    public FamilyDto updateRelation(@PathVariable UUID id, @PathVariable UUID personId,
                                    @RequestParam(required = false) ChildRelation relation) {
        return families.updateChildRelation(id, personId, relation);
    }

    @DeleteMapping("/families/{id}/members/{personId}")
    public FamilyDto removeMember(@PathVariable UUID id, @PathVariable UUID personId) {
        return families.removeMember(id, personId);
    }

    @PostMapping("/persons/{id}/parents")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Elternteil hinzufügen (neue oder vorhandene Person)")
    public RelativeAdded addParent(@PathVariable UUID id, @Valid @RequestBody AddRelativeRequest req) {
        return relationships.addParent(id, req);
    }

    @PostMapping("/persons/{id}/children")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Kind hinzufügen (neue oder vorhandene Person)")
    public RelativeAdded addChild(@PathVariable UUID id, @Valid @RequestBody AddRelativeRequest req) {
        return relationships.addChild(id, req);
    }

    @PostMapping("/persons/{id}/partners")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Partner hinzufügen (legt eine neue Familie/Ehe an)")
    public RelativeAdded addPartner(@PathVariable UUID id, @Valid @RequestBody AddRelativeRequest req) {
        return relationships.addPartner(id, req);
    }
}
