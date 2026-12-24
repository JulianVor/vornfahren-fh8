package de.vornfahren.media;

import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface MediaRepository extends JpaRepository<Media, UUID> {
    List<Media> findByIdIn(Collection<UUID> ids);

    long countByTreeId(UUID treeId);

    List<Media> findByTreeIdAndStoredFileIsNullAndExternalPathIsNull(UUID treeId);

    @org.springframework.data.jpa.repository.Query("select new de.vornfahren.common.IdXref(m.id, m.gedcomXref) from Media m where m.treeId = :treeId order by m.id")
    List<de.vornfahren.common.IdXref> findXrefsByTreeId(UUID treeId);
}
