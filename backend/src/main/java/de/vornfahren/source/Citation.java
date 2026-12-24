package de.vornfahren.source;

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

/** Zitat: konkreter Beleg einer Quelle fuer genau eine Person, Familie oder ein Ereignis. */
@Entity
@Table(name = "citations")
@Getter
@Setter
@NoArgsConstructor
public class Citation {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;
    @Column(nullable = false)
    private UUID treeId;
    @Column(nullable = false)
    private UUID sourceId;
    private UUID personId;
    private UUID familyId;
    private UUID eventId;
    /** Optional: Beleg zu einem bestimmten Namen der Person (zusaetzlich zu personId). */
    private UUID nameId;
    @Column(length = 500)
    private String page;
    /** GEDCOM QUAY 0..3 */
    private Short quality;
    @Column(columnDefinition = "text")
    private String dataText;
    @Column(columnDefinition = "text")
    private String notes;
    @Column(nullable = false)
    private int sortOrder;
    @CreationTimestamp
    @Column(updatable = false)
    private Instant createdAt;
}
