package de.vornfahren.tree;

import de.vornfahren.account.Access;
import de.vornfahren.account.Role;
import de.vornfahren.common.web.NotFoundException;
import de.vornfahren.event.EventRepository;
import de.vornfahren.family.FamilyRepository;
import de.vornfahren.gedcom.GedcomImport;
import de.vornfahren.gedcom.GedcomImportRepository;
import de.vornfahren.media.MediaRepository;
import de.vornfahren.person.PersonRepository;
import de.vornfahren.place.PlaceRepository;
import de.vornfahren.source.SourceRepository;
import de.vornfahren.tree.TreeDtos.TreeDto;
import de.vornfahren.tree.TreeDtos.TreeInput;
import de.vornfahren.tree.TreeDtos.TreeStats;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Sort;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
public class TreeService {

    private final TreeRepository trees;
    private final PersonRepository persons;
    private final FamilyRepository families;
    private final EventRepository events;
    private final SourceRepository sources;
    private final PlaceRepository places;
    private final MediaRepository media;
    private final GedcomImportRepository imports;
    private final Path mediaRoot;
    private final Access access;
    private final JdbcClient jdbc;

    public TreeService(TreeRepository trees, PersonRepository persons, FamilyRepository families, EventRepository events,
                       SourceRepository sources, PlaceRepository places, MediaRepository media, GedcomImportRepository imports,
                       Access access, JdbcClient jdbc, @Value("${vornfahren.storage.media-dir}") String mediaDir) {
        this.access = access;
        this.jdbc = jdbc;
        this.trees = trees;
        this.persons = persons;
        this.families = families;
        this.events = events;
        this.sources = sources;
        this.places = places;
        this.media = media;
        this.imports = imports;
        this.mediaRoot = Path.of(mediaDir).toAbsolutePath().normalize();
    }

    @Transactional(readOnly = true)
    public List<TreeDto> list() {
        var mine = access.memberships(access.currentAccountId());
        return trees.findAll(Sort.by("createdAt")).stream().filter(t -> mine.containsKey(t.getId()))
                .map(t -> toDto(t, false)).toList();
    }

    /** Gibt es überhaupt einen Stammbaum (gleich, wem er gehört)? */
    @Transactional(readOnly = true)
    public boolean isEmpty() {
        return trees.count() == 0;
    }

    @Transactional(readOnly = true)
    public TreeDto get(UUID id) {
        return toDto(require(id), true);
    }

    public TreeDto create(TreeInput in) {
        Tree t = new Tree();
        t.setName(in.name().strip());
        t.setDescription(blank(in.description()));
        Tree saved = trees.saveAndFlush(t);
        access.grantOwner(saved.getId());
        return toDto(saved, true);
    }

    public TreeDto update(UUID id, TreeInput in) {
        Tree t = require(id);
        t.setName(in.name().strip());
        t.setDescription(blank(in.description()));
        return toDto(trees.save(t), true);
    }

    public TreeDto setRootPerson(UUID id, UUID personId) {
        Tree t = require(id);
        if (personId != null && persons.findById(personId).filter(p -> p.getTreeId().equals(id)).isEmpty()) {
            throw new NotFoundException("Person im Stammbaum " + id, personId);
        }
        UUID account = access.currentAccountId();
        // Der Besitzer legt die Ausgangsperson des Stammbaums fest, ein Mitglied nur seine eigene
        if (access.memberships(account).get(id) != Role.MEMBER) {
            t.setRootPersonId(personId);
            personId = null;
        }
        if (account != null) {
            jdbc.sql("UPDATE tree_members SET root_person_id = :person WHERE tree_id = :tree AND account_id = :account")
                    .param("person", personId, java.sql.Types.OTHER).param("tree", id).param("account", account).update();
        }
        return toDto(trees.save(t), true);
    }

    /** Loescht den Stammbaum samt aller Daten (Fremdschluessel mit ON DELETE CASCADE) und der Dateien. */
    public void delete(UUID id) {
        Tree t = require(id);
        for (GedcomImport imp : imports.findByTreeIdOrderByCreatedAtDesc(id)) {
            if (imp.getStoredPath() != null) {
                try {
                    Files.deleteIfExists(Path.of(imp.getStoredPath()));
                } catch (IOException ignored) {
                    // best effort
                }
            }
        }
        trees.delete(t);
        trees.flush();
        deleteRecursively(mediaRoot.resolve(id.toString()));
    }

    private static void deleteRecursively(Path dir) {
        if (!Files.isDirectory(dir)) {
            return;
        }
        try (var walk = Files.walk(dir)) {
            walk.sorted(Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
        } catch (IOException ignored) {
            // best effort
        }
    }

    private Tree require(UUID id) {
        return trees.findById(id).orElseThrow(() -> new NotFoundException("Stammbaum", id));
    }

    private TreeDto toDto(Tree t, boolean withStats) {
        TreeStats stats = withStats ? new TreeStats(persons.countByTreeId(t.getId()), families.countByTreeId(t.getId()),
                events.countByTreeId(t.getId()), sources.countByTreeId(t.getId()), places.countByTreeId(t.getId()),
                media.countByTreeId(t.getId())) : null;
        UUID account = access.currentAccountId();
        UUID root = t.getRootPersonId();
        var own = account == null ? null : jdbc.sql("SELECT m.root_person_id FROM tree_members m JOIN persons p "
                        + "ON p.id = m.root_person_id AND p.tree_id = m.tree_id WHERE m.tree_id = :tree AND m.account_id = :account")
                .param("tree", t.getId()).param("account", account)
                .query((rs, i) -> rs.getObject("root_person_id", UUID.class)).optional().orElse(null);
        if (own != null) {
            root = own;
        }
        String rootName = root == null ? null
                : persons.findById(root).map(de.vornfahren.person.Person::getDisplayName).orElse(null);
        return new TreeDto(t.getId(), t.getName(), t.getDescription(), t.getCreatedAt(), stats, root, rootName,
                access.memberships(account).get(t.getId()));
    }

    private static String blank(String s) {
        return s == null || s.isBlank() ? null : s.strip();
    }
}
