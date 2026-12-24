package de.vornfahren.gedcom;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.util.UUID;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Nicht abgebildete GEDCOM-Struktur (unbekannte Tags etc.), relativ zum Eigentuemer (Person, Familie,
 * Quelle, Medium oder Ereignis). rawText enthaelt den Teilbaum mit relativen Ebenen ab 0.
 */
@Entity
@Table(name = "gedcom_raw_records")
@Getter
@Setter
@NoArgsConstructor
public class RawRecord {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;
    @Column(nullable = false)
    private UUID treeId;
    @Column(nullable = false, length = 12)
    private String ownerType;
    @Column(nullable = false)
    private UUID ownerId;
    /** Tag-Pfad des Elternknotens relativ zum Eigentuemer, z. B. "" oder "PLAC". */
    @Column(nullable = false, length = 60)
    private String parentPath = "";
    @Column(nullable = false, columnDefinition = "text")
    private String rawText;
    @Column(nullable = false)
    private int sortOrder;
}
