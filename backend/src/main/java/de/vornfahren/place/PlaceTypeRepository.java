package de.vornfahren.place;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PlaceTypeRepository extends JpaRepository<PlaceType, String> {
    List<PlaceType> findAllByOrderByRankAsc();
}
