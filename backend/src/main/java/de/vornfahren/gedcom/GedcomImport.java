package de.vornfahren.gedcom;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.CreationTimestamp;

/** Ein GEDCOM-Importvorgang: Upload -> Vorschau -> Bestaetigung. */
@Entity
@Table(name = "gedcom_imports")
@Getter
@Setter
@NoArgsConstructor
public class GedcomImport {

    public enum Status { PREVIEW_READY, CONFIRMED, FAILED, CANCELLED }

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;
    @Column(nullable = false)
    private UUID treeId;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status = Status.PREVIEW_READY;
    @Column(nullable = false, length = 500)
    private String fileName;
    @Column(nullable = false)
    private long fileSize;
    @Column(nullable = false, length = 64)
    private String fileHash;
    @Column(length = 1000)
    private String storedPath;
    @Column(length = 40)
    private String charset;
    @Column(length = 20)
    private String gedcomVersion;
    @Column(length = 200)
    private String sourceSystem;
    private int personsCount;
    private int familiesCount;
    private int eventsCount;
    private int sourcesCount;
    private int mediaCount;
    private int notesCount;
    private int placesCount;
    private int unknownTagsCount;
    private int probableDuplicates;
    private UUID duplicateOfImportId;
    @Column(columnDefinition = "text")
    private String errorMessage;
    @CreationTimestamp
    @Column(updatable = false)
    private Instant createdAt;
    private Instant confirmedAt;
}
