package de.vornfahren.tree;

import de.vornfahren.common.web.NotFoundException;
import de.vornfahren.event.Event;
import de.vornfahren.event.EventRepository;
import de.vornfahren.event.EventType;
import de.vornfahren.family.Family;
import de.vornfahren.family.FamilyMember;
import de.vornfahren.family.FamilyRepository;
import de.vornfahren.family.MemberRole;
import de.vornfahren.media.MediaLinkRepository;
import de.vornfahren.media.MediaLink;
import de.vornfahren.person.Person;
import de.vornfahren.person.PersonRepository;
import de.vornfahren.tree.TreeDtos.GraphChild;
import de.vornfahren.tree.TreeDtos.GraphFamily;
import de.vornfahren.tree.TreeDtos.GraphPerson;
import de.vornfahren.tree.TreeDtos.TreeGraphDto;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Liefert nur die fuer eine Ansicht benoetigten Verwandtschaftsdaten (generationsweise nachgeladen,
 * je Generation eine Familien-Abfrage), damit der Stammbaum auch bei grossen Bestaenden schnell bleibt.
 */
@Service
@Transactional(readOnly = true)
public class TreeGraphService {

    public static final int MAX_GENERATIONS = 15;
    private static final int MAX_PERSONS = 1500;
    private static final int MAX_SELECTION = 200;

    private final PersonRepository persons;
    private final FamilyRepository families;
    private final EventRepository events;
    private final MediaLinkRepository mediaLinks;

    public TreeGraphService(PersonRepository persons, FamilyRepository families, EventRepository events,
                            MediaLinkRepository mediaLinks) {
        this.persons = persons;
        this.families = families;
        this.events = events;
        this.mediaLinks = mediaLinks;
    }

    private static final class Acc {
        final Set<UUID> personIds = new LinkedHashSet<>();
        final Map<UUID, Family> families = new LinkedHashMap<>();
        final Set<UUID> moreAncestors = new HashSet<>();
        final Set<UUID> moreDescendants = new HashSet<>();
        boolean truncated;
    }

    /** Vorfahren: Eltern, Grosseltern, ... bis zur angegebenen Generation. */
    public TreeGraphDto ancestors(UUID treeId, UUID personId, int generations) {
        Person root = requireInTree(treeId, personId);
        int gens = clamp(generations);
        Acc acc = new Acc();
        acc.personIds.add(root.getId());
        walkUp(acc, List.of(root.getId()), gens);
        return build(root.getId(), "ancestors", gens, acc);
    }

    /** Nachkommen einschliesslich der Partner. */
    public TreeGraphDto descendants(UUID treeId, UUID personId, int generations) {
        Person root = requireInTree(treeId, personId);
        int gens = clamp(generations);
        Acc acc = new Acc();
        acc.personIds.add(root.getId());
        walkDown(acc, List.of(root.getId()), gens);
        return build(root.getId(), "descendants", gens, acc);
    }

    /** Familienansicht: Eltern (mit Geschwistern), Partner und Kinder der Person. */
    public TreeGraphDto family(UUID treeId, UUID personId) {
        Person root = requireInTree(treeId, personId);
        Acc acc = new Acc();
        acc.personIds.add(root.getId());
        walkUp(acc, List.of(root.getId()), 1);
        // Geschwister: alle Kinder der Elternfamilien
        List<Family> parentFamilies = new ArrayList<>(acc.families.values());
        for (Family f : parentFamilies) {
            f.children().forEach(c -> acc.personIds.add(c.getPersonId()));
        }
        walkDown(acc, List.of(root.getId()), 1);
        // Eltern der Eltern nur als Hinweis
        Set<UUID> parentIds = parentFamilies.stream().flatMap(f -> f.partners().stream()).map(FamilyMember::getPersonId)
                .collect(Collectors.toSet());
        if (!parentIds.isEmpty()) {
            families.findFamiliesOfPersons(parentIds, MemberRole.CHILD).forEach(f ->
                    f.children().stream().map(FamilyMember::getPersonId).filter(parentIds::contains).forEach(acc.moreAncestors::add));
        }
        return build(root.getId(), "family", 1, acc);
    }

    /**
     * Genau die genannten Personen (z. B. ein Verwandtschaftsweg) und deren Eltern. Alles Weitere laedt die Ansicht erst beim
     * Aufklappen; hasMoreAncestors markiert die zusaetzlich geladenen Eltern, die selbst Eltern haben.
     */
    public TreeGraphDto selection(UUID treeId, List<UUID> personIds) {
        Set<UUID> ids = new LinkedHashSet<>(personIds);
        if (ids.isEmpty() || ids.size() > MAX_SELECTION) {
            throw new IllegalArgumentException("Es muessen 1 bis " + MAX_SELECTION + " Personen angegeben werden.");
        }
        ids.forEach(id -> requireInTree(treeId, id));
        Acc acc = new Acc();
        acc.personIds.addAll(ids);
        walkUp(acc, List.copyOf(ids), 1);
        return build(ids.iterator().next(), "selection", 1, acc);
    }

    // ------------------------------------------------------------------ Traversierung

    private void walkUp(Acc acc, List<UUID> start, int gens) {
        List<UUID> frontier = start;
        for (int g = 0; g <= gens && !frontier.isEmpty(); g++) {
            List<Family> fams = families.findFamiliesOfPersons(frontier, MemberRole.CHILD);
            if (g == gens) {
                // letzte Generation: nur Markierung "hat weitere Vorfahren"
                Set<UUID> last = new HashSet<>(frontier);
                fams.forEach(f -> f.children().forEach(c -> {
                    if (last.contains(c.getPersonId())) {
                        acc.moreAncestors.add(c.getPersonId());
                    }
                }));
                break;
            }
            List<UUID> next = new ArrayList<>();
            for (Family f : fams) {
                acc.families.putIfAbsent(f.getId(), f);
                for (FamilyMember m : f.partners()) {
                    if (acc.personIds.size() >= MAX_PERSONS) {
                        acc.truncated = true;
                        break;
                    }
                    if (acc.personIds.add(m.getPersonId())) {
                        next.add(m.getPersonId());
                    }
                }
            }
            frontier = next;
        }
    }

    private void walkDown(Acc acc, List<UUID> start, int gens) {
        List<UUID> frontier = start;
        for (int g = 0; g <= gens && !frontier.isEmpty(); g++) {
            List<Family> fams = families.findFamiliesOfPersons(frontier, MemberRole.PARTNER);
            List<UUID> next = new ArrayList<>();
            for (Family f : fams) {
                acc.families.putIfAbsent(f.getId(), f);
                f.partners().forEach(m -> acc.personIds.add(m.getPersonId()));
                if (g == gens) {
                    if (!f.children().isEmpty()) {
                        f.partners().forEach(m -> acc.moreDescendants.add(m.getPersonId()));
                    }
                    continue;
                }
                for (FamilyMember c : f.children()) {
                    if (acc.personIds.size() >= MAX_PERSONS) {
                        acc.truncated = true;
                        break;
                    }
                    if (acc.personIds.add(c.getPersonId())) {
                        next.add(c.getPersonId());
                    }
                }
            }
            frontier = next;
        }
    }

    // ------------------------------------------------------------------ Aufbau

    private TreeGraphDto build(UUID root, String mode, int gens, Acc acc) {
        Map<UUID, Person> byId = persons.findAllById(acc.personIds).stream().collect(Collectors.toMap(Person::getId, p -> p));
        Set<UUID> photoOwners = mediaLinks.findByPersonIdIn(acc.personIds).stream().filter(MediaLink::isPrimary)
                .map(MediaLink::getPersonId).collect(Collectors.toSet());

        // Zahl aller Kinder je Person (auch nicht geladener) - damit die Ansicht weiss, was sich aufklappen laesst
        Map<UUID, Set<UUID>> childrenByParent = new HashMap<>();
        if (!acc.personIds.isEmpty()) {
            for (Family f : families.findFamiliesOfPersons(acc.personIds, MemberRole.PARTNER)) {
                List<UUID> kids = f.children().stream().map(FamilyMember::getPersonId).toList();
                f.partners().stream().map(FamilyMember::getPersonId).filter(acc.personIds::contains)
                        .forEach(parent -> childrenByParent.computeIfAbsent(parent, k -> new HashSet<>()).addAll(kids));
            }
        }

        List<GraphPerson> people = new ArrayList<>();
        for (UUID id : acc.personIds) {
            Person p = byId.get(id);
            if (p == null) {
                continue;
            }
            people.add(new GraphPerson(p.getId(), p.getDisplayName(), p.getSex(), p.getBirthOriginal(), p.getBirthYearFrom(),
                    p.getBirthPlace(), p.getDeathOriginal(), p.getDeathYearFrom(), p.getDeathPlace(),
                    acc.moreAncestors.contains(id), acc.moreDescendants.contains(id), photoOwners.contains(id),
                    childrenByParent.getOrDefault(id, Set.of()).size()));
        }

        Map<UUID, Event> marriages = new HashMap<>();
        if (!acc.families.isEmpty()) {
            for (Event e : events.findByFamilyIds(acc.families.keySet())) {
                if (e.getType() == EventType.MARR) {
                    marriages.putIfAbsent(e.getFamilyId(), e);
                }
            }
        }
        List<GraphFamily> fams = new ArrayList<>();
        for (Family f : acc.families.values()) {
            List<UUID> partners = f.partners().stream().sorted(Comparator.comparingInt(FamilyMember::getPosition))
                    .map(FamilyMember::getPersonId).filter(acc.personIds::contains).toList();
            List<GraphChild> kids = f.children().stream().sorted(Comparator.comparingInt(FamilyMember::getPosition))
                    .filter(c -> acc.personIds.contains(c.getPersonId()))
                    .map(c -> new GraphChild(c.getPersonId(), c.getChildRelation())).toList();
            if (partners.isEmpty() && kids.isEmpty()) {
                continue;
            }
            Event m = marriages.get(f.getId());
            fams.add(new GraphFamily(f.getId(), partners, kids, f.getPartnershipType(), f.getStatus(),
                    m == null ? null : m.getDateOriginal(), m == null ? null : m.getPlaceOriginal()));
        }
        return new TreeGraphDto(root, mode, gens, acc.truncated, people, fams);
    }

    private Person requireInTree(UUID treeId, UUID personId) {
        Person p = persons.findById(personId).orElseThrow(() -> new NotFoundException("Person", personId));
        if (!p.getTreeId().equals(treeId)) {
            throw new NotFoundException("Person im Stammbaum " + treeId, personId);
        }
        return p;
    }

    private static int clamp(int g) {
        return Math.max(1, Math.min(g, MAX_GENERATIONS));
    }
}
