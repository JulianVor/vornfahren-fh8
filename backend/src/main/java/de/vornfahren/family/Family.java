package de.vornfahren.family;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

/**
 * Familie als eigenstaendige Entitaet: 0..2 Partner und beliebig viele Kinder. Eltern-Kind-Beziehungen
 * haengen am Mitglied (Beziehungstyp), nicht an der Person.
 */
@Entity
@Table(name = "families")
@Getter
@Setter
@NoArgsConstructor
public class Family {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(nullable = false)
    private UUID treeId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private PartnershipType partnershipType = PartnershipType.UNKNOWN;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private FamilyStatus status = FamilyStatus.UNKNOWN;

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
    @Version
    private Long version;

    @OneToMany(mappedBy = "family", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("role ASC, position ASC")
    private List<FamilyMember> members = new ArrayList<>();

    public FamilyMember addMember(UUID personId, MemberRole role, ChildRelation relation, int position) {
        FamilyMember m = new FamilyMember();
        m.setFamily(this);
        m.setPersonId(personId);
        m.setRole(role);
        m.setChildRelation(role == MemberRole.CHILD ? (relation == null ? ChildRelation.BIRTH : relation) : null);
        m.setPosition(position);
        members.add(m);
        return m;
    }

    public List<FamilyMember> partners() {
        return members.stream().filter(m -> m.getRole() == MemberRole.PARTNER).toList();
    }

    public List<FamilyMember> children() {
        return members.stream().filter(m -> m.getRole() == MemberRole.CHILD).toList();
    }

    public boolean hasMember(UUID personId) {
        return members.stream().anyMatch(m -> m.getPersonId().equals(personId));
    }
}
