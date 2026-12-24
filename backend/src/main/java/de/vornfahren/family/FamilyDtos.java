package de.vornfahren.family;

import de.vornfahren.event.EventDtos.EventDto;
import de.vornfahren.person.PersonDtos.PersonInput;
import de.vornfahren.person.PersonDtos.PersonSummaryDto;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.util.List;
import java.util.UUID;

public final class FamilyDtos {
    private FamilyDtos() {
    }

    public record FamilyCreate(
            @NotNull(message = "Stammbaum fehlt") UUID treeId,
            List<UUID> partnerIds,
            List<UUID> childIds,
            PartnershipType partnershipType,
            FamilyStatus status,
            String notes) {
    }

    public record FamilyUpdate(PartnershipType partnershipType, FamilyStatus status, String notes) {
    }

    public record MemberInput(@NotNull(message = "Person fehlt") UUID personId, @NotNull(message = "Rolle fehlt") MemberRole role,
                              ChildRelation childRelation) {
    }

    public record MemberDto(UUID memberId, PersonSummaryDto person, MemberRole role, ChildRelation childRelation,
                            String childRelationLabel, int position) {
    }

    public record FamilyDto(UUID id, UUID treeId, PartnershipType partnershipType, String partnershipLabel,
                            FamilyStatus status, String statusLabel, String notes, List<MemberDto> partners,
                            List<MemberDto> children, List<EventDto> events, Long version) {
    }

    /** Neue oder vorhandene Person als Verwandter: genau eines von beiden angeben. */
    public record AddRelativeRequest(UUID existingPersonId, @Valid PersonInput newPerson, UUID familyId,
                                     ChildRelation relation, PartnershipType partnershipType) {
    }

    public record RelativeAdded(UUID personId, UUID familyId) {
    }

    // ---- Verwandtschaft einer Person
    public record ParentFamilyDto(UUID familyId, ChildRelation relation, String relationLabel,
                                  List<PersonSummaryDto> parents) {
    }

    public record ChildDto(PersonSummaryDto person, ChildRelation relation, String relationLabel) {
    }

    public record PartnerFamilyDto(UUID familyId, PersonSummaryDto partner, PartnershipType partnershipType,
                                   FamilyStatus status, String statusLabel, EventDto marriage, EventDto divorce,
                                   List<ChildDto> children) {
    }

    /** type: FULL (gleiche Familie), HALF (ein gemeinsamer Elternteil), STEP (Kind eines Stiefelternteils). */
    public record SiblingDto(PersonSummaryDto person, String type) {
    }

    public record RelativesDto(List<ParentFamilyDto> parentFamilies, List<PartnerFamilyDto> partnerFamilies,
                               List<SiblingDto> siblings, List<PersonSummaryDto> stepParents) {
    }
}
