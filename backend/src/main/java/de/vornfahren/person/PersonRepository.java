package de.vornfahren.person;

import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;

public interface PersonRepository extends JpaRepository<Person, UUID>, JpaSpecificationExecutor<Person> {

    long countByTreeId(UUID treeId);

    @Query("select new de.vornfahren.common.IdXref(p.id, p.gedcomXref) from Person p where p.treeId = :treeId order by p.id")
    List<de.vornfahren.common.IdXref> findXrefsByTreeId(UUID treeId);

    @Query("select new de.vornfahren.person.PersonSex(p.id, p.sex) from Person p where p.treeId = :treeId")
    List<PersonSex> findSexByTreeId(UUID treeId);

    List<Person> findByTreeIdAndIdIn(UUID treeId, Collection<UUID> ids);

    List<Person> findTop8ByTreeIdOrderByUpdatedAtDesc(UUID treeId);

    @Query("select p.importFingerprint from Person p where p.treeId = :treeId and p.importFingerprint in :fingerprints")
    List<String> findExistingFingerprints(UUID treeId, Collection<String> fingerprints);

    @Query("select distinct p.birthPlace from Person p where p.treeId = :treeId and p.birthPlace is not null "
            + "and lower(p.birthPlace) like lower(concat('%', :q, '%')) order by 1 limit 10")
    List<String> suggestBirthPlaces(UUID treeId, String q);

    @Query("select distinct p.displayName from Person p where p.treeId = :treeId and p.sortSurname <> '' "
            + "and lower(p.sortSurname) like lower(concat(:q, '%')) order by 1 limit 10")
    List<String> suggestNames(UUID treeId, String q);

    @Query("select distinct p.sortSurname from Person p where p.treeId = :treeId and p.sortSurname <> '' "
            + "and lower(p.sortSurname) like lower(concat(:q, '%')) order by 1 limit 10")
    List<String> suggestSurnames(UUID treeId, String q);

    @Query("select distinct n.given from PersonName n join n.person p where p.treeId = :treeId and n.given is not null "
            + "and lower(n.given) like lower(concat(:q, '%')) order by 1 limit 10")
    List<String> suggestGivenNames(UUID treeId, String q);
}
