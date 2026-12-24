package de.vornfahren.media;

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
@Table(name = "media_links")
@Getter
@Setter
@NoArgsConstructor
public class MediaLink {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;
    @Column(nullable = false)
    private UUID mediaId;
    private UUID personId;
    private UUID familyId;
    private UUID eventId;
    private UUID sourceId;
    private UUID citationId;
    @Column(name = "is_primary", nullable = false)
    private boolean primary;
    @Column(nullable = false)
    private int sortOrder;
}
