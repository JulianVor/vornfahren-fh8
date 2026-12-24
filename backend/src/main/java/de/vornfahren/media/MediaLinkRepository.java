package de.vornfahren.media;

import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface MediaLinkRepository extends JpaRepository<MediaLink, UUID> {
    List<MediaLink> findByPersonIdOrderBySortOrderAsc(UUID personId);

    List<MediaLink> findByPersonIdIn(Collection<UUID> personIds);

    List<MediaLink> findByMediaId(UUID mediaId);

    List<MediaLink> findByFamilyIdIn(Collection<UUID> familyIds);

    List<MediaLink> findByEventIdIn(Collection<UUID> eventIds);

    List<MediaLink> findByCitationIdIn(Collection<UUID> citationIds);
}
