package de.vornfahren.media;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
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

/** Foto oder Dokument. storedFile = Datei im Medienverzeichnis; originalFileRef = Pfad aus dem GEDCOM. */
@Entity
@Table(name = "media")
@Getter
@Setter
@NoArgsConstructor
public class Media {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;
    @Column(nullable = false)
    private UUID treeId;
    @Column(length = 500)
    private String title;
    @Column(length = 1000)
    private String originalFileRef;
    @Column(length = 500)
    private String storedFile;
    /** Verweis auf eine Datei ausserhalb der Anwendung (nicht kopiert, wird nie geloescht). */
    @Column(length = 1000)
    private String externalPath;
    @Column(length = 150)
    private String contentType;
    private Long fileSize;
    @Column(length = 64)
    private String sha256;
    @Column(columnDefinition = "text")
    private String notes;
    @Column(length = 60)
    private String gedcomXref;
    private UUID importId;
    @CreationTimestamp
    @Column(updatable = false)
    private Instant createdAt;

    public boolean hasFile() {
        return storedFile != null || externalPath != null;
    }
}
