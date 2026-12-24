package de.vornfahren.event;

import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface EventRepository extends JpaRepository<Event, UUID> {

    List<Event> findByPersonIdOrderBySortOrderAsc(UUID personId);

    List<Event> findByFamilyIdOrderBySortOrderAsc(UUID familyId);

    @Query("select e from Event e where e.personId in :personIds and e.type in :types order by e.sortOrder")
    List<Event> findByPersonIdsAndTypes(Collection<UUID> personIds, Collection<EventType> types);

    @Query("select e from Event e where e.familyId in :familyIds order by e.sortOrder")
    List<Event> findByFamilyIds(Collection<UUID> familyIds);

    long countByTreeId(UUID treeId);

    @Query("select new de.vornfahren.event.FamilyDate(e.familyId, min(e.dateEarliest)) from Event e "
            + "where e.treeId = :treeId and e.type = de.vornfahren.event.EventType.MARR and e.familyId is not null group by e.familyId")
    List<FamilyDate> findMarriageDates(UUID treeId);

    List<Event> findByPersonIdIn(Collection<UUID> personIds);

    List<Event> findByFamilyIdIn(Collection<UUID> familyIds);

    @Query("select e.personId from Event e where e.placeId = :placeId and e.personId is not null")
    List<UUID> findPersonIdsByPlaceId(UUID placeId);

    long countByPlaceId(UUID placeId);

    @Modifying
    @Query("delete from Event e where e.personId = :personId")
    void deleteByPersonId(UUID personId);

    @Modifying
    @Query("delete from Event e where e.familyId = :familyId")
    void deleteByFamilyId(UUID familyId);
}
