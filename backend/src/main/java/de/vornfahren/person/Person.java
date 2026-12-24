package de.vornfahren.person;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import de.vornfahren.common.jpa.AssignableUuid;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

@Entity
@Table(name = "persons")
@Getter
@Setter
@NoArgsConstructor
public class Person {
    /** wird erzeugt, sofern nicht vorgegeben (beim Spiegeln eines FH-Projekts bleibt sie so ueber jedes Einlesen gleich) */
    @Id
    @AssignableUuid
    private UUID id;

    @Column(nullable = false)
    private UUID treeId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private Sex sex = Sex.UNKNOWN;

    @Column(columnDefinition = "text")
    private String notes;

    // ---- abgeleitete Lese-Zusammenfassung (PersonSummaryService) ----
    @Column(nullable = false, length = 400)
    private String displayName = "";
    @Column(nullable = false, length = 200)
    private String sortSurname = "";
    @Column(nullable = false, length = 200)
    private String sortGiven = "";
    @Column(length = 200)
    private String birthOriginal;
    private Integer birthYearFrom;
    private Integer birthYearTo;
    @Column(length = 500)
    private String birthPlace;
    @Column(length = 200)
    private String deathOriginal;
    private Integer deathYearFrom;
    private Integer deathYearTo;
    @Column(length = 500)
    private String deathPlace;

    @Column(length = 60)
    private String gedcomXref;
    private UUID importId;
    @Column(length = 64)
    private String importFingerprint;

    @CreationTimestamp
    @Column(updatable = false)
    private Instant createdAt;
    @UpdateTimestamp
    private Instant updatedAt;
    @Version
    private Long version;

    @OneToMany(mappedBy = "person", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("sortOrder ASC")
    private List<PersonName> names = new ArrayList<>();

    public void addName(PersonName name) {
        name.setPerson(this);
        names.add(name);
    }

    public PersonName primaryName() {
        return names.stream().filter(PersonName::isPrimary).findFirst()
                .orElseGet(() -> names.isEmpty() ? null : names.get(0));
    }
}
