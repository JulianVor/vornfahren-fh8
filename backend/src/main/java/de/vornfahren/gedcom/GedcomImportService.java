package de.vornfahren.gedcom;

import de.vornfahren.common.web.BusinessRuleException;
import de.vornfahren.common.web.NotFoundException;
import de.vornfahren.common.web.PageDto;
import de.vornfahren.gedcom.GedcomAnalyzer.SamplePerson;
import de.vornfahren.gedcom.GedcomDtos.ImportCounts;
import de.vornfahren.gedcom.GedcomDtos.ImportDto;
import de.vornfahren.gedcom.GedcomDtos.PreviewDto;
import de.vornfahren.gedcom.GedcomDtos.WarningCounts;
import de.vornfahren.gedcom.GedcomDtos.WarningDto;
import de.vornfahren.gedcom.parser.GedcomNode;
import de.vornfahren.gedcom.parser.GedcomParser;
import de.vornfahren.tree.Tree;
import de.vornfahren.tree.TreeRepository;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;

/**
 * GEDCOM-Import in drei Schritten: hochladen + analysieren (Vorschau, noch keine Fachdaten), bestaetigen
 * (Uebernahme in einer Transaktion), optional verwerfen. Wiederholte Importe werden erkannt (gleiche Datei,
 * wahrscheinliche Duplikate) und brauchen eine ausdrueckliche Bestaetigung; es wird nie automatisch zusammengefuehrt.
 */
@Service
public class GedcomImportService {

    private static final Logger log = LoggerFactory.getLogger(GedcomImportService.class);
    private static final int MAX_WARNINGS = 3000;
    private static final int SAMPLE_SIZE = 20;

    private final GedcomImportRepository imports;
    private final ImportWarningRepository warningsRepo;
    private final TreeRepository trees;
    private final de.vornfahren.account.Access access;
    private final GedcomParser parser;
    private final GedcomAnalyzer analyzer;
    private final GedcomPersister persister;
    private final de.vornfahren.association.EventParticipantService participants;
    private final TransactionTemplate tx;
    private final TransactionTemplate txNew;
    private final Path importDir;

    public GedcomImportService(GedcomImportRepository imports, ImportWarningRepository warningsRepo, TreeRepository trees,
                               GedcomParser parser, GedcomAnalyzer analyzer, GedcomPersister persister,
                               PlatformTransactionManager tm, @Value("${vornfahren.storage.import-dir}") String importDir,
                              de.vornfahren.association.EventParticipantService participants, de.vornfahren.account.Access access) {
        this.access = access;
        this.participants = participants;
        this.imports = imports;
        this.warningsRepo = warningsRepo;
        this.trees = trees;
        this.parser = parser;
        this.analyzer = analyzer;
        this.persister = persister;
        this.tx = new TransactionTemplate(tm);
        this.txNew = new TransactionTemplate(tm);
        this.txNew.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.importDir = Path.of(importDir).toAbsolutePath().normalize();
    }

    // ------------------------------------------------------------------ Upload + Vorschau

    public ImportDto upload(UUID treeId, String newTreeName, MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new BusinessRuleException("Bitte eine GEDCOM-Datei auswählen.");
        }
        UUID resolvedTree = tx.execute(s -> {
            if (treeId != null) {
                trees.findById(treeId).orElseThrow(() -> new NotFoundException("Stammbaum", treeId));
                return treeId;
            }
            Tree t = new Tree();
            String name = newTreeName != null && !newTreeName.isBlank() ? newTreeName.strip() : baseName(file.getOriginalFilename());
            t.setName(name);
            UUID created = trees.saveAndFlush(t).getId();
            access.grantOwner(created);
            return created;
        });

        GedcomImport imp = tx.execute(s -> {
            GedcomImport i = new GedcomImport();
            i.setTreeId(resolvedTree);
            i.setFileName(cut(file.getOriginalFilename() == null ? "import.ged" : file.getOriginalFilename(), 500));
            i.setFileSize(file.getSize());
            i.setFileHash("pending");
            return imports.save(i);
        });

        Path stored = importDir.resolve(imp.getId() + ".ged");
        WarningCollector warnings = new WarningCollector(imp.getId(), MAX_WARNINGS);
        GedcomAnalyzer.Result result = null;
        GedcomParser.GedcomHeaderInfo header = null;
        String error = null;
        String hash = "unknown";
        try {
            Files.createDirectories(importDir);
            hash = storeStreaming(file, stored);
            header = parser.inspect(stored);
            if (!header.hasHead()) {
                error = "Keine gültige GEDCOM-Datei: Die Kopfzeile „0 HEAD“ fehlt.";
            } else {
                String v = header.version();
                if (v == null) {
                    warnings.warn("VERSION_UNKNOWN", "Die GEDCOM-Version ist nicht angegeben; die Datei wird als 5.5.1 gelesen.", null, null);
                } else if (v.startsWith("7")) {
                    warnings.warn("GEDCOM7_PARTIAL", "GEDCOM " + v + " wird noch nicht vollständig unterstützt. Bekannte Strukturen werden gelesen, "
                            + "unbekannte bleiben als Rohtext erhalten.", null, null);
                } else if (!v.startsWith("5.5")) {
                    warnings.warn("VERSION_UNSUPPORTED", "GEDCOM-Version " + v + " wird nicht ausdrücklich unterstützt (unterstützt: 5.5 und 5.5.1).", null, null);
                }
                if (header.declaredCharset() != null && !header.charsetName().equalsIgnoreCase(header.declaredCharset())) {
                    warnings.info("CHARSET", "Zeichensatz in der Datei: „" + header.declaredCharset() + "“, erkannt und gelesen als „"
                            + header.charsetName() + "“.", null, null);
                }
                final var h = header;
                result = tx.execute(s -> {
                    try {
                        return analyzer.analyze(stored, resolvedTree, warnings);
                    } catch (IOException e) {
                        throw new java.io.UncheckedIOException(e);
                    }
                });
                if (result != null && !result.anyRecord) {
                    error = "Die Datei enthält keine GEDCOM-Datensätze.";
                } else if (result != null && result.persons == 0 && result.families == 0) {
                    warnings.warn("NO_DATA", "Die Datei enthält weder Personen noch Familien.", null, null);
                }
                log.info("GEDCOM-Analyse {}: {} Personen, {} Familien ({})", imp.getId(), result == null ? 0 : result.persons,
                        result == null ? 0 : result.families, h.charsetName());
            }
        } catch (IOException | RuntimeException e) {
            log.warn("GEDCOM-Analyse fehlgeschlagen", e);
            error = "Die Datei konnte nicht gelesen werden: " + (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
        }

        final GedcomAnalyzer.Result res = result;
        final GedcomParser.GedcomHeaderInfo hd = header;
        final String err = error;
        final String fileHash = hash;
        return tx.execute(s -> {
            GedcomImport i = imports.findById(imp.getId()).orElseThrow();
            i.setStoredPath(stored.toString());
            i.setFileHash(fileHash);
            if (hd != null) {
                i.setCharset(hd.charsetName());
                i.setGedcomVersion(hd.version());
                i.setSourceSystem(cut(hd.sourceSystem(), 200));
            }
            if (res != null) {
                i.setPersonsCount(res.persons);
                i.setFamiliesCount(res.families);
                i.setEventsCount(res.events);
                i.setSourcesCount(res.sources);
                i.setMediaCount(res.media);
                i.setNotesCount(res.notes);
                i.setPlacesCount(res.places);
                i.setUnknownTagsCount(res.unknownTags);
                i.setProbableDuplicates(res.probableDuplicates);
                for (String name : res.duplicateNames) {
                    warnings.warn("PROBABLE_DUPLICATE", "„" + name + "“ ist (nach Name und Lebensdaten) vermutlich bereits im Stammbaum vorhanden. "
                            + "Es wird nichts automatisch zusammengeführt.", null, null);
                }
            }
            imports.findFirstByTreeIdAndFileHashAndStatusOrderByCreatedAtDesc(i.getTreeId(), fileHash, GedcomImport.Status.CONFIRMED)
                    .ifPresent(prev -> {
                        i.setDuplicateOfImportId(prev.getId());
                        warnings.warn("DUPLICATE_FILE", "Diese Datei wurde bereits am " + prev.getConfirmedAt()
                                + " in diesen Stammbaum importiert. Ein erneuter Import würde alle Personen doppelt anlegen.", null, null);
                    });
            if (err != null) {
                i.setStatus(GedcomImport.Status.FAILED);
                i.setErrorMessage(err);
                warnings.error("IMPORT_FAILED", err, null, null);
            }
            warningsRepo.saveAll(warnings.toList());
            return toDto(imports.save(i));
        });
    }

    private String storeStreaming(MultipartFile file, Path target) throws IOException {
        try (InputStream raw = file.getInputStream()) {
            MessageDigest sha = MessageDigest.getInstance("SHA-256");
            try (InputStream in = new DigestInputStream(raw, sha)) {
                Files.copy(in, target, StandardCopyOption.REPLACE_EXISTING);
            }
            return HexFormat.of().formatHex(sha.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    public ImportDto get(UUID id) {
        return tx.execute(s -> toDto(require(id)));
    }

    public List<ImportDto> list(UUID treeId) {
        return tx.execute(s -> imports.findByTreeIdOrderByCreatedAtDesc(treeId).stream().map(this::toDto).toList());
    }

    public PreviewDto preview(UUID id) {
        ImportDto dto = get(id);
        List<SamplePerson> sample = new ArrayList<>();
        GedcomImport imp = tx.execute(s -> require(id));
        if (imp.getStoredPath() != null && Files.exists(Path.of(imp.getStoredPath())) && imp.getStatus() != GedcomImport.Status.FAILED) {
            sample = samplePersons(Path.of(imp.getStoredPath()));
        }
        List<WarningDto> first = tx.execute(s -> warningsRepo.findByImportIdOrderBySortOrderAsc(id, PageRequest.of(0, 50)).stream()
                .map(GedcomImportService::toDto).toList());
        return new PreviewDto(dto, sample, first);
    }

    private static final class StopParsing extends RuntimeException {
        StopParsing() {
            super(null, null, false, false);
        }
    }

    private List<SamplePerson> samplePersons(Path file) {
        List<SamplePerson> out = new ArrayList<>();
        Map<String, String> noNotes = new HashMap<>();
        GedcomMapper mapper = new GedcomMapper(noNotes, (m, l) -> { });
        try {
            parser.parse(file, (GedcomNode rec) -> {
                if ("INDI".equals(rec.tag())) {
                    var p = mapper.person(rec);
                    var name = p.names().isEmpty() ? null : p.names().get(0);
                    String n = name == null ? "Unbekannt" : ((name.given() == null ? "" : name.given()) + " " + (name.surname() == null ? "" : name.surname())).strip();
                    String birth = p.events().stream().filter(e -> e.type() == de.vornfahren.event.EventType.BIRT)
                            .map(GedcomModel.Event::dateText).filter(java.util.Objects::nonNull).findFirst().orElse(null);
                    String death = p.events().stream().filter(e -> e.type() == de.vornfahren.event.EventType.DEAT)
                            .map(GedcomModel.Event::dateText).filter(java.util.Objects::nonNull).findFirst().orElse(null);
                    out.add(new SamplePerson(p.xref(), n.isEmpty() ? "Unbekannt" : n, birth, death));
                    if (out.size() >= SAMPLE_SIZE) {
                        throw new StopParsing();
                    }
                }
            });
        } catch (StopParsing ignored) {
            // genug Beispiele
        } catch (IOException | RuntimeException e) {
            log.warn("Beispielpersonen konnten nicht gelesen werden", e);
        }
        return out;
    }

    public PageDto<WarningDto> warnings(UUID id, ImportWarning.Severity severity, int page, int size) {
        return tx.execute(s -> {
            require(id);
            PageRequest pr = PageRequest.of(Math.max(page, 0), Math.min(Math.max(size, 1), 500));
            var result = severity == null ? warningsRepo.findByImportIdOrderBySortOrderAsc(id, pr)
                    : warningsRepo.findByImportIdAndSeverityOrderBySortOrderAsc(id, severity, pr);
            return PageDto.of(result, GedcomImportService::toDto);
        });
    }

    // ------------------------------------------------------------------ Bestaetigen / Verwerfen

    public ImportDto confirm(UUID id, boolean acknowledgeDuplicates) {
        GedcomImport imp = tx.execute(s -> require(id));
        if (imp.getStatus() != GedcomImport.Status.PREVIEW_READY) {
            throw new BusinessRuleException("Dieser Import kann nicht mehr bestätigt werden (Status: " + imp.getStatus() + ").");
        }
        if ((imp.getDuplicateOfImportId() != null || imp.getProbableDuplicates() > 0) && !acknowledgeDuplicates) {
            throw new BusinessRuleException(imp.getDuplicateOfImportId() != null
                    ? "Diese Datei wurde bereits in diesen Stammbaum importiert. Bitte bestätigen Sie ausdrücklich, dass sie erneut importiert werden soll – alle Personen würden doppelt angelegt."
                    : imp.getProbableDuplicates() + " Person(en) sind vermutlich bereits im Stammbaum vorhanden. Bitte bestätigen Sie ausdrücklich den Import (es wird nichts zusammengeführt) oder importieren Sie in einen neuen Stammbaum.");
        }
        Path file = Path.of(imp.getStoredPath());
        if (!Files.exists(file)) {
            throw new BusinessRuleException("Die hochgeladene Datei ist nicht mehr vorhanden. Bitte erneut hochladen.");
        }
        try {
            return tx.execute(s -> {
                GedcomImport i = require(id);
                long existing = warningsRepo.countByImportId(id);
                WarningCollector collector = new WarningCollector(id, MAX_WARNINGS);
                GedcomPersister.Counts counts;
                try {
                    counts = persister.persist(file, i.getTreeId(), id, collector);
                    participants.syncFromImport(i.getTreeId());
                } catch (IOException e) {
                    throw new java.io.UncheckedIOException(e);
                }
                List<ImportWarning> extra = collector.toList();
                for (int k = 0; k < extra.size(); k++) {
                    extra.get(k).setSortOrder((int) existing + k);
                }
                warningsRepo.saveAll(extra);
                i.setStatus(GedcomImport.Status.CONFIRMED);
                i.setConfirmedAt(java.time.Instant.now());
                i.setPersonsCount(counts.persons);
                i.setFamiliesCount(counts.families);
                i.setEventsCount(counts.events);
                i.setSourcesCount(counts.sources);
                i.setMediaCount(counts.media);
                i.setPlacesCount(counts.places);
                return toDto(imports.save(i));
            });
        } catch (RuntimeException e) {
            log.error("GEDCOM-Import {} fehlgeschlagen", id, e);
            String msg = "Der Import wurde abgebrochen, es wurden keine Daten übernommen: " + (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
            txNew.executeWithoutResult(s -> {
                GedcomImport i = require(id);
                i.setStatus(GedcomImport.Status.FAILED);
                i.setErrorMessage(msg);
                imports.save(i);
            });
            throw new BusinessRuleException(msg);
        }
    }

    public ImportDto cancel(UUID id) {
        GedcomImport imp = tx.execute(s -> require(id));
        if (imp.getStatus() == GedcomImport.Status.CONFIRMED) {
            throw new BusinessRuleException("Ein bereits übernommener Import kann nicht verworfen werden.");
        }
        if (imp.getStoredPath() != null) {
            try {
                Files.deleteIfExists(Path.of(imp.getStoredPath()));
            } catch (IOException e) {
                log.warn("Importdatei konnte nicht gelöscht werden", e);
            }
        }
        return tx.execute(s -> {
            GedcomImport i = require(id);
            i.setStatus(GedcomImport.Status.CANCELLED);
            i.setStoredPath(null);
            return toDto(imports.save(i));
        });
    }

    // ------------------------------------------------------------------ Hilfen

    private GedcomImport require(UUID id) {
        return imports.findById(id).orElseThrow(() -> new NotFoundException("Import", id));
    }

    private ImportDto toDto(GedcomImport i) {
        String treeName = trees.findById(i.getTreeId()).map(Tree::getName).orElse(null);
        boolean needsAck = i.getStatus() == GedcomImport.Status.PREVIEW_READY
                && (i.getDuplicateOfImportId() != null || i.getProbableDuplicates() > 0);
        WarningCounts wc = new WarningCounts(warningsRepo.countByImportIdAndSeverity(i.getId(), ImportWarning.Severity.INFO),
                warningsRepo.countByImportIdAndSeverity(i.getId(), ImportWarning.Severity.WARNING),
                warningsRepo.countByImportIdAndSeverity(i.getId(), ImportWarning.Severity.ERROR));
        return new ImportDto(i.getId(), i.getTreeId(), treeName, i.getStatus(), i.getFileName(), i.getFileSize(), i.getCharset(),
                i.getGedcomVersion(), i.getSourceSystem(),
                new ImportCounts(i.getPersonsCount(), i.getFamiliesCount(), i.getEventsCount(), i.getSourcesCount(), i.getMediaCount(),
                        i.getNotesCount(), i.getPlacesCount(), i.getUnknownTagsCount()),
                i.getProbableDuplicates(), i.getDuplicateOfImportId(), needsAck, i.getErrorMessage(), wc, i.getCreatedAt(),
                i.getConfirmedAt());
    }

    private static WarningDto toDto(ImportWarning w) {
        return new WarningDto(w.getSeverity(), w.getCode(), w.getMessage(), w.getLineNo(), w.getRecordXref());
    }

    private static String baseName(String filename) {
        if (filename == null || filename.isBlank()) {
            return "Importierter Stammbaum";
        }
        int i = filename.lastIndexOf('.');
        return i > 0 ? filename.substring(0, i) : filename;
    }

    private static String cut(String s, int max) {
        return s == null ? null : s.length() <= max ? s : s.substring(0, max);
    }
}
