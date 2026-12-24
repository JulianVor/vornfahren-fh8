package de.vornfahren.gedcom;

import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface RawRecordRepository extends JpaRepository<RawRecord, UUID> {
    List<RawRecord> findByOwnerIdInOrderBySortOrderAsc(Collection<UUID> ownerIds);

    @Modifying
    @Query("delete from RawRecord r where r.ownerId = :ownerId")
    void deleteByOwnerId(UUID ownerId);

    @Modifying
    @Query("delete from RawRecord r where r.ownerId in :ownerIds")
    void deleteByOwnerIdIn(Collection<UUID> ownerIds);

    long countByTreeId(UUID treeId);
}
