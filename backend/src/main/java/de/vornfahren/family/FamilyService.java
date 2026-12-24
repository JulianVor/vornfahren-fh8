package de.vornfahren.family;

import de.vornfahren.common.web.BusinessRuleException;
import de.vornfahren.common.web.NotFoundException;
import de.vornfahren.event.EventService;
import de.vornfahren.family.FamilyDtos.FamilyCreate;
import de.vornfahren.family.FamilyDtos.FamilyDto;
import de.vornfahren.family.FamilyDtos.FamilyUpdate;
import de.vornfahren.family.FamilyDtos.MemberDto;
import de.vornfahren.family.FamilyDtos.MemberInput;
import de.vornfahren.person.Person;
import de.vornfahren.person.PersonMapper;
import de.vornfahren.person.PersonRepository;
import de.vornfahren.tree.TreeRepository;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
public class FamilyService {

    static final int MAX_PARTNERS = 2;

    private final FamilyRepository families;
    private final PersonRepository persons;
    private final TreeRepository trees;
    private final LineageGuard guard;
    private final EventService eventService;

    public FamilyService(FamilyRepository families, PersonRepository persons, TreeRepository trees, LineageGuard guard,
                         EventService eventService) {
        this.families = families;
        this.persons = persons;
        this.trees = trees;
        this.guard = guard;
        this.eventService = eventService;
    }

    public FamilyDto create(FamilyCreate in) {
        trees.findById(in.treeId()).orElseThrow(() -> new NotFoundException("Stammbaum", in.treeId()));
        List<UUID> partnerIds = in.partnerIds() == null ? List.of() : in.partnerIds().stream().distinct().toList();
        List<UUID> childIds = in.childIds() == null ? List.of() : in.childIds().stream().distinct().toList();
        if (partnerIds.size() > MAX_PARTNERS) {
            throw new BusinessRuleException("Eine Familie hat höchstens zwei Partner.");
        }
        Family f = new Family();
        f.setTreeId(in.treeId());
        f.setPartnershipType(in.partnershipType() == null ? PartnershipType.UNKNOWN : in.partnershipType());
        f.setStatus(in.status() == null ? FamilyStatus.UNKNOWN : in.status());
        f.setNotes(blankToNull(in.notes()));
        int pos = 0;
        for (UUID pid : partnerIds) {
            requireInTree(pid, in.treeId());
            f.addMember(pid, MemberRole.PARTNER, null, pos++);
        }
        for (UUID cid : childIds) {
            requireInTree(cid, in.treeId());
            for (UUID pid : partnerIds) {
                guard.assertCanBeParent(pid, cid);
            }
            f.addMember(cid, MemberRole.CHILD, ChildRelation.BIRTH, childIds.indexOf(cid));
        }
        return toDto(families.save(f));
    }

    public FamilyDto update(UUID id, FamilyUpdate in) {
        Family f = require(id);
        if (in.partnershipType() != null) {
            f.setPartnershipType(in.partnershipType());
        }
        if (in.status() != null) {
            f.setStatus(in.status());
        }
        f.setNotes(blankToNull(in.notes()));
        return toDto(families.save(f));
    }

    public void delete(UUID id) {
        families.delete(require(id));
    }

    @Transactional(readOnly = true)
    public FamilyDto get(UUID id) {
        return toDto(require(id));
    }

    public FamilyDto addMember(UUID familyId, MemberInput in) {
        Family f = require(familyId);
        requireInTree(in.personId(), f.getTreeId());
        if (f.hasMember(in.personId())) {
            throw new BusinessRuleException("Diese Person gehört bereits zur Familie.");
        }
        if (in.role() == MemberRole.PARTNER) {
            if (f.partners().size() >= MAX_PARTNERS) {
                throw new BusinessRuleException("Eine Familie hat höchstens zwei Partner.");
            }
            for (FamilyMember c : f.children()) {
                guard.assertCanBeParent(in.personId(), c.getPersonId());
            }
            f.addMember(in.personId(), MemberRole.PARTNER, null, f.partners().size());
        } else {
            for (FamilyMember p : f.partners()) {
                guard.assertCanBeParent(p.getPersonId(), in.personId());
            }
            f.addMember(in.personId(), MemberRole.CHILD, in.childRelation(), f.children().size());
        }
        return toDto(families.save(f));
    }

    public FamilyDto updateChildRelation(UUID familyId, UUID personId, ChildRelation relation) {
        Family f = require(familyId);
        FamilyMember m = f.getMembers().stream()
                .filter(x -> x.getPersonId().equals(personId) && x.getRole() == MemberRole.CHILD).findFirst()
                .orElseThrow(() -> new NotFoundException("Kind in Familie", personId));
        m.setChildRelation(relation == null ? ChildRelation.BIRTH : relation);
        return toDto(families.save(f));
    }

    public FamilyDto removeMember(UUID familyId, UUID personId) {
        Family f = require(familyId);
        boolean removed = f.getMembers().removeIf(m -> m.getPersonId().equals(personId));
        if (!removed) {
            throw new NotFoundException("Familienmitglied", personId);
        }
        return toDto(families.save(f));
    }

    Family require(UUID id) {
        return families.findById(id).orElseThrow(() -> new NotFoundException("Familie", id));
    }

    private void requireInTree(UUID personId, UUID treeId) {
        Person p = persons.findById(personId).orElseThrow(() -> new NotFoundException("Person", personId));
        if (!p.getTreeId().equals(treeId)) {
            throw new BusinessRuleException("Die Person gehört zu einem anderen Stammbaum.");
        }
    }

    public FamilyDto toDto(Family f) {
        Set<UUID> ids = new HashSet<>();
        f.getMembers().forEach(m -> ids.add(m.getPersonId()));
        Map<UUID, Person> byId = persons.findAllById(ids).stream().collect(Collectors.toMap(Person::getId, Function.identity()));
        Function<FamilyMember, MemberDto> map = m -> new MemberDto(m.getId(), PersonMapper.toSummary(byId.get(m.getPersonId())),
                m.getRole(), m.getChildRelation(), m.getChildRelation() == null ? null : m.getChildRelation().label(), m.getPosition());
        List<MemberDto> partners = f.partners().stream().sorted(Comparator.comparingInt(FamilyMember::getPosition)).map(map).toList();
        List<MemberDto> children = f.children().stream().sorted(Comparator.comparingInt(FamilyMember::getPosition)).map(map).toList();
        return new FamilyDto(f.getId(), f.getTreeId(), f.getPartnershipType(), f.getPartnershipType().label(), f.getStatus(),
                f.getStatus().label(), f.getNotes(), partners, children, eventService.forFamily(f.getId()), f.getVersion());
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.strip();
    }
}
