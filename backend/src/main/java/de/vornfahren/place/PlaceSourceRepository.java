package de.vornfahren.place;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PlaceSourceRepository extends JpaRepository<PlaceSource, UUID> {
    List<PlaceSource> findByPlaceId(UUID placeId);

    List<PlaceSource> findByPlaceIdIn(java.util.Collection<UUID> placeIds);
}
