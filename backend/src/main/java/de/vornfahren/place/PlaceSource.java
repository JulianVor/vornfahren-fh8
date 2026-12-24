package de.vornfahren.place;

import jakarta.persistence.Column;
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

/** Beleg fuer eine Angabe zum Ort (Ort, Name, Zugehoerigkeit, Ortsgeschichte). */
@Entity
@Table(name = "place_sources")
@Getter
@Setter
@NoArgsConstructor
public class PlaceSource {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;
    @Column(nullable = false)
    private UUID placeId;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private PlaceEnums.SourceTarget targetType = PlaceEnums.SourceTarget.PLACE;
    private UUID targetId;
    private UUID sourceId;
    @Column(length = 1000)
    private String reference;
    @Column(length = 1000)
    private String url;
    @Column(columnDefinition = "text")
    private String attribution;
}
