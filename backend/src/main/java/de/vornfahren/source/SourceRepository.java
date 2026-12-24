package de.vornfahren.source;

import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface SourceRepository extends JpaRepository<Source, UUID> {

    long countByTreeId(UUID treeId);

    @Query("select new de.vornfahren.common.IdXref(s.id, s.gedcomXref) from Source s where s.treeId = :treeId order by s.id")
    List<de.vornfahren.common.IdXref> findXrefsByTreeId(UUID treeId);

    @Query("select s from Source s where s.treeId = :treeId and (:q is null or lower(s.title) like lower(concat('%', cast(:q as string), '%')))")
    Page<Source> search(UUID treeId, String q, Pageable pageable);

    List<Source> findByIdIn(Collection<UUID> ids);
}
