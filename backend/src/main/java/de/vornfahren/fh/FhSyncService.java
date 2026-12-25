package de.vornfahren.fh;

import de.vornfahren.account.Access;
import de.vornfahren.association.EventParticipantService;
import de.vornfahren.common.web.BusinessRuleException;
import de.vornfahren.gedcom.GedcomImport;
import de.vornfahren.gedcom.GedcomImportRepository;
import de.vornfahren.gedcom.GedcomPersister;
import de.vornfahren.gedcom.ImportWarningRepository;
import de.vornfahren.gedcom.WarningCollector;
import de.vornfahren.tree.Tree;
import de.vornfahren.tree.TreeRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.IntConsumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Spiegelt ein Family-Historian-Projekt in einen Stammbaum. Family Historian ist fuehrend: Alles, was aus der Datei stammt,
 * wird in einer Transaktion geloescht und neu aufgebaut; schlaegt das fehl, bleibt der bisherige Stand. Erhalten bleiben
 * <ul>
 *   <li>der Stammbaum selbst und seine Nachnamen-Entscheidungen,</li>
 *   <li>die Orte mit GOV-Zuordnung und Pruefstand (wiedererkannt am Ortstext),</li>
 *   <li>die Kennungen der Personen (aus der FH-Datensatznummer abgeleitet) und damit Lesezeichen und Ausgangsperson,</li>
 *   <li>die gesendeten Bilder und Dokumente (wiedererkannt am Pfad).</li>
 * </ul>
 * Koordinaten stammen allein aus der Datei.
 */
@Service
public class FhSyncService {

    private static final Logger log = LoggerFactory.getLogger(FhSyncService.class);
    private static final int MAX_WARNINGS = 3000;
    /** Prozent des Einlesens: alter Stand geloescht, Datensaetze uebernommen, alles in die Datenbank geschrieben */
    private static final int WIPED = 5, PERSISTED = 85, WRITTEN = 93;
    private static final Pattern ROOT = Pattern.compile("(?m)^1 _ROOT @([^@]+)@");
    /** Reihenfolge wegen der Fremdschluessel; event_participants und Namen verschwinden mit Ereignissen bzw. Personen */
    private static final List<String> WIPE = List.of("events", "citations", "media", "families", "persons", "sources",
            "gedcom_raw_records", "gedcom_imports");

    /** @param version Pruefsumme der eingelesenen Datei; aendert sie sich, gibt es neue Daten */
    public record Mirror(UUID treeId, String treeName, String project, String sourcePath, Instant syncedAt, Instant fileModified,
                         int persons, int families, int events, String version) {
    }

    /** @param changed false, wenn die Datei dem letzten Stand entspricht und nichts neu aufgebaut wurde */
    public record SyncResult(boolean changed, Mirror mirror) {
    }

    private final JdbcClient jdbc;
    private final TreeRepository trees;
    private final GedcomImportRepository imports;
    private final ImportWarningRepository warningsRepo;
    private final GedcomPersister persister;
    private final EventParticipantService participants;
    private final TransactionTemplate tx;
    private final Access access;
    private final FhFileService files;
    private final Path workDir;
    private final ReentrantLock running = new ReentrantLock();

    @PersistenceContext
    private EntityManager em;

    public FhSyncService(JdbcClient jdbc, TreeRepository trees, GedcomImportRepository imports, ImportWarningRepository warningsRepo,
                         GedcomPersister persister, EventParticipantService participants, PlatformTransactionManager tm,
                         Access access, FhFileService files, @Value("${vornfahren.storage.import-dir}") String importDir) {
        this.access = access;
        this.files = files;
        this.jdbc = jdbc;
        this.trees = trees;
        this.imports = imports;
        this.warningsRepo = warningsRepo;
        this.persister = persister;
        this.participants = participants;
        this.tx = new TransactionTemplate(tm);
        this.workDir = Path.of(importDir).toAbsolutePath().normalize();
    }

    /** Die Spiegel der eigenen Stammbäume. */
    public List<Mirror> mirrors() {
        var mine = access.trees(access.currentAccountId());
        return allMirrors().stream().filter(m -> mine.contains(m.treeId())).toList();
    }

    private List<Mirror> allMirrors() {
        return jdbc.sql("SELECT m.*, t.name AS tree_name FROM fh_mirror m JOIN trees t ON t.id = m.tree_id ORDER BY m.synced_at DESC")
                .query((rs, i) -> new Mirror(rs.getObject("tree_id", UUID.class), rs.getString("tree_name"), rs.getString("project"),
                        rs.getString("source_path"), rs.getTimestamp("synced_at").toInstant(),
                        rs.getTimestamp("file_modified") == null ? null : rs.getTimestamp("file_modified").toInstant(),
                        rs.getInt("persons"), rs.getInt("families"), rs.getInt("events"), rs.getString("file_hash")))
                .list();
    }

    /** Der bisherige Spiegel dieses Projekts beim Synchronisierenden (angemeldet oder mit dem Schluessel des Plugins). */
    private Mirror known(String project) {
        var mine = access.trees(access.currentAccountId());
        return allMirrors().stream().filter(m -> m.project().equals(project)).filter(m -> mine.contains(m.treeId()))
                .findFirst().orElse(null);
    }

    /** Der Stammbaum, in den dieses Projekt beim anfragenden Konto gespiegelt ist. */
    UUID treeOf(String sourcePath) {
        Mirror mirror = known(projectName(sourcePath == null ? "" : sourcePath.strip().replaceAll("^\"|\"$", "")));
        if (mirror == null) {
            throw new BusinessRuleException("Dieses Projekt ist noch nicht synchronisiert. Bitte zuerst synchronisieren.");
        }
        return mirror.treeId();
    }

    /** Liest die Projektdatei selbst (Synchronisieren aus der Oberflaeche; FH muss dafuer nicht laufen). */
    public SyncResult syncFile(String sourcePath) {
        Path file = projectFile(sourcePath);
        if (!Files.isRegularFile(file)) {
            throw new BusinessRuleException("Die Projektdatei wurde nicht gefunden: " + file);
        }
        try {
            Instant modified = Files.getLastModifiedTime(file).toInstant();
            return sync(file.toString(), Files.readAllBytes(file), modified, percent -> { });
        } catch (IOException e) {
            throw new BusinessRuleException("Die Projektdatei konnte nicht gelesen werden: " + e.getMessage());
        }
    }

    /**
     * @param content  Inhalt der Projektdatei, wie vom Plugin gesendet oder selbst gelesen
     * @param progress erhält beim Einlesen, wie viele Prozent geschafft sind
     */
    public SyncResult sync(String sourcePath, byte[] content, Instant fileModified, IntConsumer progress) {
        // Der Pfad stammt vom Rechner des Absenders und wird nur als Text gelesen: der Server kann ein anderes System sein
        String source = sourcePath == null ? "" : sourcePath.strip().replaceAll("^\"|\"$", "");
        String project = projectName(source);
        String text = decode(content);
        check(text);
        progress.accept(0);
        if (!running.tryLock()) {
            throw new BusinessRuleException("Es läuft bereits eine Synchronisierung. Bitte einen Moment warten.");
        }
        try {
            String hash = sha256(content);
            Mirror known = known(project);
            if (known != null && hash.equals(known.version())) {
                jdbc.sql("UPDATE fh_mirror SET source_path = :path, synced_at = now() WHERE tree_id = :id")
                        .param("path", source).param("id", known.treeId()).update();
                return new SyncResult(false, mirror(known.treeId()));
            }
            Files.createDirectories(workDir);
            Path copy = Files.createTempFile(workDir, "fh-", ".ged");
            try {
                Files.write(copy, content);
                UUID treeId = tx.execute(s -> rebuild(known == null ? null : known.treeId(), project, source, copy,
                        text, hash, content.length, fileModified, progress));
                return new SyncResult(true, mirror(treeId));
            } finally {
                Files.deleteIfExists(copy);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } finally {
            running.unlock();
        }
    }

    private Mirror mirror(UUID treeId) {
        return allMirrors().stream().filter(m -> m.treeId().equals(treeId)).findFirst().orElseThrow();
    }

    private UUID rebuild(UUID existing, String project, String sourcePath, Path copy, String text, String hash, long size,
                         Instant fileModified, IntConsumer progress) {
        UUID treeId = existing;
        if (treeId == null) {
            Tree t = new Tree();
            t.setName(project.length() > 200 ? project.substring(0, 200) : project);
            treeId = trees.saveAndFlush(t).getId();
            access.grantOwner(treeId);
        }
        UUID tree = treeId;
        UUID rootBefore = jdbc.sql("SELECT root_person_id FROM trees WHERE id = :id").param("id", tree)
                .query((rs, i) -> rs.getObject("root_person_id", UUID.class)).list().stream().filter(java.util.Objects::nonNull)
                .findFirst().orElse(null);
        WIPE.forEach(table -> jdbc.sql("DELETE FROM " + table + " WHERE tree_id = :tree").param("tree", tree).update());
        progress.accept(WIPED);

        GedcomImport record = new GedcomImport();
        record.setTreeId(tree);
        record.setFileName(project + ".ged");
        record.setFileSize(size);
        record.setFileHash(hash);
        record.setSourceSystem("Family Historian");
        record.setStatus(GedcomImport.Status.CONFIRMED);
        record.setConfirmedAt(Instant.now());
        record = imports.saveAndFlush(record);

        WarningCollector warnings = new WarningCollector(record.getId(), MAX_WARNINGS);
        GedcomPersister.Counts counts;
        try {
            counts = persister.persist(copy, tree, record.getId(), warnings, xref -> personId(tree, xref),
                    (done, total) -> progress.accept(WIPED + (PERSISTED - WIPED) * done / Math.max(1, total)));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        progress.accept(PERSISTED);
        participants.syncFromImport(tree);
        warningsRepo.saveAll(warnings.toList());
        record.setPersonsCount(counts.persons);
        record.setFamiliesCount(counts.families);
        record.setEventsCount(counts.events);
        record.setSourcesCount(counts.sources);
        record.setMediaCount(counts.media);
        record.setPlacesCount(counts.places);
        em.flush();
        files.afterSync(tree);

        progress.accept(WRITTEN);
        applyCoordinates(tree, counts);
        removeUnusedPlaces(tree);
        restoreRoot(tree, rootBefore, text);
        jdbc.sql("INSERT INTO fh_mirror (tree_id, project, source_path, file_hash, file_modified, synced_at, persons, families, events) "
                        + "VALUES (:tree, :project, :path, :hash, :modified, now(), :persons, :families, :events) "
                        + "ON CONFLICT (tree_id) DO UPDATE SET source_path = excluded.source_path, file_hash = excluded.file_hash, "
                        + "file_modified = excluded.file_modified, synced_at = excluded.synced_at, persons = excluded.persons, "
                        + "families = excluded.families, events = excluded.events")
                .param("tree", tree).param("project", project).param("path", sourcePath).param("hash", hash)
                .param("modified", fileModified == null ? null : Timestamp.from(fileModified), java.sql.Types.TIMESTAMP)
                .param("persons", counts.persons).param("families", counts.families).param("events", counts.events).update();
        log.info("FH-Projekt „{}“ synchronisiert: {} Personen, {} Familien, {} Ereignisse", project, counts.persons, counts.families,
                counts.events);
        return tree;
    }

    /** Jeder Ort aus der Datei bekommt genau deren Koordinate, auch keine. */
    private void applyCoordinates(UUID tree, GedcomPersister.Counts counts) {
        jdbc.sql("UPDATE places SET latitude = NULL, longitude = NULL WHERE tree_id = :tree AND origin = 'GEDCOM_IMPORT'")
                .param("tree", tree).update();
        counts.coordinates.forEach((place, at) -> jdbc.sql("UPDATE places SET latitude = :lat, longitude = :lon WHERE id = :id")
                .param("lat", at.lat()).param("lon", at.lon()).param("id", place).update());
    }

    /** Orte, die in der Datei nicht mehr vorkommen; von den Blaettern der Hierarchie her. */
    private void removeUnusedPlaces(UUID tree) {
        int removed;
        do {
            removed = jdbc.sql("DELETE FROM places p WHERE p.tree_id = :tree AND p.origin = 'GEDCOM_IMPORT' "
                    + "AND NOT EXISTS (SELECT 1 FROM events e WHERE e.place_id = p.id) "
                    + "AND NOT EXISTS (SELECT 1 FROM place_affiliations a WHERE a.parent_place_id = p.id AND a.origin = 'GEDCOM_IMPORT')")
                    .param("tree", tree).update();
        } while (removed > 0);
    }

    /** Die bisher gewaehlte Wurzelperson, sonst die Wurzelperson aus Family Historian. */
    private void restoreRoot(UUID tree, UUID before, String text) {
        Matcher m = ROOT.matcher(text);
        UUID fromFile = m.find() ? personId(tree, m.group(1)) : null;
        for (UUID candidate : new UUID[] {before, fromFile}) {
            if (candidate != null && jdbc.sql("UPDATE trees SET root_person_id = :person WHERE id = :tree "
                    + "AND EXISTS (SELECT 1 FROM persons WHERE id = :person AND tree_id = :tree)")
                    .param("person", candidate).param("tree", tree).update() > 0) {
                return;
            }
        }
    }

    static UUID personId(UUID tree, String xref) {
        return UUID.nameUUIDFromBytes((tree + "|" + xref).getBytes(StandardCharsets.UTF_8));
    }

    /** Nur die Datendatei eines FH-Projekts: ...\Name.fh_data\Name.ged */
    private static Path projectFile(String sourcePath) {
        try {
            Path file = Path.of(sourcePath == null ? "" : sourcePath.strip().replaceAll("^\"|\"$", "")).normalize();
            Path folder = file.getParent();
            if (file.isAbsolute() && folder != null && folder.getFileName() != null
                    && folder.getFileName().toString().toLowerCase().endsWith(".fh_data")
                    && file.getFileName().toString().toLowerCase().endsWith(".ged")) {
                return file;
            }
        } catch (InvalidPathException e) {
            // faellt auf die Meldung darunter
        }
        throw notAProjectFile();
    }

    /** "Name" aus ...\Name.fh_data\Name.ged, gleich mit welchem Trennzeichen */
    private static String projectName(String path) {
        String[] parts = path.split("[\\\\/]+");
        if (parts.length < 2 || !parts[parts.length - 2].toLowerCase().endsWith(".fh_data")
                || !parts[parts.length - 1].toLowerCase().endsWith(".ged") || path.length() > 1000) {
            throw notAProjectFile();
        }
        return parts[parts.length - 1].replaceFirst("(?i)\\.ged$", "");
    }

    private static BusinessRuleException notAProjectFile() {
        return new BusinessRuleException("Erwartet wird die Datei eines Family-Historian-Projekts: …\\Projektname.fh_data\\Projektname.ged");
    }

    private static String decode(byte[] content) {
        boolean utf16 = content.length > 1 && ((content[0] == (byte) 0xFF && content[1] == (byte) 0xFE)
                || (content[0] == (byte) 0xFE && content[1] == (byte) 0xFF));
        Charset charset = utf16 ? StandardCharsets.UTF_16 : StandardCharsets.UTF_8;
        String text = new String(content, charset);
        return text.startsWith("\uFEFF") ? text.substring(1) : text;
    }

    private static void check(String text) {
        if (!text.startsWith("0 HEAD") || !text.substring(0, Math.min(text.length(), 500)).contains("1 SOUR FAMILY_HISTORIAN")) {
            throw new BusinessRuleException("Das ist keine Datei aus Family Historian.");
        }
        if (!text.stripTrailing().endsWith("0 TRLR")) {
            throw new BusinessRuleException("Die Datei ist unvollständig (vermutlich wird sie gerade gespeichert). Bitte erneut synchronisieren.");
        }
    }

    private static String sha256(byte[] content) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
