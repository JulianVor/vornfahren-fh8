package de.vornfahren.place;

import de.vornfahren.common.date.GenealogicalDate;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDate;
import java.util.UUID;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** Ein Ereignis in der Geschichte eines Ortes (z. B. Eingemeindung durch ein Gesetz). */
@Entity
@Table(name = "place_histories")
@Getter
@Setter
@NoArgsConstructor
public class PlaceHistory {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;
    @Column(nullable = false)
    private UUID placeId;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private PlaceEnums.HistoryEventType eventType;
    @Column(length = 100)
    private String dateText;
    private LocalDate dateEarliest;
    private LocalDate dateLatest;
    @Column(columnDefinition = "text")
    private String description;
    private UUID relatedPlaceId;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private PlaceEnums.Origin origin = PlaceEnums.Origin.MANUAL;

    public void applyDate(String text) {
        GenealogicalDate d = GenealogicalDate.parse(text);
        dateText = d == null ? null : d.original();
        dateEarliest = d == null ? null : d.earliest();
        dateLatest = d == null ? null : d.latest();
    }
}
