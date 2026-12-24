package de.vornfahren.place;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** Ortstyp (Stammdaten): Staat, Provinz, Kreis, Gemeinde, ... */
@Entity
@Table(name = "place_types")
@Getter
@NoArgsConstructor
public class PlaceType {
    @Id
    @Column(length = 30)
    private String code;
    @Column(nullable = false, length = 100)
    private String labelDe;
    @Column(nullable = false)
    private int rank;
}
