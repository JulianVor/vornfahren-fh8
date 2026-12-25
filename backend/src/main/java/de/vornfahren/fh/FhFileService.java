package de.vornfahren.fh;

import de.vornfahren.account.Access;
import de.vornfahren.common.web.BusinessRuleException;
import de.vornfahren.media.MediaService;
import de.vornfahren.tree.TreeDeleted;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.function.LongConsumer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.unit.DataSize;

/**
 * Bilder und Dokumente eines gespiegelten Projekts. Gespeichert wird nur, was das Projekt verknüpft; der Inhalt liegt
 * unter seiner Prüfsumme und damit nur einmal, auch wenn mehrere Konten dieselbe Datei haben. Die Prüfsumme bildet immer
 * der Server aus dem, was bei ihm ankommt: Sie zu kennen, gibt keinen Zugriff.
 */
@Service
public class FhFileService {

    /** So lange bleibt eine Datei, die das Projekt nicht mehr verknüpft (etwa nach dem Verschieben eines Ordners). */
    private static final int KEEP_DAYS = 30;
    private static final Duration ABANDONED = Duration.ofDays(1);

    /** @param size Größe des gespeicherten Stands, -1 wenn er fehlt, -2 wenn der Dateityp nicht angenommen wird */
    public record Linked(String path, long size, long modified) {
    }

    /**
     * @param free    so viele Bytes nimmt der Server von diesem Konto noch an
     * @param maxFile größte einzelne Datei in Bytes
     * @param files   alles, was das Projekt verknüpft
     */
    public record Listing(long free, long maxFile, List<Linked> files) {
    }

    private final JdbcClient jdbc;
    private final Access access;
    private final TransactionTemplate tx;
    private final Path root;
    private final long minFree;
    private final long perAccount;
    private final long perFile;
    /** Ablegen und Aufräumen nie gleichzeitig: sonst könnte eine eben abgelegte Datei als verwaist gelten. */
    private final Object storeLock = new Object();

    public FhFileService(JdbcClient jdbc, Access access, PlatformTransactionManager tm,
                         @Value("${vornfahren.storage.media-dir}") String mediaDir,
                         @Value("${vornfahren.storage.files.min-free}") DataSize minFree,
                         @Value("${vornfahren.storage.files.per-account}") DataSize perAccount,
                         @Value("${vornfahren.storage.files.per-file}") DataSize perFile) {
        this.jdbc = jdbc;
        this.access = access;
        this.tx = new TransactionTemplate(tm);
        this.root = Path.of(mediaDir).toAbsolutePath().normalize();
        this.minFree = minFree.toBytes();
        this.perAccount = perAccount.toBytes();
        this.perFile = perFile.toBytes();
    }

    public Listing list(UUID tree) {
        tx.executeWithoutResult(s -> jdbc.sql("DELETE FROM fh_files WHERE missing_since < now() - make_interval(days => :days)")
                .param("days", KEEP_DAYS).update());
        sweep();
        record Row(String path, long size, long modified, String sha) {
        }
        List<Linked> files = jdbc.sql("SELECT DISTINCT m.original_file_ref AS path, f.size, f.modified, f.sha256 FROM media m "
                        + "LEFT JOIN fh_files f ON f.tree_id = m.tree_id AND f.path = m.original_file_ref "
                        + "WHERE m.tree_id = :tree AND m.original_file_ref IS NOT NULL ORDER BY 1")
                .param("tree", tree)
                .query((rs, i) -> new Row(rs.getString("path"), rs.getLong("size"), rs.getLong("modified"), rs.getString("sha256")))
                .list().stream()
                .map(r -> {
                    if (MediaService.contentTypeOf(r.path()).isEmpty()) {
                        return new Linked(r.path(), -2, 0);
                    }
                    // nach einem Verlust der Ablage (sie wird nicht gesichert) gilt die Datei wieder als fehlend
                    boolean stored = r.sha() != null && Files.isRegularFile(blob(r.sha()));
                    return stored ? new Linked(r.path(), r.size(), r.modified()) : new Linked(r.path(), -1, 0);
                })
                .toList();
        long free = Math.min(perAccount - used(access.currentAccountId()), usableSpace() - minFree);
        return new Listing(Math.max(0, free), perFile, files);
    }

    /**
     * Nimmt eine verknüpfte Datei an.
     *
     * @param announced angekündigte Länge, -1 wenn unbekannt
     * @param received  erhält laufend, wie viele Bytes angekommen sind
     */
    public void store(UUID tree, String path, long modified, long announced, InputStream in, LongConsumer received) throws IOException {
        UUID account = access.currentAccountId();
        String type = MediaService.contentTypeOf(path).orElse(null);
        String refused = refusal(tree, account, path, type, announced);
        if (refused != null) {
            // Zu Ende lesen, sonst bricht die Verbindung ab, bevor die Meldung beim Plugin ankommt
            if (announced <= perFile) {
                in.transferTo(OutputStream.nullOutputStream());
            }
            throw new BusinessRuleException(refused);
        }
        Path temporary = root.resolve("blobs").resolve("tmp");
        Files.createDirectories(temporary);
        Path part = Files.createTempFile(temporary, "up-", ".part");
        try {
            MessageDigest digest = sha256();
            long size = 0;
            try (OutputStream out = Files.newOutputStream(part)) {
                byte[] chunk = new byte[64 * 1024];
                for (int n = in.read(chunk); n >= 0; n = in.read(chunk)) {
                    size += n;
                    if (size > perFile) {
                        throw new BusinessRuleException(tooBig());
                    }
                    out.write(chunk, 0, n);
                    digest.update(chunk, 0, n);
                    received.accept(size);
                }
            }
            if (announced >= 0 && size != announced) {
                throw new BusinessRuleException("Die Datei ist unvollständig angekommen.");
            }
            keep(tree, account, path, modified, type, HexFormat.of().formatHex(digest.digest()), size, part);
        } finally {
            Files.deleteIfExists(part);
        }
    }

    private String refusal(UUID tree, UUID account, String path, String type, long announced) {
        boolean linked = jdbc.sql("SELECT count(*) FROM media WHERE tree_id = :tree AND original_file_ref = :path")
                .param("tree", tree).param("path", path).query(Long.class).single() > 0;
        if (!linked) {
            return "Diese Datei ist im Projekt nicht verknüpft. Bitte zuerst synchronisieren.";
        }
        if (type == null) {
            return "Dieser Dateityp wird nicht angenommen.";
        }
        if (announced > perFile) {
            return tooBig();
        }
        if (usableSpace() - Math.max(0, announced) < minFree) {
            return "Auf dem Server ist nicht genug Platz frei.";
        }
        return used(account) >= perAccount ? accountFull() : null;
    }

    private void keep(UUID tree, UUID account, String path, long modified, String type, String sha, long size, Path part)
            throws IOException {
        synchronized (storeLock) {
            boolean counted = jdbc.sql("SELECT count(*) FROM fh_files f JOIN tree_owners o ON o.tree_id = f.tree_id "
                    + "WHERE o.account_id = :account AND f.sha256 = :sha").param("account", account).param("sha", sha)
                    .query(Long.class).single() > 0;
            if (!counted && used(account) + size > perAccount) {
                throw new BusinessRuleException(accountFull());
            }
            Path target = blob(sha);
            if (!Files.isRegularFile(target)) {
                Files.createDirectories(target.getParent());
                Files.move(part, target, StandardCopyOption.ATOMIC_MOVE);
            }
            tx.executeWithoutResult(s -> {
                jdbc.sql("INSERT INTO fh_files (tree_id, path, size, modified, sha256, content_type) "
                                + "VALUES (:tree, :path, :size, :modified, :sha, :type) ON CONFLICT (tree_id, path) DO UPDATE SET "
                                + "size = excluded.size, modified = excluded.modified, sha256 = excluded.sha256, "
                                + "content_type = excluded.content_type, missing_since = NULL")
                        .param("tree", tree).param("path", path).param("size", size).param("modified", modified)
                        .param("sha", sha).param("type", type).update();
                attach(tree, path);
            });
        }
    }

    /**
     * Nach dem Einlesen: die neu aufgebauten Medien wieder mit ihren Dateien verbinden und merken, welche Pfade das
     * Projekt nicht mehr kennt. Läuft in der Transaktion des Einlesens und löscht deshalb nichts.
     */
    void afterSync(UUID tree) {
        jdbc.sql("UPDATE fh_files f SET missing_since = CASE WHEN EXISTS (SELECT 1 FROM media m "
                        + "WHERE m.tree_id = f.tree_id AND m.original_file_ref = f.path) THEN NULL "
                        + "ELSE COALESCE(f.missing_since, now()) END WHERE f.tree_id = :tree")
                .param("tree", tree).update();
        attach(tree, null);
    }

    /** @param path nur dieser Pfad, null für alle */
    private void attach(UUID tree, String path) {
        jdbc.sql("UPDATE media m SET stored_file = 'blobs/' || substr(f.sha256, 1, 2) || '/' || f.sha256, "
                        + "content_type = f.content_type, file_size = f.size, sha256 = f.sha256, external_path = NULL "
                        + "FROM fh_files f WHERE m.tree_id = :tree AND f.tree_id = m.tree_id AND f.path = m.original_file_ref"
                        + (path == null ? "" : " AND f.path = :path"))
                .param("tree", tree).params(path == null ? java.util.Map.of() : java.util.Map.of("path", path)).update();
    }

    @TransactionalEventListener
    public void treeDeleted(TreeDeleted event) {
        sweep();
    }

    /** Löscht Dateien, die kein Stammbaum mehr braucht, und liegengebliebene halbe Übertragungen. */
    private void sweep() {
        synchronized (storeLock) {
            Set<String> needed = new HashSet<>(jdbc.sql("SELECT DISTINCT sha256 FROM fh_files").query(String.class).list());
            Instant old = Instant.now().minus(ABANDONED);
            // auch die Vorschaubilder: sie heißen wie ihr Original
            for (Path folder : List.of(root.resolve("blobs"), root.resolve("thumbs"))) {
                if (Files.isDirectory(folder)) {
                    deleteUnused(folder, needed, old);
                }
            }
        }
    }

    private static void deleteUnused(Path folder, Set<String> needed, Instant old) {
        try {
            Files.walkFileTree(folder, new SimpleFileVisitor<>() {
                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) throws IOException {
                    String name = file.getFileName().toString().toLowerCase(Locale.ROOT);
                    boolean unused = name.endsWith(".part") ? attributes.lastModifiedTime().toInstant().isBefore(old)
                            : !needed.contains(name.replaceFirst("\\.jpg$", ""));
                    if (unused) {
                        Files.deleteIfExists(file);
                    }
                    return FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Was das Konto belegt; dieselbe Datei in mehreren eigenen Stammbäumen zählt einmal. */
    private long used(UUID account) {
        return jdbc.sql("SELECT COALESCE(SUM(size), 0) FROM (SELECT DISTINCT f.sha256, f.size FROM fh_files f "
                + "JOIN tree_owners o ON o.tree_id = f.tree_id WHERE o.account_id = :account) own")
                .param("account", account).query(Long.class).single();
    }

    private long usableSpace() {
        try {
            Files.createDirectories(root);
            return Files.getFileStore(root).getUsableSpace();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private Path blob(String sha) {
        return root.resolve("blobs").resolve(sha.substring(0, 2)).resolve(sha);
    }

    private String tooBig() {
        return "Die Datei ist größer als " + DataSize.ofBytes(perFile).toMegabytes() + " MB und wird nicht angenommen.";
    }

    private String accountFull() {
        return "Ihr Speicherplatz auf dem Server ist aufgebraucht.";
    }

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
