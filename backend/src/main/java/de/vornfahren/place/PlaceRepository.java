package de.vornfahren.place;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface PlaceRepository extends JpaRepository<Place, UUID> {

    long countByTreeId(UUID treeId);

    List<Place> findByTreeIdAndOrigin(UUID treeId, PlaceEnums.Origin origin);

    List<Place> findByTreeIdOrderByCreatedAtDesc(UUID treeId, org.springframework.data.domain.Pageable pageable);

    /** Orte, deren irgendein Name den Suchtext enthaelt (Trigram-beschleunigt). */
    @Query("select distinct n.placeId from PlaceName n join Place p on p.id = n.placeId "
            + "where p.treeId = :treeId and lower(n.name) like lower(concat('%', :q, '%'))")
    List<UUID> searchIdsByName(UUID treeId, String q);

    @Query("select e.placeId from PlaceExternalIdentifier e join Place p on p.id = e.placeId "
            + "where p.treeId = :treeId and e.system = :system and e.identifier = :identifier")
    List<UUID> findByExternalIdentifier(UUID treeId, String system, String identifier);

    /** Orte des Stammbaums ohne Kennung des angegebenen Systems (z. B. noch ohne GOV-Verknuepfung). */
    @Query("select p.id from Place p where p.treeId = :treeId and not exists "
            + "(select 1 from PlaceExternalIdentifier e where e.placeId = p.id and e.system = :system) order by p.createdAt, p.id")
    List<UUID> findIdsWithoutExternalSystem(UUID treeId, String system);
}
