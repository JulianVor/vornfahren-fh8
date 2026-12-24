package de.vornfahren.place;

import de.vornfahren.common.date.FuzzyPeriod;
import jakarta.persistence.Column;
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.util.UUID;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** Historischer Ortsname (mehrsprachig) mit unscharfem Gueltigkeitszeitraum. */
@Entity
@Table(name = "place_names")
@Getter
@Setter
@NoArgsConstructor
public class PlaceName {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;
    @Column(nullable = false)
    private UUID placeId;
    @Column(nullable = false, length = 300)
    private String name;
    @Column(length = 10)
    private String language;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private PlaceEnums.PlaceNameType nameType = PlaceEnums.PlaceNameType.OFFICIAL;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private PlaceEnums.Validity validity = PlaceEnums.Validity.DATED;
    @Embedded
    private FuzzyPeriod period = new FuzzyPeriod();
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private PlaceEnums.Origin origin = PlaceEnums.Origin.MANUAL;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 12)
    private PlaceEnums.Confidence confidence = PlaceEnums.Confidence.CERTAIN;
    @Column(columnDefinition = "text")
    private String note;

    /** Hibernate liefert bei komplett leeren Spalten null fuer das eingebettete Objekt - hier immer ein leerer Zeitraum. */
    public FuzzyPeriod getPeriod() {
        if (period == null) {
            period = new FuzzyPeriod();
        }
        return period;
    }
}
