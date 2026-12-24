package de.vornfahren.source;

import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface CitationRepository extends JpaRepository<Citation, UUID> {
    List<Citation> findByPersonId(UUID personId);

    List<Citation> findByPersonIdIn(Collection<UUID> personIds);

    List<Citation> findByFamilyIdIn(Collection<UUID> familyIds);

    List<Citation> findByFamilyId(UUID familyId);

    List<Citation> findByEventIdIn(Collection<UUID> eventIds);

    List<Citation> findBySourceId(UUID sourceId);

    long countBySourceId(UUID sourceId);

    @Modifying
    @Query("delete from Citation c where c.personId = :personId")
    void deleteByPersonId(UUID personId);
}
