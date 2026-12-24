package de.vornfahren.event;

import de.vornfahren.common.date.DateCalendar;
import de.vornfahren.common.date.DateQualifier;
import de.vornfahren.common.date.GenealogicalDate;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

/** Ereignis einer Person ODER einer Familie, mit unscharfem Datum und Ort (Original + verknuepfter Ort). */
@Entity
@Table(name = "events")
@Getter
@Setter
@NoArgsConstructor
public class Event {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(nullable = false)
    private UUID treeId;
    private UUID personId;
    private UUID familyId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private EventType type;
    @Column(length = 200)
    private String customType;

    @Column(length = 200)
    private String dateOriginal;
    @Enumerated(EnumType.STRING)
    @Column(length = 20)
    private DateQualifier dateQualifier;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private DateCalendar dateCalendar = DateCalendar.GREGORIAN;
    private LocalDate dateEarliest;
    private LocalDate dateLatest;
    @Column(nullable = false)
    private boolean dateParsed = true;

    private UUID placeId;
    @Column(length = 1000)
    private String placeOriginal;

    @Column(columnDefinition = "text")
    private String description;
    @Column(columnDefinition = "text")
    private String notes;
    @Column(nullable = false)
    private int sortOrder;

    @CreationTimestamp
    @Column(updatable = false)
    private Instant createdAt;
    @UpdateTimestamp
    private Instant updatedAt;

    /** Uebernimmt das geparste Datum (oder loescht es bei null). */
    public void applyDate(GenealogicalDate d) {
        if (d == null) {
            dateOriginal = null;
            dateQualifier = null;
            dateCalendar = DateCalendar.GREGORIAN;
            dateEarliest = null;
            dateLatest = null;
            dateParsed = true;
            return;
        }
        dateOriginal = d.original();
        dateQualifier = d.qualifier();
        dateCalendar = d.calendar();
        dateEarliest = d.earliest();
        dateLatest = d.latest();
        dateParsed = d.parsed();
    }

    /** Rekonstruiert das Datum aus dem Originaltext (deterministisch). */
    public GenealogicalDate date() {
        if (dateOriginal == null) {
            return null;
        }
        try {
            return GenealogicalDate.parse(dateOriginal);
        } catch (de.vornfahren.common.date.InvalidDateException e) {
            return GenealogicalDate.phrase(dateOriginal);
        }
    }
}
