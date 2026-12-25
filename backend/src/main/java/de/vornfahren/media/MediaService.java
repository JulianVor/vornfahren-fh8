package de.vornfahren.media;

import de.vornfahren.common.web.BusinessRuleException;
import de.vornfahren.common.web.NotFoundException;
import de.vornfahren.media.MediaDtos.MediaDto;
import de.vornfahren.person.PersonRepository;
import de.vornfahren.tree.TreeRepository;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

/** Fotos und Dokumente: Dateien liegen im Medienverzeichnis, Metadaten in der Datenbank. */
@Service
@Transactional
public class MediaService {

    /** Erlaubte Dateitypen (Endung -> Content-Type). Der Typ wird nie vom Client uebernommen. */
    private static final Map<String, String> TYPES = Map.ofEntries(
            Map.entry("jpg", "image/jpeg"), Map.entry("jpeg", "image/jpeg"), Map.entry("png", "image/png"),
            Map.entry("gif", "image/gif"), Map.entry("webp", "image/webp"), Map.entry("bmp", "image/bmp"),
            Map.entry("tif", "image/tiff"), Map.entry("tiff", "image/tiff"), Map.entry("pdf", "application/pdf"),
            Map.entry("txt", "text/plain"), Map.entry("csv", "text/csv"), Map.entry("rtf", "application/rtf"),
            Map.entry("doc", "application/msword"),
            Map.entry("docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document"),
            Map.entry("xls", "application/vnd.ms-excel"),
            Map.entry("xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"),
            Map.entry("ppt", "application/vnd.ms-powerpoint"),
            Map.entry("pptx", "application/vnd.openxmlformats-officedocument.presentationml.presentation"),
            Map.entry("odt", "application/vnd.oasis.opendocument.text"),
            Map.entry("ods", "application/vnd.oasis.opendocument.spreadsheet"),
            Map.entry("djvu", "image/vnd.djvu"));

    /** Der Content-Type zur Endung des Pfads; leer, wenn der Dateityp nicht angenommen wird. */
    public static Optional<String> contentTypeOf(String path) {
        return Optional.ofNullable(TYPES.get(extension(path)));
    }

    private final MediaRepository media;
    private final MediaLinkRepository links;
    private final TreeRepository trees;
    private final PersonRepository persons;
    private final Path root;

    public MediaService(MediaRepository media, MediaLinkRepository links, TreeRepository trees, PersonRepository persons,
                        @Value("${vornfahren.storage.media-dir}") String mediaDir) {
        this.media = media;
        this.links = links;
        this.trees = trees;
        this.persons = persons;
        this.root = Path.of(mediaDir).toAbsolutePath().normalize();
    }

    public MediaDto upload(UUID treeId, MultipartFile file, String title, UUID personId) {
        trees.findById(treeId).orElseThrow(() -> new NotFoundException("Stammbaum", treeId));
        Media m = new Media();
        m.setTreeId(treeId);
        m.setTitle(blank(title) != null ? title.strip() : stripExtension(file.getOriginalFilename()));
        m.setOriginalFileRef(file.getOriginalFilename());
        m = media.save(m);
        store(m, file);
        if (personId != null) {
            link(m.getId(), personId);
        }
        return toDto(m, links.findByMediaId(m.getId()).stream().anyMatch(MediaLink::isPrimary));
    }

    /** Datei zu einem Eintrag hochladen (z. B. wenn der Eintrag aus dem GEDCOM stammt und die Datei fehlt). */
    public MediaDto attachFile(UUID mediaId, MultipartFile file) {
        Media m = require(mediaId);
        deleteFile(m);
        store(m, file);
        return toDto(m, false);
    }

    private void store(Media m, MultipartFile file) {
        String ext = extension(file.getOriginalFilename());
        String type = TYPES.get(ext);
        if (type == null) {
            throw new BusinessRuleException("Dateityp nicht erlaubt. Erlaubt sind: " + String.join(", ", TYPES.keySet().stream().sorted().toList()) + ".");
        }
        try {
            Path dir = root.resolve(m.getTreeId().toString());
            Files.createDirectories(dir);
            String name = UUID.randomUUID() + "." + ext;
            Path target = dir.resolve(name).normalize();
            if (!target.startsWith(root)) {
                throw new BusinessRuleException("Ungültiger Dateiname.");
            }
            MessageDigest sha = MessageDigest.getInstance("SHA-256");
            try (InputStream in = new DigestInputStream(file.getInputStream(), sha)) {
                Files.copy(in, target, StandardCopyOption.REPLACE_EXISTING);
            }
            m.setStoredFile(m.getTreeId() + "/" + name);
            m.setContentType(type);
            m.setFileSize(Files.size(target));
            m.setSha256(HexFormat.of().formatHex(sha.digest()));
            media.save(m);
        } catch (IOException | java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException("Datei konnte nicht gespeichert werden", e);
        }
    }

    @Transactional(readOnly = true)
    public List<MediaDto> forPerson(UUID personId) {
        List<MediaLink> ls = links.findByPersonIdOrderBySortOrderAsc(personId);
        Map<UUID, Media> byId = media.findByIdIn(ls.stream().map(MediaLink::getMediaId).toList()).stream()
                .collect(Collectors.toMap(Media::getId, m -> m));
        return ls.stream().filter(l -> byId.containsKey(l.getMediaId())).map(l -> toDto(byId.get(l.getMediaId()), l.isPrimary())).toList();
    }

    public void link(UUID mediaId, UUID personId) {
        Media m = require(mediaId);
        var p = persons.findById(personId).orElseThrow(() -> new NotFoundException("Person", personId));
        if (!p.getTreeId().equals(m.getTreeId())) {
            throw new BusinessRuleException("Medium und Person gehören zu verschiedenen Stammbäumen.");
        }
        boolean exists = links.findByMediaId(mediaId).stream().anyMatch(l -> personId.equals(l.getPersonId()));
        if (!exists) {
            List<MediaLink> existing = links.findByPersonIdOrderBySortOrderAsc(personId);
            MediaLink l = new MediaLink();
            l.setMediaId(mediaId);
            l.setPersonId(personId);
            l.setSortOrder(existing.size());
            l.setPrimary(existing.isEmpty() && isImage(m));
            links.save(l);
        }
    }

    public void unlink(UUID mediaId, UUID personId) {
        links.findByMediaId(mediaId).stream().filter(l -> personId.equals(l.getPersonId())).forEach(links::delete);
    }

    public void setPrimary(UUID personId, UUID mediaId) {
        List<MediaLink> ls = links.findByPersonIdOrderBySortOrderAsc(personId);
        if (ls.stream().noneMatch(l -> l.getMediaId().equals(mediaId))) {
            throw new NotFoundException("Medium der Person", mediaId);
        }
        ls.forEach(l -> l.setPrimary(l.getMediaId().equals(mediaId)));
        links.saveAll(ls);
    }

    public void delete(UUID mediaId) {
        Media m = require(mediaId);
        deleteFile(m);
        media.delete(m);
    }

    /** Datei zum Ausliefern; leer, wenn nur ein Verweis aus dem GEDCOM existiert. */
    @Transactional(readOnly = true)
    public Optional<StoredFile> file(UUID mediaId) {
        Media m = require(mediaId);
        if (!m.hasFile()) {
            return Optional.empty();
        }
        Path p = m.getExternalPath() != null ? Path.of(m.getExternalPath()) : root.resolve(m.getStoredFile()).normalize();
        boolean allowed = m.getExternalPath() != null || p.startsWith(root);
        if (!allowed || !Files.isRegularFile(p)) {
            return Optional.empty();
        }
        return Optional.of(new StoredFile(new FileSystemResource(p), m.getContentType(), m.getTitle()));
    }


    /** Woraus eine Vorschau entsteht. */
    public record Picture(Path path, String sha256) {
    }

    @Transactional(readOnly = true)
    public Optional<Picture> thumbnailSource(UUID mediaId) {
        Media m = require(mediaId);
        if (!Thumbnails.readable(m.getContentType())) {
            return Optional.empty();
        }
        return file(mediaId).map(f -> {
            Path path = m.getExternalPath() != null ? Path.of(m.getExternalPath()) : root.resolve(m.getStoredFile()).normalize();
            return new Picture(path, m.getSha256());
        });
    }

    /** Ergebnis der Zuordnung eines Medienordners. */
    public record LinkResult(int withoutFile, int linked, int notFound, int unsupportedType, int ambiguousNames,
                             List<String> notFoundExamples) {
    }

    /**
     * Ordnet Medien-Eintraege ohne Datei (z. B. aus einem GEDCOM mit Pfaden eines anderen Rechners) Dateien eines
     * lokalen Ordners zu - ueber den Dateinamen (ohne Gross-/Kleinschreibung, Unterordner werden durchsucht).
     * Standard: die Dateien werden nur verknuepft (nicht kopiert, nie veraendert oder geloescht); optional kopieren.
     */
    public LinkResult linkFolder(UUID treeId, String folder, boolean copy) {
        trees.findById(treeId).orElseThrow(() -> new NotFoundException("Stammbaum", treeId));
        Path dir = Path.of(folder.strip()).toAbsolutePath().normalize();
        if (!Files.isDirectory(dir)) {
            throw new BusinessRuleException("Der Ordner existiert nicht oder ist nicht lesbar: " + dir);
        }
        Map<String, Path> byName = new java.util.HashMap<>();
        int ambiguous = 0;
        try (java.util.stream.Stream<Path> walk = Files.walk(dir, 8)) {
            for (Path p : (Iterable<Path>) walk.filter(Files::isRegularFile)::iterator) {
                if (byName.putIfAbsent(nameKey(p.getFileName().toString()), p) != null) {
                    ambiguous++;
                }
            }
        } catch (IOException e) {
            throw new BusinessRuleException("Der Ordner konnte nicht gelesen werden: " + e.getMessage());
        }
        List<Media> todo = media.findByTreeIdAndStoredFileIsNullAndExternalPathIsNull(treeId);
        int linked = 0;
        int notFound = 0;
        int unsupported = 0;
        List<String> examples = new java.util.ArrayList<>();
        for (Media m : todo) {
            String ref = m.getOriginalFileRef();
            String name = ref == null ? "" : ref.replace('\\', '/').substring(ref.replace('\\', '/').lastIndexOf('/') + 1);
            String ext = extension(name);
            Path src = name.isEmpty() ? null : byName.get(nameKey(name));
            if (src == null) {
                notFound++;
                if (examples.size() < 10) {
                    examples.add(name.isEmpty() ? "(ohne Dateiangabe)" : name);
                }
                continue;
            }
            String type = TYPES.get(ext);
            if (type == null) {
                unsupported++;
                continue;
            }
            try {
                if (copy) {
                    copyInto(m, src, ext, type);
                } else {
                    m.setExternalPath(src.toString());
                    m.setContentType(type);
                    m.setFileSize(Files.size(src));
                }
                media.save(m);
                linked++;
            } catch (IOException e) {
                notFound++;
            }
        }
        return new LinkResult(todo.size(), linked, notFound, unsupported, ambiguous, examples);
    }

    private void copyInto(Media m, Path src, String ext, String type) throws IOException {
        Path dir = root.resolve(m.getTreeId().toString());
        Files.createDirectories(dir);
        String stored = UUID.randomUUID() + "." + ext;
        Files.copy(src, dir.resolve(stored), StandardCopyOption.REPLACE_EXISTING);
        m.setStoredFile(m.getTreeId() + "/" + stored);
        m.setContentType(type);
        m.setFileSize(Files.size(dir.resolve(stored)));
    }

    private static String nameKey(String name) {
        return java.text.Normalizer.normalize(name, java.text.Normalizer.Form.NFC).toLowerCase(Locale.ROOT);
    }

    public record StoredFile(Resource resource, String contentType, String title) {
    }

    private void deleteFile(Media m) {
        if (m.hasFile()) {
            if (m.getStoredFile() != null) {
                try {
                    Path p = root.resolve(m.getStoredFile()).normalize();
                    // Dateien aus Family Historian teilen sich mehrere Eintraege; sie raeumt FhFileService auf
                    if (p.startsWith(root) && !p.startsWith(root.resolve("blobs"))) {
                        Files.deleteIfExists(p);
                    }
                } catch (IOException ignored) {
                    // Datei bleibt ggf. verwaist; Datenbankzustand hat Vorrang
                }
            }
            // verknuepfte Originaldateien ausserhalb der Anwendung werden nie geloescht
            m.setExternalPath(null);
            m.setStoredFile(null);
            m.setContentType(null);
            m.setFileSize(null);
            m.setSha256(null);
        }
    }

    private Media require(UUID id) {
        return media.findById(id).orElseThrow(() -> new NotFoundException("Medium", id));
    }

    private MediaDto toDto(Media m, boolean primary) {
        return MediaMapper.toDto(m, primary);
    }

    private static boolean isImage(Media m) {
        return m.getContentType() != null && m.getContentType().startsWith("image/");
    }

    private static String extension(String filename) {
        if (filename == null || !filename.contains(".")) {
            return "";
        }
        return filename.substring(filename.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
    }

    private static String stripExtension(String filename) {
        if (filename == null) {
            return null;
        }
        int i = filename.lastIndexOf('.');
        return i > 0 ? filename.substring(0, i) : filename;
    }

    private static String blank(String s) {
        return s == null || s.isBlank() ? null : s;
    }
}
