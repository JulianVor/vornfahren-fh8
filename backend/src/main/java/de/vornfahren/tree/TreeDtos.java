package de.vornfahren.tree;

import de.vornfahren.family.ChildRelation;
import de.vornfahren.family.FamilyStatus;
import de.vornfahren.family.PartnershipType;
import de.vornfahren.person.Sex;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class TreeDtos {
    private TreeDtos() {
    }

    public record TreeInput(@NotBlank(message = "Bitte einen Namen angeben") @Size(max = 200) String name, String description) {
    }

    public record TreeStats(long persons, long families, long events, long sources, long places, long media) {
    }

    public record TreeDto(UUID id, String name, String description, Instant createdAt, TreeStats stats, UUID rootPersonId,
                          String rootPersonName, de.vornfahren.account.Role role) {
    }

    /** personId = null entfernt die Wurzelperson. */
    public record RootPersonInput(UUID personId) {
    }

    // ---- Graph fuer die Stammbaumansicht (nur die jeweils benoetigten Verwandten)
    public record GraphPerson(UUID id, String displayName, Sex sex, String birthDate, Integer birthYear, String birthPlace,
                              String deathDate, Integer deathYear, String deathPlace, boolean hasMoreAncestors,
                              boolean hasMoreDescendants, boolean hasPhoto, int childCount) {
    }

    public record GraphChild(UUID personId, ChildRelation relation) {
    }

    public record GraphFamily(UUID id, List<UUID> partnerIds, List<GraphChild> children, PartnershipType partnershipType,
                              FamilyStatus status, String marriageDate, String marriagePlace) {
    }

    public record TreeGraphDto(UUID rootPersonId, String mode, int generations, boolean truncated, List<GraphPerson> persons,
                               List<GraphFamily> families) {
    }
}
