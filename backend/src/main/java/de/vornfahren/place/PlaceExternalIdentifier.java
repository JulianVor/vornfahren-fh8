package de.vornfahren.place;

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

@Entity
@Table(name = "place_external_identifiers")
@Getter
@Setter
@NoArgsConstructor
public class PlaceExternalIdentifier {
    public static final String SYSTEM_GOV = "GOV";

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;
    @Column(nullable = false)
    private UUID placeId;
    @Column(nullable = false, length = 30)
    private String system;
    @Column(nullable = false, length = 100)
    private String identifier;
    @Column(length = 500)
    private String uri;
}
