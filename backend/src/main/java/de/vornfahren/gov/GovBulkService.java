package de.vornfahren.gov;

import de.vornfahren.common.web.BusinessRuleException;
import de.vornfahren.common.web.NotFoundException;
import de.vornfahren.gov.PlaceReviewService.BulkMode;
import de.vornfahren.gov.PlaceReviewService.ReviewStatus;
import jakarta.annotation.PreDestroy;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Prueft viele Orte in einem Durchlauf gegen den GOV (Hintergrundauftrag mit Fortschritt) und speichert das Ergebnis im
 * Arbeitsstand ({@link PlaceReviewService}). Standardmaessig nur ungepruefte Orte mit Ereignissen; entschiedene Orte werden
 * nie erneut bearbeitet. Im Modus AUDIT werden bestehende Verknuepfungen nur bewertet - an den Daten aendert sich nichts.
 * Zugeordnet wird nur bei eindeutigem Ergebnis; jeder Ort wird in einer eigenen Transaktion verarbeitet.
 */
@Service
public class GovBulkService {

    private static final Logger log = LoggerFactory.getLogger(GovBulkService.class);
    private static final int MAX_CONSECUTIVE_FAILURES = 3;
    private static final long PAUSE_MS = 120;

    /** matched: sicher zugeordnet (AUDIT: bestaetigt); ambiguous: zu pruefen (AUDIT: auffaellig). */
    public record JobView(UUID id, UUID treeId, BulkMode mode, String state, String message, int total, int processed, int matched,
                          int ambiguous, int notFound, int failed, int namesAdded, int affiliationsAdded, Instant startedAt,
                          Instant finishedAt) {
    }

    private static final class Job {
        final UUID id = UUID.randomUUID();
        final UUID treeId;
        final BulkMode mode;
        volatile String state = "RUNNING";
        volatile String message;
        volatile int total;
        volatile int processed;
        volatile int matched;
        volatile int ambiguous;
        volatile int notFound;
        volatile int failed;
        volatile int namesAdded;
        volatile int affiliationsAdded;
        volatile boolean cancel;
        final Instant startedAt = Instant.now();
        volatile Instant finishedAt;

        Job(UUID treeId, BulkMode mode) {
            this.treeId = treeId;
            this.mode = mode;
        }

        JobView view() {
            return new JobView(id, treeId, mode, state, message, total, processed, matched, ambiguous, notFound, failed, namesAdded,
                    affiliationsAdded, startedAt, finishedAt);
        }
    }

    private final GovService gov;
    private final GovMatcher matcher;
    private final GovImportService importer;
    private final GovEvidenceService evidence;
    private final PlaceReviewService review;
    private final TransactionTemplate tx;
    private final ExecutorService executor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "gov-bulk");
        t.setDaemon(true);
        return t;
    });
    private final Map<UUID, Job> jobs = new ConcurrentHashMap<>();
    private final Map<UUID, UUID> latestByTree = new ConcurrentHashMap<>();

    public GovBulkService(GovService gov, GovMatcher matcher, GovImportService importer, GovEvidenceService evidence,
                          PlaceReviewService review, PlatformTransactionManager tm) {
        this.gov = gov;
        this.matcher = matcher;
        this.importer = importer;
        this.evidence = evidence;
        this.review = review;
        this.tx = new TransactionTemplate(tm);
    }

    @PreDestroy
    void shutdown() {
        executor.shutdownNow();
    }

    public JobView start(UUID treeId, BulkMode mode) {
        if (!gov.isEnabled()) {
            throw new BusinessRuleException("Die GOV-Anbindung ist nicht aktiviert (vornfahren.gov.mode).");
        }
        UUID running = latestByTree.get(treeId);
        if (running != null && "RUNNING".equals(jobs.get(running).state)) {
            return jobs.get(running).view();
        }
        Job job = new Job(treeId, mode);
        List<UUID> ids = review.bulkCandidates(treeId, mode);
        job.total = ids == null ? 0 : ids.size();
        jobs.put(job.id, job);
        latestByTree.put(treeId, job.id);
        executor.submit(() -> run(job, ids == null ? List.of() : ids));
        return job.view();
    }

    /** Zu welchem Stammbaum ein Auftrag gehört (für die Zugriffsprüfung). */
    public java.util.Optional<UUID> treeOf(UUID jobId) {
        return java.util.Optional.ofNullable(jobs.get(jobId)).map(j -> j.treeId);
    }

    public JobView get(UUID id) {
        Job j = jobs.get(id);
        if (j == null) {
            throw new NotFoundException("GOV-Abgleich", id);
        }
        return j.view();
    }

    public JobView latest(UUID treeId) {
        UUID id = latestByTree.get(treeId);
        return id == null ? null : jobs.get(id).view();
    }

    public JobView cancel(UUID id) {
        Job j = jobs.get(id);
        if (j == null) {
            throw new NotFoundException("GOV-Abgleich", id);
        }
        j.cancel = true;
        return j.view();
    }

    // ------------------------------------------------------------------ Ausfuehrung

    private void run(Job job, List<UUID> ids) {
        int consecutiveFailures = 0;
        try {
            for (UUID placeId : ids) {
                if (job.cancel || Thread.currentThread().isInterrupted()) {
                    job.state = "CANCELLED";
                    job.message = "Abgebrochen. Bereits zugeordnete Orte bleiben erhalten.";
                    return;
                }
                try {
                    processOne(job, placeId);
                    consecutiveFailures = 0;
                } catch (GovUnavailableException e) {
                    job.failed++;
                    job.processed++;
                    if (++consecutiveFailures >= MAX_CONSECUTIVE_FAILURES) {
                        job.state = "FAILED";
                        job.message = "GOV ist nicht erreichbar (" + e.getMessage() + "). Der Abgleich wurde abgebrochen; bereits zugeordnete Orte bleiben erhalten. "
                                + "Sie können ihn später fortsetzen.";
                        return;
                    }
                } catch (RuntimeException e) {
                    log.warn("GOV-Abgleich fuer Ort {} fehlgeschlagen", placeId, e);
                    job.failed++;
                    job.processed++;
                }
                Thread.sleep(PAUSE_MS);
            }
            job.state = "DONE";
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            job.state = "CANCELLED";
        } finally {
            job.finishedAt = Instant.now();
        }
    }

    private void processOne(Job job, UUID placeId) {
        GovEvidenceService.Evidence own = evidence.evidence(placeId);
        GovMatcher.Match m = matcher.match(own.leaf(), own.parents(), true);
        tx.executeWithoutResult(s -> {
            if (!review.stillOpen(placeId, job.mode)) {
                return;   // inzwischen von Hand entschieden
            }
            if (job.mode == BulkMode.AUDIT) {
                audit(job, placeId, m);
                return;
            }
            switch (m.status()) {
                case MATCHED -> {
                    var r = importer.enrichPlace(placeId, m.govId());
                    review.recordCheck(placeId, ReviewStatus.AUTO_MATCHED, m.reason(), m.candidates(), false);
                    job.matched++;
                    job.namesAdded += r.namesAdded();
                    job.affiliationsAdded += r.affiliationsAdded();
                }
                case AMBIGUOUS -> {
                    review.recordCheck(placeId, ReviewStatus.AMBIGUOUS, m.reason(), m.candidates(), false);
                    job.ambiguous++;
                }
                case NOT_FOUND -> {
                    review.recordCheck(placeId, ReviewStatus.NOT_FOUND, m.reason(), List.of(), false);
                    job.notFound++;
                }
            }
        });
        job.processed++;
    }

    /** Bewertet eine bestehende Verknuepfung nach den aktuellen Regeln, ohne sie zu aendern. */
    private void audit(Job job, UUID placeId, GovMatcher.Match m) {
        String linked = review.linkedGovId(placeId);
        boolean confirmed = m.status() == GovMatcher.Status.MATCHED && m.govId().equals(linked);
        String reason = confirmed ? "Nach den aktuellen Regeln bestätigt."
                : "Nicht sicher: " + (m.status() == GovMatcher.Status.MATCHED ? "Die Regeln würden ein anderes Objekt wählen." : m.reason());
        review.recordCheck(placeId, ReviewStatus.AUTO_MATCHED, reason, m.candidates(), !confirmed);
        if (confirmed) {
            job.matched++;
        } else {
            job.ambiguous++;
        }
    }
}
