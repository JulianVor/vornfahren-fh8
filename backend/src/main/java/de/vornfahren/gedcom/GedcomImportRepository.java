package de.vornfahren.gedcom;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface GedcomImportRepository extends JpaRepository<GedcomImport, UUID> {
    List<GedcomImport> findByTreeIdOrderByCreatedAtDesc(UUID treeId);

    Optional<GedcomImport> findFirstByTreeIdAndFileHashAndStatusOrderByCreatedAtDesc(
            UUID treeId, String fileHash, GedcomImport.Status status);
}
