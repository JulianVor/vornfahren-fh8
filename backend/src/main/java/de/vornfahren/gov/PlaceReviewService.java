package de.vornfahren.gov;

import de.vornfahren.common.web.BusinessRuleException;
import de.vornfahren.common.web.NotFoundException;
import de.vornfahren.common.web.PageDto;
import de.vornfahren.gov.GovMatcher.Candidate;
import de.vornfahren.gov.GovMatcher.Match;
import de.vornfahren.place.Place;
import de.vornfahren.place.PlaceContextService;
import de.vornfahren.place.PlaceRepository;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * Arbeitsliste der GOV-Zuordnung: gespeicherter Stand je eigenem Ort (nicht fuer vom GOV angelegte Verwaltungsebenen) und
 * die Entscheidungen dazu. Jede Entscheidung bleibt erhalten und kann einmal zurueckgenommen werden.
 */
@Service
@Transactional
public class PlaceReviewService {

    public enum ReviewStatus { UNCHECKED, AMBIGUOUS, NOT_FOUND, AUTO_MATCHED, CONFIRMED, NO_GOV, NOT_A_PLACE, DEFERRED }

    /** Reiter der Arbeitsliste. */
    public enum Tab { AMBIGUOUS, NOT_FOUND, UNCHECKED, CONTROL, DEFERRED, DONE }

    public enum Action { LINK, CONFIRM, UNLINK, NO_GOV, NOT_A_PLACE, DEFER, REOPEN }

    /** Welche Orte ein Sammelabgleich bearbeitet. */
    public enum BulkMode { NEW, RETRY_NOT_FOUND, RECHECK_OPEN, AUDIT }

    public record ReviewItem(UUID placeId, String name, String path, List<String> originalTexts, int eventCount, ReviewStatus status,
                             Tab tab, boolean flagged, String reason, String linkedGovId, String linkedLabel,
                             List<Candidate> candidates, boolean canUndo) {
    }

    /**
     * @param totalPlaces eigene Orte mit Ereignissen
     * @param done        davon erledigt (entschieden oder unauffaellig automatisch zugeordnet)
     * @param openEvents  Ereignisse an noch offenen bzw. auffaelligen Orten
     */
    public record Summary(int totalPlaces, int done, int openEvents, int flagged, Map<Tab, Integer> counts) {
    }

    private record Row(ReviewStatus status, String reason, String candidates, boolean flagged, ReviewStatus previousStatus,
                       String previousGovId, boolean previousFlagged) {
    }

    private record Listed(UUID placeId, String name, int events, Tab tab) {
    }

    /** Eigene Orte eines Stammbaums, die in die Arbeitsliste gehoeren, mit Reiter und Ereigniszahl. */
    private static final String WORK = """
            WITH ev AS (SELECT place_id, count(*) AS n FROM events WHERE tree_id = :tree AND place_id IS NOT NULL GROUP BY place_id),
            work AS (
              SELECT p.id, COALESCE(ev.n, 0) AS events, COALESCE(r.flagged, false) AS flagged,
                     COALESCE((SELECT n.name FROM place_names n WHERE n.place_id = p.id AND n.origin <> 'GOV' ORDER BY n.id LIMIT 1), '') AS name,
                     CASE
                       WHEN r.status = 'AMBIGUOUS' THEN 'AMBIGUOUS'
                       WHEN r.status = 'NOT_FOUND' THEN 'NOT_FOUND'
                       WHEN r.status = 'AUTO_MATCHED' THEN 'CONTROL'
                       WHEN r.status = 'DEFERRED' THEN 'DEFERRED'
                       WHEN r.status IN ('CONFIRMED', 'NO_GOV', 'NOT_A_PLACE') THEN 'DONE'
                       WHEN l.place_id IS NOT NULL THEN 'CONTROL'
                       ELSE 'UNCHECKED'
                     END AS tab
              FROM places p
              LEFT JOIN ev ON ev.place_id = p.id
              LEFT JOIN place_review r ON r.place_id = p.id
              LEFT JOIN (SELECT DISTINCT place_id FROM place_external_identifiers WHERE system = 'GOV') l ON l.place_id = p.id
              WHERE p.tree_id = :tree AND p.origin <> 'GOV' AND (ev.n IS NOT NULL OR r.place_id IS NOT NULL OR l.place_id IS NOT NULL)
            )
            """;

    private final JdbcClient jdbc;
    private final PlaceRepository places;
    private final PlaceContextService contexts;
    private final GovEvidenceService evidence;
    private final GovMatcher matcher;
    private final GovImportService importer;
    private final GovUndoService undo;
    private final JsonMapper json;

    public PlaceReviewService(JdbcClient jdbc, PlaceRepository places, PlaceContextService contexts, GovEvidenceService evidence,
                              GovMatcher matcher, GovImportService importer, GovUndoService undo, JsonMapper json) {
        this.jdbc = jdbc;
        this.places = places;
        this.contexts = contexts;
        this.evidence = evidence;
        this.matcher = matcher;
        this.importer = importer;
        this.undo = undo;
        this.json = json;
    }

    // ------------------------------------------------------------------ Lesen

    @Transactional(readOnly = true)
    public Summary summary(UUID treeId) {
        Map<Tab, Integer> counts = new EnumMap<>(Tab.class);
        Arrays.stream(Tab.values()).forEach(t -> counts.put(t, 0));
        jdbc.sql(WORK + "SELECT tab, count(*) AS n FROM work GROUP BY tab").param("tree", treeId)
                .query((rs, i) -> Map.entry(Tab.valueOf(rs.getString("tab")), rs.getInt("n"))).list()
                .forEach(e -> counts.put(e.getKey(), e.getValue()));
        String done = "(tab = 'DONE' OR (tab = 'CONTROL' AND NOT flagged))";
        return jdbc.sql(WORK + "SELECT count(*) FILTER (WHERE events > 0) AS total, count(*) FILTER (WHERE events > 0 AND " + done + ") AS done, "
                        + "COALESCE(sum(events) FILTER (WHERE NOT " + done + "), 0) AS open_events, count(*) FILTER (WHERE tab = 'CONTROL' AND flagged) AS flagged FROM work")
                .param("tree", treeId)
                .query((rs, i) -> new Summary(rs.getInt("total"), rs.getInt("done"), rs.getInt("open_events"), rs.getInt("flagged"), counts))
                .single();
    }

    @Transactional(readOnly = true)
    public PageDto<ReviewItem> list(UUID treeId, Tab tab, String q, int page, int size) {
        String filter = " FROM work w WHERE w.tab = :tab";
        boolean search = q != null && !q.isBlank();
        if (search) {
            filter += " AND (EXISTS (SELECT 1 FROM place_names n WHERE n.place_id = w.id AND n.name ILIKE :q) "
                    + "OR EXISTS (SELECT 1 FROM events e WHERE e.place_id = w.id AND e.place_original ILIKE :q))";
        }
        var count = jdbc.sql(WORK + "SELECT count(*)" + filter).param("tree", treeId).param("tab", tab.name());
        var select = jdbc.sql(WORK + "SELECT w.id, w.name, w.events, w.tab" + filter
                        + " ORDER BY w.flagged DESC, w.events DESC, lower(w.name), w.id LIMIT :limit OFFSET :offset")
                .param("tree", treeId).param("tab", tab.name()).param("limit", size).param("offset", (long) page * size);
        if (search) {
            count = count.param("q", "%" + q.strip() + "%");
            select = select.param("q", "%" + q.strip() + "%");
        }
        long total = count.query(Long.class).single();
        List<ReviewItem> items = select.query((rs, i) -> listed(rs)).list().stream().map(this::item).toList();
        return new PageDto<>(items, page, size, total, (int) Math.ceil(total / (double) size));
    }

    @Transactional(readOnly = true)
    public ReviewItem get(UUID placeId) {
        Place p = place(placeId);
        Listed l = jdbc.sql(WORK + "SELECT w.id, w.name, w.events, w.tab FROM work w WHERE w.id = :place")
                .param("tree", p.getTreeId()).param("place", placeId).query((rs, i) -> listed(rs)).optional()
                .orElseGet(() -> new Listed(placeId, "", 0, Tab.UNCHECKED));
        return item(l);
    }

    private static Listed listed(ResultSet rs) throws SQLException {
        return new Listed(rs.getObject("id", UUID.class), rs.getString("name"), rs.getInt("events"), Tab.valueOf(rs.getString("tab")));
    }

    private ReviewItem item(Listed l) {
        var own = evidence.evidence(l.placeId());
        Row row = find(l.placeId()).orElse(null);
        String linked = linkedGovId(l.placeId());
        List<String> originals = jdbc.sql("SELECT place_original FROM events WHERE place_id = :place AND place_original IS NOT NULL "
                        + "GROUP BY place_original ORDER BY count(*) DESC, place_original LIMIT 5")
                .param("place", l.placeId()).query(String.class).list();
        ReviewStatus status = row != null ? row.status() : linked != null ? ReviewStatus.AUTO_MATCHED : ReviewStatus.UNCHECKED;
        return new ReviewItem(l.placeId(), own.leaf(), own.path(), originals, l.events(), status, l.tab(), row != null && row.flagged(),
                row == null ? null : row.reason(), linked, linked == null ? null : contexts.context(l.placeId(), null, null).modernLabel(),
                row == null ? List.of() : read(row.candidates()), row != null && row.previousStatus() != null);
    }

    /** Kandidaten neu ermitteln (optional unter anderem Namen); es wird nichts zugeordnet. */
    public Match candidates(UUID placeId, String otherName) {
        var own = evidence.evidence(placeId);
        boolean ownName = otherName == null || otherName.isBlank();
        Match m = matcher.match(ownName ? own.leaf() : otherName.strip(), own.parents(), true);
        if (ownName) {
            jdbc.sql("UPDATE place_review SET candidates = :c, rules_version = :v, checked_at = now() WHERE place_id = :place")
                    .param("c", write(m.candidates())).param("v", GovMatcher.RULES_VERSION).param("place", placeId).update();
        }
        return m;
    }

    // ------------------------------------------------------------------ Entscheidungen

    public ReviewItem decide(UUID placeId, Action action, String govId) {
        Place p = place(placeId);
        if (p.getOrigin() == de.vornfahren.place.PlaceEnums.Origin.GOV) {
            throw new BusinessRuleException("Vom GOV angelegte Verwaltungsebenen gehören nicht zur Arbeitsliste.");
        }
        Row old = find(placeId).orElse(null);
        String linked = linkedGovId(placeId);
        if (action == Action.REOPEN) {
            reopen(p, old, linked);
            return get(placeId);
        }
        ReviewStatus before = old != null ? old.status() : linked != null ? ReviewStatus.AUTO_MATCHED : ReviewStatus.UNCHECKED;
        boolean beforeFlagged = old != null && old.flagged();
        ReviewStatus after;
        String reason = null;
        switch (action) {
            case LINK -> {
                if (govId == null || govId.isBlank()) {
                    throw new BusinessRuleException("Bitte ein GOV-Objekt wählen.");
                }
                if (linked != null && !linked.equals(govId.strip())) {
                    undo.undo(p.getTreeId(), placeId);
                }
                if (!govId.strip().equals(linked)) {
                    importer.enrichPlace(placeId, govId.strip());
                }
                after = ReviewStatus.CONFIRMED;
            }
            case CONFIRM -> {
                if (linked == null) {
                    throw new BusinessRuleException("Der Ort ist mit keinem GOV-Objekt verknüpft.");
                }
                after = ReviewStatus.CONFIRMED;
            }
            case UNLINK -> {
                if (linked == null) {
                    throw new BusinessRuleException("Der Ort ist mit keinem GOV-Objekt verknüpft.");
                }
                undo.undo(p.getTreeId(), placeId);
                after = ReviewStatus.AMBIGUOUS;
                reason = "Zuordnung verworfen – bitte neu wählen.";
            }
            default -> {
                if (linked != null) {
                    undo.undo(p.getTreeId(), placeId);
                }
                after = switch (action) {
                    case NO_GOV -> ReviewStatus.NO_GOV;
                    case NOT_A_PLACE -> ReviewStatus.NOT_A_PLACE;
                    case DEFER -> ReviewStatus.DEFERRED;
                    default -> throw new IllegalStateException(action.name());
                };
            }
        }
        ensureRow(placeId, p.getTreeId());
        jdbc.sql("UPDATE place_review SET status = :status, reason = COALESCE(:reason, reason), flagged = false, decided_at = now(), "
                        + "previous_status = :prev, previous_gov_id = :prevGov, previous_flagged = :prevFlag WHERE place_id = :place")
                .param("status", after.name()).param("reason", reason, java.sql.Types.VARCHAR).param("prev", before.name())
                .param("prevGov", linked, java.sql.Types.VARCHAR).param("prevFlag", beforeFlagged).param("place", placeId).update();
        return get(placeId);
    }

    private void reopen(Place p, Row old, String linked) {
        if (old == null || old.previousStatus() == null) {
            throw new BusinessRuleException("Für diesen Ort gibt es nichts rückgängig zu machen.");
        }
        String target = old.previousGovId();
        if (linked != null && !linked.equals(target)) {
            undo.undo(p.getTreeId(), p.getId());
        }
        if (target != null && !target.equals(linked)) {
            importer.enrichPlace(p.getId(), target);
        }
        if (old.previousStatus() == ReviewStatus.UNCHECKED) {
            jdbc.sql("DELETE FROM place_review WHERE place_id = :place").param("place", p.getId()).update();
        } else {
            jdbc.sql("UPDATE place_review SET status = :status, flagged = :flag, previous_status = NULL, previous_gov_id = NULL, decided_at = NULL "
                            + "WHERE place_id = :place")
                    .param("status", old.previousStatus().name()).param("flag", old.previousFlagged()).param("place", p.getId()).update();
        }
    }

    /** Von einer anderen Stelle (Ortsseite) uebernommen: gilt als bestaetigt. */
    public void markConfirmed(UUID placeId) {
        Place p = place(placeId);
        if (p.getOrigin() == de.vornfahren.place.PlaceEnums.Origin.GOV) {
            return;
        }
        ensureRow(placeId, p.getTreeId());
        jdbc.sql("UPDATE place_review SET status = 'CONFIRMED', flagged = false, decided_at = now(), previous_status = NULL, previous_gov_id = NULL "
                + "WHERE place_id = :place").param("place", placeId).update();
    }

    /** Alle auffaelligen automatischen Zuordnungen loesen: die Orte gelten danach als mehrdeutig. */
    public int unlinkFlagged(UUID treeId) {
        List<UUID> ids = jdbc.sql("SELECT place_id FROM place_review WHERE tree_id = :tree AND status = 'AUTO_MATCHED' AND flagged")
                .param("tree", treeId).query(UUID.class).list();
        for (UUID id : ids) {
            undo.undo(treeId, id);
            jdbc.sql("UPDATE place_review SET status = 'AMBIGUOUS', flagged = false, previous_status = NULL, previous_gov_id = NULL WHERE place_id = :place")
                    .param("place", id).update();
        }
        return ids.size();
    }

    // ------------------------------------------------------------------ Sammelabgleich

    @Transactional(readOnly = true)
    public List<UUID> bulkCandidates(UUID treeId, BulkMode mode) {
        String where = switch (mode) {
            case NEW -> "w.tab = 'UNCHECKED' AND w.events > 0";
            case RETRY_NOT_FOUND -> "w.tab = 'NOT_FOUND'";
            // offene Ergebnisse aelterer Regeln; von Hand verworfene Zuordnungen bleiben unangetastet
            case RECHECK_OPEN -> "w.tab IN ('AMBIGUOUS', 'NOT_FOUND') AND EXISTS (SELECT 1 FROM place_review o WHERE o.place_id = w.id "
                    + "AND o.decided_at IS NULL AND o.rules_version < " + GovMatcher.RULES_VERSION + ")";
            case AUDIT -> "w.tab = 'CONTROL'";
        };
        return jdbc.sql(WORK + "SELECT w.id FROM work w WHERE " + where + " ORDER BY w.events DESC, w.id").param("tree", treeId)
                .query(UUID.class).list();
    }

    /** Wird der Ort noch so bearbeitet wie beim Start? (Entscheidungen waehrend des Laufs haben Vorrang.) */
    @Transactional(readOnly = true)
    public boolean stillOpen(UUID placeId, BulkMode mode) {
        Row row = find(placeId).orElse(null);
        return switch (mode) {
            case NEW -> row == null && linkedGovId(placeId) == null;
            case RETRY_NOT_FOUND -> row != null && row.status() == ReviewStatus.NOT_FOUND;
            case RECHECK_OPEN -> row != null && (row.status() == ReviewStatus.AMBIGUOUS || row.status() == ReviewStatus.NOT_FOUND)
                    && linkedGovId(placeId) == null;
            case AUDIT -> linkedGovId(placeId) != null && (row == null || row.status() == ReviewStatus.AUTO_MATCHED);
        };
    }

    /** Ergebnis einer Pruefung speichern (keine Entscheidung der Nutzer). */
    public void recordCheck(UUID placeId, ReviewStatus status, String reason, List<Candidate> candidates, boolean flagged) {
        ensureRow(placeId, place(placeId).getTreeId());
        jdbc.sql("UPDATE place_review SET status = :status, reason = :reason, candidates = :c, flagged = :flag, rules_version = :v, "
                        + "checked_at = now(), previous_status = NULL, previous_gov_id = NULL WHERE place_id = :place")
                .param("status", status.name()).param("reason", shorten(reason), java.sql.Types.VARCHAR).param("c", write(candidates))
                .param("flag", flagged).param("v", GovMatcher.RULES_VERSION).param("place", placeId).update();
    }

    public String linkedGovId(UUID placeId) {
        return jdbc.sql("SELECT identifier FROM place_external_identifiers WHERE place_id = :place AND system = 'GOV' ORDER BY identifier LIMIT 1")
                .param("place", placeId).query(String.class).optional().orElse(null);
    }

    // ------------------------------------------------------------------ Hilfen

    private Place place(UUID placeId) {
        return places.findById(placeId).orElseThrow(() -> new NotFoundException("Ort", placeId));
    }

    private void ensureRow(UUID placeId, UUID treeId) {
        places.flush();
        jdbc.sql("INSERT INTO place_review (place_id, tree_id, status) VALUES (:place, :tree, 'UNCHECKED') ON CONFLICT (place_id) DO NOTHING")
                .param("place", placeId).param("tree", treeId).update();
    }

    private Optional<Row> find(UUID placeId) {
        return jdbc.sql("SELECT status, reason, candidates, flagged, previous_status, previous_gov_id, previous_flagged FROM place_review WHERE place_id = :place")
                .param("place", placeId)
                .query((rs, i) -> new Row(ReviewStatus.valueOf(rs.getString("status")), rs.getString("reason"), rs.getString("candidates"),
                        rs.getBoolean("flagged"), rs.getString("previous_status") == null ? null : ReviewStatus.valueOf(rs.getString("previous_status")),
                        rs.getString("previous_gov_id"), rs.getBoolean("previous_flagged")))
                .optional();
    }

    private static String shorten(String s) {
        return s == null || s.length() <= 500 ? s : s.substring(0, 500);
    }

    private String write(List<Candidate> candidates) {
        return json.writeValueAsString(candidates == null ? new ArrayList<>() : candidates);
    }

    private List<Candidate> read(String text) {
        return text == null || text.isBlank() ? List.of() : json.readValue(text, new TypeReference<List<Candidate>>() { });
    }
}
