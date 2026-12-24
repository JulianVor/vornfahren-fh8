package de.vornfahren.gedcom;

import de.vornfahren.gedcom.GedcomAnalyzer.SamplePerson;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class GedcomDtos {
    private GedcomDtos() {
    }

    public record ImportCounts(int persons, int families, int events, int sources, int media, int notes, int places,
                               int unknownTags) {
    }

    public record WarningCounts(long info, long warning, long error) {
    }

    public record ImportDto(UUID id, UUID treeId, String treeName, GedcomImport.Status status, String fileName, long fileSize,
                            String charset, String gedcomVersion, String sourceSystem, ImportCounts counts,
                            int probableDuplicates, UUID duplicateOfImportId, boolean needsAcknowledgement,
                            String errorMessage, WarningCounts warningCounts, Instant createdAt, Instant confirmedAt) {
    }

    public record WarningDto(ImportWarning.Severity severity, String code, String message, Integer lineNo, String recordXref) {
    }

    public record PreviewDto(ImportDto importInfo, List<SamplePerson> samplePersons, List<WarningDto> firstWarnings) {
    }

    public record ConfirmRequest(boolean acknowledgeDuplicates) {
    }
}
