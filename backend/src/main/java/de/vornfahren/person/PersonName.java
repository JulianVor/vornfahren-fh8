package de.vornfahren.person;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.util.UUID;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** Ein Name einer Person (Geburtsname, Ehename, Variante, ...). Eine Person hat mehrere Namen. */
@Entity
@Table(name = "person_names")
@Getter
@Setter
@NoArgsConstructor
public class PersonName {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "person_id")
    private Person person;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private NameType nameType = NameType.BIRTH;

    @Column(length = 300)
    private String given;
    @Column(length = 300)
    private String surname;
    @Column(length = 100)
    private String prefix;
    @Column(length = 100)
    private String suffix;
    @Column(length = 200)
    private String nickname;
    @Column(length = 600)
    private String originalText;

    @Column(name = "is_primary", nullable = false)
    private boolean primary;
    @Column(nullable = false)
    private int sortOrder;
    @Column(columnDefinition = "text")
    private String note;

    /** Anzeigeform "Vorname Nachname". */
    public String fullName() {
        String g = given == null ? "" : given.strip();
        String s = surname == null ? "" : surname.strip();
        return (g + " " + s).strip();
    }
}
