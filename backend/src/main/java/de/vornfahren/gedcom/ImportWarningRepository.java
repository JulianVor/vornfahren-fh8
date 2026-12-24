package de.vornfahren.gedcom;

import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ImportWarningRepository extends JpaRepository<ImportWarning, UUID> {
    Page<ImportWarning> findByImportIdOrderBySortOrderAsc(UUID importId, Pageable pageable);

    Page<ImportWarning> findByImportIdAndSeverityOrderBySortOrderAsc(UUID importId, ImportWarning.Severity severity, Pageable pageable);

    long countByImportId(UUID importId);

    long countByImportIdAndSeverity(UUID importId, ImportWarning.Severity severity);
}
