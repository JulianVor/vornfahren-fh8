package de.vornfahren.fh;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import de.vornfahren.support.AbstractIT;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.postgresql.PostgreSQLContainer;

class GovTakeoverIT extends AbstractIT {

    /** steht fuer die bisherige Anwendung */
    static final PostgreSQLContainer OLD = new PostgreSQLContainer("postgres:17-alpine");
    static JdbcClient old;

    static {
        OLD.start();
    }

    @DynamicPropertySource
    static void oldDatabase(DynamicPropertyRegistry r) {
        r.add("vornfahren.takeover.url", OLD::getJdbcUrl);
        r.add("vornfahren.takeover.user", OLD::getUsername);
        r.add("vornfahren.takeover.password", OLD::getPassword);
    }

    @BeforeAll
    static void createOldDatabase() {
        Flyway.configure().dataSource(OLD.getJdbcUrl(), OLD.getUsername(), OLD.getPassword()).load().migrate();
        old = JdbcClient.create(new DriverManagerDataSource(OLD.getJdbcUrl(), OLD.getUsername(), OLD.getPassword()));
    }

    @Autowired
    JdbcClient jdbc;

    @TempDir
    Path dir;

    private static UUID oldPlace(UUID tree, String origin, String name, UUID importedParent) {
        UUID id = UUID.randomUUID();
        old.sql("INSERT INTO places (id, tree_id, origin, latitude, longitude, type_code) VALUES (:id, :t, :o, 11, 12, "
                + "(SELECT code FROM place_types ORDER BY code LIMIT 1))").param("id", id).param("t", tree).param("o", origin).update();
        oldName(id, origin, name);
        if (importedParent != null) {
            oldAffiliation(id, importedParent, "GEDCOM_IMPORT");
        }
        return id;
    }

    private static void oldName(UUID place, String origin, String name) {
        old.sql("INSERT INTO place_names (place_id, name, origin) VALUES (:p, :n, :o)").param("p", place).param("n", name)
                .param("o", origin).update();
    }

    private static void oldAffiliation(UUID place, UUID parent, String origin) {
        old.sql("INSERT INTO place_affiliations (place_id, parent_place_id, origin) VALUES (:p, :x, :o)").param("p", place)
                .param("x", parent).param("o", origin).update();
    }

    private static void oldGov(UUID tree, UUID place, String govId, String status) {
        old.sql("INSERT INTO place_external_identifiers (place_id, system, identifier) VALUES (:p, 'GOV', :g)").param("p", place)
                .param("g", govId).update();
        old.sql("INSERT INTO place_review (place_id, tree_id, status, reason) VALUES (:p, :t, :s, 'alt')").param("p", place)
                .param("t", tree).param("s", status).update();
    }

    private static UUID oldTree() {
        UUID id = UUID.randomUUID();
        old.sql("INSERT INTO trees (id, name) VALUES (:id, 'Alt')").param("id", id).update();
        return id;
    }

    private UUID sync(String... places) throws Exception {
        String project = "P " + UUID.randomUUID();
        StringBuilder ged = new StringBuilder("0 HEAD\n1 SOUR FAMILY_HISTORIAN\n1 CHAR UTF-8\n");
        for (int i = 0; i < places.length; i++) {
            ged.append("0 @I").append(i + 1).append("@ INDI\n1 NAME A /B/\n1 BIRT\n2 PLAC ").append(places[i]).append('\n');
        }
        ged.append("0 TRLR\n");
        var res = mvc.perform(pluginSync(dir.resolve(project + ".fh_data").resolve(project + ".ged").toString())
                .content(ged.toString().getBytes(StandardCharsets.UTF_8))).andReturn().getResponse();
        return uuid(res.getContentAsString(), "$.mirror.treeId");
    }

    private UUID newPlace(UUID tree, String name) {
        return jdbc.sql("SELECT p.id FROM places p JOIN place_names n ON n.place_id = p.id AND n.origin = 'GEDCOM_IMPORT' "
                + "WHERE p.tree_id = :t AND n.name = :n").param("t", tree).param("n", name).query(UUID.class).single();
    }

    private String govId(UUID place) {
        return jdbc.sql("SELECT identifier FROM place_external_identifiers WHERE place_id = :p AND system = 'GOV'").param("p", place)
                .query(String.class).optional().orElse(null);
    }

    private String status(UUID place) {
        return jdbc.sql("SELECT status FROM place_review WHERE place_id = :p").param("p", place).query(String.class).optional().orElse(null);
    }

    @Test
    void copiesLinksHierarchyAndReviewStateWithoutTouchingCoordinatesOrEarlierDecisions() throws Exception {
        old.sql("TRUNCATE trees, gov_objects, gov_search_cache CASCADE").update();
        UUID tree = oldTree();
        UUID land = oldPlace(tree, "GEDCOM_IMPORT", "Land", null);
        UUID ilsum = oldPlace(tree, "GEDCOM_IMPORT", "Ilsum", land);
        oldName(ilsum, "GOV", "Itzem");
        oldGov(tree, ilsum, "object_itzum", "CONFIRMED");
        UUID kreis = oldPlace(tree, "GOV", "Amt Marienburg", null);
        old.sql("INSERT INTO place_external_identifiers (place_id, system, identifier) VALUES (:p, 'GOV', 'object_amt')").param("p", kreis).update();
        oldAffiliation(ilsum, kreis, "GOV");
        oldAffiliation(kreis, land, "GOV");
        UUID fort = oldPlace(tree, "GEDCOM_IMPORT", "Fort", land);
        old.sql("INSERT INTO place_review (place_id, tree_id, status, candidates) VALUES (:p, :t, 'AMBIGUOUS', '[]')").param("p", fort)
                .param("t", tree).update();
        UUID hier = oldPlace(tree, "GEDCOM_IMPORT", "Schon entschieden", land);
        oldGov(tree, hier, "object_alt", "AUTO_MATCHED");
        UUID zwei = oldPlace(tree, "GEDCOM_IMPORT", "Strittig", land);
        oldGov(tree, zwei, "object_1", "CONFIRMED");
        UUID zweiter = oldTree();
        UUID land2 = oldPlace(zweiter, "GEDCOM_IMPORT", "Land", null);
        oldGov(zweiter, oldPlace(zweiter, "GEDCOM_IMPORT", "Strittig", land2), "object_2", "CONFIRMED");
        old.sql("INSERT INTO gov_objects (gov_id, primary_name, fetched_at) VALUES ('object_itzum', 'Ilsum', now())").update();
        old.sql("INSERT INTO gov_object_names (gov_id, name) VALUES ('object_itzum', 'Ilsum')").update();

        UUID mirror = sync("Ilsum, Land", "Fort, Land", "Schon entschieden, Land", "Strittig, Land", "Nur neu, Land");
        UUID decided = newPlace(mirror, "Schon entschieden");
        jdbc.sql("INSERT INTO place_external_identifiers (place_id, system, identifier) VALUES (:p, 'GOV', 'object_neu')").param("p", decided).update();

        String preview = getJson("/api/fh/gov-takeover?treeId=" + mirror);
        assertThat(json(preview, "$.available")).isEqualTo(true);
        assertThat(json(preview, "$.linked")).isEqualTo(1);
        assertThat(json(preview, "$.open")).isEqualTo(1);
        assertThat(json(preview, "$.conflicts")).isEqualTo(1);
        assertThat(govId(newPlace(mirror, "Ilsum"))).as("Vorschau aendert nichts").isNull();

        String result = postJson("/api/fh/gov-takeover", "{\"treeId\":\"" + mirror + "\"}", HttpStatus.OK);
        assertThat(json(result, "$.linked")).isEqualTo(1);
        assertThat(json(result, "$.confirmed")).isEqualTo(1);
        assertThat(json(result, "$.placesAdded")).isEqualTo(1);
        UUID newItzum = newPlace(mirror, "Ilsum");
        assertThat(govId(newItzum)).isEqualTo("object_itzum");
        assertThat(status(newItzum)).isEqualTo("CONFIRMED");
        assertThat(jdbc.sql("SELECT count(latitude) FROM places WHERE id = :p").param("p", newItzum).query(Integer.class).single()).isZero();
        assertThat(jdbc.sql("SELECT count(*) FROM place_names WHERE place_id = :p AND origin = 'GOV' AND name = 'Itzem'").param("p", newItzum)
                .query(Integer.class).single()).isEqualTo(1);
        // Ilsum -> Amt (angelegt) -> Land (aus der Datei wiedererkannt)
        assertThat(jdbc.sql("SELECT g.parent_place_id FROM place_affiliations a JOIN place_affiliations g ON g.place_id = a.parent_place_id "
                + "WHERE a.place_id = :p AND a.origin = 'GOV'").param("p", newItzum).query(UUID.class).single()).isEqualTo(newPlace(mirror, "Land"));
        assertThat(status(newPlace(mirror, "Fort"))).isEqualTo("AMBIGUOUS");
        assertThat(govId(decided)).isEqualTo("object_neu");
        assertThat(govId(newPlace(mirror, "Strittig"))).isNull();
        assertThat(jdbc.sql("SELECT count(*) FROM gov_object_names WHERE gov_id = 'object_itzum'").query(Integer.class).single()).isEqualTo(1);

        // ein zweiter Lauf bringt nichts Neues und legt nichts doppelt an
        String again = postJson("/api/fh/gov-takeover", "{\"treeId\":\"" + mirror + "\"}", HttpStatus.OK);
        assertThat(json(again, "$.linked")).isEqualTo(0);
        assertThat(json(again, "$.placesAdded")).isEqualTo(0);
    }
}
