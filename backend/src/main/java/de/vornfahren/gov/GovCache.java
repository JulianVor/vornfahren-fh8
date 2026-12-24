package de.vornfahren.gov;

import de.vornfahren.gov.GovGateway.GovName;
import de.vornfahren.gov.GovGateway.GovObject;
import de.vornfahren.gov.GovGateway.GovRelation;
import de.vornfahren.gov.GovGateway.GovSearchHit;
import de.vornfahren.gov.GovGateway.GovType;
import de.vornfahren.place.PlaceEnums.AffiliationKind;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/** Lokaler Cache der GOV-Daten in PostgreSQL (Tabellen gov_*). */
@Repository
public class GovCache {

    public record Cached<T>(T value, Instant fetchedAt) {
    }

    private final JdbcClient jdbc;

    public GovCache(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional(readOnly = true)
    public Optional<Cached<Optional<GovObject>>> findObject(String govId) {
        var head = jdbc.sql("select status, latitude, longitude, fetched_at from gov_objects where gov_id = :id")
                .param("id", govId)
                .query((rs, n) -> new Object[]{rs.getString(1), rs.getBigDecimal(2), rs.getBigDecimal(3), rs.getTimestamp(4)})
                .optional();
        if (head.isEmpty()) {
            return Optional.empty();
        }
        Object[] h = head.get();
        Instant fetched = ((Timestamp) h[3]).toInstant();
        if ("NOT_FOUND".equals(h[0])) {
            return Optional.of(new Cached<>(Optional.empty(), fetched));
        }
        List<GovName> names = jdbc.sql("select name, language, begin_text, end_text from gov_object_names where gov_id = :id order by name")
                .param("id", govId).query((rs, n) -> new GovName(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4))).list();
        List<GovType> types = jdbc.sql("select type_code, begin_text, end_text from gov_object_types where gov_id = :id")
                .param("id", govId).query((rs, n) -> new GovType(rs.getString(1), rs.getString(2), rs.getString(3))).list();
        List<GovRelation> rels = jdbc.sql("select parent_gov_id, relation_type, begin_text, end_text from gov_object_relations where gov_id = :id")
                .param("id", govId).query((rs, n) -> new GovRelation(rs.getString(1), AffiliationKind.valueOf(rs.getString(2)),
                        rs.getString(3), rs.getString(4))).list();
        Double lat = h[1] == null ? null : ((java.math.BigDecimal) h[1]).doubleValue();
        Double lon = h[2] == null ? null : ((java.math.BigDecimal) h[2]).doubleValue();
        return Optional.of(new Cached<>(Optional.of(new GovObject(govId, names, types, rels, lat, lon)), fetched));
    }

    /** Eigene Transaktion: der Cache wird auch aus Nur-Lese-Anfragen (Ortssuche) heraus beschrieben. */
    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.REQUIRES_NEW)
    public void saveObject(String govId, Optional<GovObject> object) {
        jdbc.sql("delete from gov_objects where gov_id = :id").param("id", govId).update();
        Timestamp now = Timestamp.from(Instant.now());
        if (object.isEmpty()) {
            jdbc.sql("insert into gov_objects (gov_id, status, fetched_at) values (:id, 'NOT_FOUND', :ts)")
                    .param("id", govId).param("ts", now).update();
            return;
        }
        GovObject o = object.get();
        jdbc.sql("insert into gov_objects (gov_id, primary_name, latitude, longitude, status, fetched_at) values (:id, :name, :lat, :lon, 'OK', :ts)")
                .param("id", govId).param("name", o.primaryName())
                .param("lat", o.latitude() == null ? null : java.math.BigDecimal.valueOf(o.latitude()))
                .param("lon", o.longitude() == null ? null : java.math.BigDecimal.valueOf(o.longitude()))
                .param("ts", now).update();
        for (GovName n : o.names()) {
            jdbc.sql("insert into gov_object_names (gov_id, name, language, begin_text, end_text) values (:id, :n, :l, :b, :e)")
                    .param("id", govId).param("n", n.name()).param("l", n.language()).param("b", n.begin()).param("e", n.end()).update();
        }
        for (GovType t : o.types()) {
            jdbc.sql("insert into gov_object_types (gov_id, type_code, begin_text, end_text) values (:id, :t, :b, :e)")
                    .param("id", govId).param("t", t.typeCode()).param("b", t.begin()).param("e", t.end()).update();
        }
        for (GovRelation r : o.relations()) {
            jdbc.sql("insert into gov_object_relations (gov_id, parent_gov_id, relation_type, begin_text, end_text) values (:id, :p, :t, :b, :e)")
                    .param("id", govId).param("p", r.parentGovId()).param("t", r.kind().name()).param("b", r.begin()).param("e", r.end()).update();
        }
    }

    // ------------------------------------------------------------------ Suchergebnisse

    @Transactional(readOnly = true)
    public Optional<Cached<List<GovSearchHit>>> findSearch(String key) {
        return jdbc.sql("select result_ids, fetched_at from gov_search_cache where query_key = :k").param("k", key)
                .query((rs, n) -> new Object[]{rs.getString(1), rs.getTimestamp(2)}).optional()
                .map(r -> {
                    List<GovSearchHit> hits = new ArrayList<>();
                    String ids = (String) r[0];
                    if (!ids.isBlank()) {
                        Arrays.stream(ids.split("\n")).forEach(line -> {
                            String[] p = line.split("\t", 2);
                            hits.add(new GovSearchHit(p[0], p.length > 1 ? p[1] : p[0]));
                        });
                    }
                    return new Cached<>(hits, ((Timestamp) r[1]).toInstant());
                });
    }

    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.REQUIRES_NEW)
    public void saveSearch(String key, List<GovSearchHit> hits) {
        String ids = String.join("\n", hits.stream().map(h -> h.govId() + "\t" + h.name()).toList());
        jdbc.sql("delete from gov_search_cache where query_key = :k").param("k", key).update();
        jdbc.sql("insert into gov_search_cache (query_key, result_ids, fetched_at) values (:k, :r, :ts)")
                .param("k", key).param("r", ids).param("ts", Timestamp.from(Instant.now())).update();
    }
}
