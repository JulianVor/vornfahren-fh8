package de.vornfahren.family;

import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface FamilyMemberRepository extends JpaRepository<FamilyMember, UUID> {

    @Query("select new de.vornfahren.family.FamilyLink(m.family.id, m.personId, m.role, m.childRelation, m.position) "
            + "from FamilyMember m where m.family.treeId = :treeId order by m.position")
    List<FamilyLink> findLinksByTreeId(UUID treeId);

    @Query("select m from FamilyMember m where m.personId in :personIds and m.role = :role")
    List<FamilyMember> findByPersonIdsAndRole(Collection<UUID> personIds, MemberRole role);

    @Query("select m from FamilyMember m where m.family.id in :familyIds")
    List<FamilyMember> findByFamilyIds(Collection<UUID> familyIds);

    @Modifying
    @Query("delete from FamilyMember m where m.personId = :personId")
    void deleteByPersonId(UUID personId);
}
