package de.vornfahren.gov;

import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Nimmt GOV-Zuordnungen zurueck (z. B. nach einem fehlerhaften Sammelabgleich). Betroffen sind nur Daten mit Herkunft GOV
 * an Orten, die nicht selbst aus dem GOV stammen: GOV-Kennung, GOV-Namen, -Zugehoerigkeiten und -Ortsgeschichte, vom GOV gesetzte
 * Koordinaten und Ortstypen. Manuell oder aus GEDCOM stammende Angaben bleiben unveraendert. GOV-Orte, die danach nirgends mehr
 * verwendet werden (weder von Ereignissen noch von anderen Orten), werden entfernt.
 */
@Service
public class GovUndoService {

    public record UndoResult(int placesUnlinked, int namesRemoved, int affiliationsRemoved, int orphanPlacesRemoved) {
    }

    private final JdbcClient jdbc;

    public GovUndoService(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** @param placeId nur dieser Ort, sonst alle Orte des Stammbaums */
    @Transactional
    public UndoResult undo(UUID treeId, UUID placeId) {
        return undo(treeId, placeId, false);
    }

    /**
     * @param includeConfirmed nur beim Zuruecksetzen aller Orte: auch von Hand bestaetigte Zuordnungen verwerfen
     */
    @Transactional
    public UndoResult undo(UUID treeId, UUID placeId, boolean includeConfirmed) {
        String scope = "SELECT p.id FROM places p JOIN place_external_identifiers e ON e.place_id = p.id AND e.system = 'GOV' "
                + "WHERE p.tree_id = :tree AND p.origin <> 'GOV'" + (placeId == null ? "" : " AND p.id = :place")
                + (placeId == null && !includeConfirmed
                        ? " AND NOT EXISTS (SELECT 1 FROM place_review r WHERE r.place_id = p.id AND r.status = 'CONFIRMED')" : "");
        if (placeId == null) {
            // beim Zuruecksetzen aller Orte gelten die betroffenen danach wieder als ungeprueft
            exec("DELETE FROM place_review WHERE place_id IN (" + scope + ")", treeId, null);
        }
        // Koordinaten/Typ nur zuruecksetzen, wenn sie vom GOV stammen koennen (gleiche Koordinaten wie im Cache bzw. Typ gesetzt)
        int unlinked = exec("UPDATE places SET latitude = NULL, longitude = NULL, updated_at = now() WHERE origin <> 'GEDCOM_IMPORT' AND id IN (" + scope + ") AND EXISTS ("
                + "SELECT 1 FROM place_external_identifiers e JOIN gov_objects g ON g.gov_id = e.identifier WHERE e.place_id = places.id AND e.system = 'GOV' "
                + "AND g.latitude = places.latitude AND g.longitude = places.longitude)", treeId, placeId);
        int affiliations = exec("DELETE FROM place_affiliations WHERE origin = 'GOV' AND place_id IN (" + scope + ")", treeId, placeId);
        int names = exec("DELETE FROM place_names WHERE origin = 'GOV' AND place_id IN (" + scope + ")", treeId, placeId);
        exec("DELETE FROM place_histories WHERE origin = 'GOV' AND place_id IN (" + scope + ")", treeId, placeId);
        exec("DELETE FROM place_sources WHERE place_id IN (" + scope + ") AND url LIKE '%gov.genealogy.net%'", treeId, placeId);
        exec("UPDATE places SET type_code = NULL, updated_at = now() WHERE origin = 'GEDCOM_IMPORT' AND id IN (" + scope + ")", treeId, placeId);
        int links = exec("DELETE FROM place_external_identifiers WHERE system = 'GOV' AND place_id IN (" + scope + ")", treeId, placeId);
        int orphans = placeId == null ? removeOrphans(treeId) : 0;
        return new UndoResult(links, names, affiliations, orphans);
    }

    /** Wiederholt, weil das Entfernen eines GOV-Ortes seine Eltern frei machen kann. */
    private int removeOrphans(UUID treeId) {
        int total = 0;
        int n;
        do {
            n = jdbc.sql("DELETE FROM places p WHERE p.tree_id = :tree AND p.origin = 'GOV' "
                            + "AND NOT EXISTS (SELECT 1 FROM events e WHERE e.place_id = p.id) "
                            + "AND NOT EXISTS (SELECT 1 FROM place_affiliations a WHERE a.parent_place_id = p.id) "
                            + "AND NOT EXISTS (SELECT 1 FROM place_histories h WHERE h.related_place_id = p.id)")
                    .param("tree", treeId).update();
            total += n;
        } while (n > 0);
        return total;
    }

    private int exec(String sql, UUID treeId, UUID placeId) {
        var st = jdbc.sql(sql).param("tree", treeId);
        return (placeId == null ? st : st.param("place", placeId)).update();
    }
}
