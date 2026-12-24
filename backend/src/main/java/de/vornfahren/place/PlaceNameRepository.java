package de.vornfahren.place;

import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PlaceNameRepository extends JpaRepository<PlaceName, UUID> {
    List<PlaceName> findByPlaceId(UUID placeId);

    List<PlaceName> findByPlaceIdIn(Collection<UUID> placeIds);
}
