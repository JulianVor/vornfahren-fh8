package de.vornfahren.place;

import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PlaceAffiliationRepository extends JpaRepository<PlaceAffiliation, UUID> {
    List<PlaceAffiliation> findByPlaceId(UUID placeId);

    List<PlaceAffiliation> findByPlaceIdIn(Collection<UUID> placeIds);

    List<PlaceAffiliation> findByParentPlaceId(UUID parentPlaceId);
}
