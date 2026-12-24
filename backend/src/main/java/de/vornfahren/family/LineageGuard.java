package de.vornfahren.family;

import de.vornfahren.common.web.BusinessRuleException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Verhindert Kreise in der Abstammung (niemand darf sein eigener Vorfahr sein). */
@Component
@Transactional(readOnly = true)
public class LineageGuard {

    private static final int MAX_PERSONS = 200_000;

    private final FamilyMemberRepository members;

    public LineageGuard(FamilyMemberRepository members) {
        this.members = members;
    }

    /** Alle Vorfahren (Eltern, Grosseltern, ...) einer Person, beliebige Beziehungsart. */
    public Set<UUID> ancestorsOf(UUID personId) {
        return walk(personId, MemberRole.CHILD, MemberRole.PARTNER);
    }

    public Set<UUID> descendantsOf(UUID personId) {
        return walk(personId, MemberRole.PARTNER, MemberRole.CHILD);
    }

    private Set<UUID> walk(UUID start, MemberRole fromRole, MemberRole toRole) {
        Set<UUID> seen = new HashSet<>();
        List<UUID> frontier = List.of(start);
        while (!frontier.isEmpty() && seen.size() < MAX_PERSONS) {
            var familyIds = members.findByPersonIdsAndRole(frontier, fromRole).stream()
                    .map(m -> m.getFamily().getId()).collect(java.util.stream.Collectors.toSet());
            if (familyIds.isEmpty()) {
                break;
            }
            List<UUID> next = new ArrayList<>();
            for (FamilyMember m : members.findByFamilyIds(familyIds)) {
                if (m.getRole() == toRole && seen.add(m.getPersonId())) {
                    next.add(m.getPersonId());
                }
            }
            frontier = next;
        }
        seen.remove(start);
        return seen;
    }

    /** parent wird Elternteil von child: parent darf nicht child selbst oder ein Nachkomme von child sein. */
    public void assertCanBeParent(UUID parentId, UUID childId) {
        if (parentId.equals(childId)) {
            throw new BusinessRuleException("Eine Person kann nicht ihr eigenes Elternteil oder Kind sein.");
        }
        if (ancestorsOf(parentId).contains(childId)) {
            throw new BusinessRuleException(
                    "Diese Beziehung ist nicht möglich: die Person wäre sonst ihr eigener Vorfahr (Kreis im Stammbaum).");
        }
    }
}
