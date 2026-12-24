package de.vornfahren.place;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PlaceExternalIdentifierRepository extends JpaRepository<PlaceExternalIdentifier, UUID> {
    List<PlaceExternalIdentifier> findByPlaceId(UUID placeId);
}
