package de.vornfahren.family;

import de.vornfahren.common.web.BusinessRuleException;
import de.vornfahren.common.web.NotFoundException;
import de.vornfahren.family.FamilyDtos.AddRelativeRequest;
import de.vornfahren.family.FamilyDtos.RelativeAdded;
import de.vornfahren.person.Person;
import de.vornfahren.person.PersonRepository;
import de.vornfahren.person.PersonService;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Schnelles Hinzufuegen von Eltern, Kindern und Partnern ausgehend von einer Person (Stammbaum-Ansicht).
 * Legt bei Bedarf eine Familie an; mehrere Ehen = mehrere Familien. Fehlende Partner bleiben unbekannt.
 */
@Service
@Transactional
public class RelationshipService {

    private final PersonRepository persons;
    private final PersonService personService;
    private final FamilyRepository families;
    private final LineageGuard guard;

    public RelationshipService(PersonRepository persons, PersonService personService, FamilyRepository families,
                               LineageGuard guard) {
        this.persons = persons;
        this.personService = personService;
        this.families = families;
        this.guard = guard;
    }

    /** Ein Elternteil zu "childId" hinzufuegen. */
    public RelativeAdded addParent(UUID childId, AddRelativeRequest req) {
        Person child = require(childId);
        UUID parentId = resolveOrCreate(child, req);
        guard.assertCanBeParent(parentId, childId);
        ChildRelation relation = req.relation() == null ? ChildRelation.BIRTH : req.relation();

        List<Family> asChild = families.findFamiliesOfPersons(List.of(childId), MemberRole.CHILD);
        Family target;
        if (req.familyId() != null) {
            target = asChild.stream().filter(f -> f.getId().equals(req.familyId())).findFirst()
                    .orElseThrow(() -> new BusinessRuleException("Die Person ist kein Kind dieser Familie."));
        } else {
            target = asChild.stream().filter(f -> f.getMembers().stream()
                            .anyMatch(m -> m.getPersonId().equals(childId) && m.getChildRelation() == relation))
                    .findFirst().orElse(null);
        }
        if (target == null) {
            target = newFamily(child.getTreeId(), PartnershipType.UNKNOWN);
            target.addMember(childId, MemberRole.CHILD, relation, 0);
        }
        if (target.hasMember(parentId)) {
            throw new BusinessRuleException("Diese Person ist bereits Elternteil.");
        }
        if (target.partners().size() >= FamilyService.MAX_PARTNERS) {
            throw new BusinessRuleException("Es sind bereits zwei Elternteile eingetragen. Für weitere Eltern "
                    + "(z. B. Adoptiv- oder Stiefeltern) bitte eine weitere Familie mit anderer Beziehungsart anlegen.");
        }
        target.addMember(parentId, MemberRole.PARTNER, null, target.partners().size());
        target = families.save(target);
        return new RelativeAdded(parentId, target.getId());
    }

    /** Ein Kind zu "parentId" hinzufuegen (in einer seiner Partnerfamilien). */
    public RelativeAdded addChild(UUID parentId, AddRelativeRequest req) {
        Person parent = require(parentId);
        UUID childId = resolveOrCreate(parent, req);
        guard.assertCanBeParent(parentId, childId);

        List<Family> asPartner = families.findFamiliesOfPersons(List.of(parentId), MemberRole.PARTNER);
        Family target;
        if (req.familyId() != null) {
            target = asPartner.stream().filter(f -> f.getId().equals(req.familyId())).findFirst()
                    .orElseThrow(() -> new BusinessRuleException("Die Person ist kein Partner dieser Familie."));
        } else if (asPartner.isEmpty()) {
            target = newFamily(parent.getTreeId(), PartnershipType.UNKNOWN);
            target.addMember(parentId, MemberRole.PARTNER, null, 0);
        } else if (asPartner.size() == 1) {
            target = asPartner.get(0);
        } else {
            throw new BusinessRuleException("Die Person hat mehrere Partnerschaften – bitte angeben, zu welcher Familie das Kind gehört.");
        }
        if (target.hasMember(childId)) {
            throw new BusinessRuleException("Diese Person gehört bereits zur Familie.");
        }
        for (FamilyMember p : target.partners()) {
            guard.assertCanBeParent(p.getPersonId(), childId);
        }
        target.addMember(childId, MemberRole.CHILD, req.relation(), target.children().size());
        target = families.save(target);
        return new RelativeAdded(childId, target.getId());
    }

    /** Einen Partner zu "personId" hinzufuegen: legt eine neue Familie an (oder fuellt eine Familie mit unbekanntem Partner). */
    public RelativeAdded addPartner(UUID personId, AddRelativeRequest req) {
        Person person = require(personId);
        UUID partnerId = resolveOrCreate(person, req);
        if (partnerId.equals(personId)) {
            throw new BusinessRuleException("Eine Person kann nicht ihr eigener Partner sein.");
        }
        List<Family> asPartner = families.findFamiliesOfPersons(List.of(personId), MemberRole.PARTNER);
        Family target;
        if (req.familyId() != null) {
            target = asPartner.stream().filter(f -> f.getId().equals(req.familyId())).findFirst()
                    .orElseThrow(() -> new BusinessRuleException("Die Person ist kein Partner dieser Familie."));
            if (target.partners().size() >= FamilyService.MAX_PARTNERS) {
                throw new BusinessRuleException("Diese Familie hat bereits zwei Partner.");
            }
            for (FamilyMember c : target.children()) {
                guard.assertCanBeParent(partnerId, c.getPersonId());
            }
        } else {
            boolean exists = asPartner.stream().anyMatch(f -> f.hasMember(partnerId));
            if (exists) {
                throw new BusinessRuleException("Diese beiden Personen sind bereits als Partner eingetragen.");
            }
            target = newFamily(person.getTreeId(), req.partnershipType() == null ? PartnershipType.UNKNOWN : req.partnershipType());
            target.addMember(personId, MemberRole.PARTNER, null, 0);
        }
        if (req.partnershipType() != null && target.getPartnershipType() == PartnershipType.UNKNOWN) {
            target.setPartnershipType(req.partnershipType());
        }
        target.addMember(partnerId, MemberRole.PARTNER, null, target.partners().size());
        target = families.save(target);
        return new RelativeAdded(partnerId, target.getId());
    }

    private UUID resolveOrCreate(Person anchor, AddRelativeRequest req) {
        if ((req.existingPersonId() == null) == (req.newPerson() == null)) {
            throw new BusinessRuleException("Bitte entweder eine vorhandene Person wählen oder eine neue Person angeben.");
        }
        if (req.existingPersonId() != null) {
            Person p = require(req.existingPersonId());
            if (!p.getTreeId().equals(anchor.getTreeId())) {
                throw new BusinessRuleException("Die Person gehört zu einem anderen Stammbaum.");
            }
            return p.getId();
        }
        var in = req.newPerson();
        var withTree = new de.vornfahren.person.PersonDtos.PersonInput(anchor.getTreeId(), in.sex(), in.notes(), in.names(),
                in.birth(), in.death(), null);
        return personService.create(withTree).summary().id();
    }

    private Family newFamily(UUID treeId, PartnershipType type) {
        Family f = new Family();
        f.setTreeId(treeId);
        f.setPartnershipType(type);
        return f;
    }

    private Person require(UUID id) {
        return persons.findById(id).orElseThrow(() -> new NotFoundException("Person", id));
    }
}
