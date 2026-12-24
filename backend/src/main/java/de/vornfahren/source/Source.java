package de.vornfahren.source;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

@Entity
@Table(name = "sources")
@Getter
@Setter
@NoArgsConstructor
public class Source {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;
    @Column(nullable = false)
    private UUID treeId;
    @Column(nullable = false, length = 500)
    private String title;
    @Column(length = 300)
    private String author;
    @Column(length = 500)
    private String publication;
    @Column(length = 300)
    private String repository;
    @Column(length = 1000)
    private String url;
    @Column(columnDefinition = "text")
    private String notes;
    @Column(length = 60)
    private String gedcomXref;
    private UUID importId;
    @CreationTimestamp
    @Column(updatable = false)
    private Instant createdAt;
    @UpdateTimestamp
    private Instant updatedAt;
}
