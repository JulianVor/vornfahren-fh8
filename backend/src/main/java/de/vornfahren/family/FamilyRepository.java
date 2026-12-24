package de.vornfahren.family;

import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface FamilyRepository extends JpaRepository<Family, UUID> {

    long countByTreeId(UUID treeId);

    @Query("select new de.vornfahren.common.IdXref(f.id, f.gedcomXref) from Family f where f.treeId = :treeId order by f.id")
    List<de.vornfahren.common.IdXref> findXrefsByTreeId(UUID treeId);

    @Query("select distinct f from Family f join f.members m where m.personId = :personId")
    List<Family> findByMember(UUID personId);

    @Query("select distinct f from Family f join fetch f.members where f.id in :ids")
    List<Family> findWithMembers(Collection<UUID> ids);

    @Query("select distinct f from Family f join fetch f.members m where f.id in "
            + "(select m2.family.id from FamilyMember m2 where m2.personId in :personIds and m2.role = :role)")
    List<Family> findFamiliesOfPersons(Collection<UUID> personIds, MemberRole role);
}
