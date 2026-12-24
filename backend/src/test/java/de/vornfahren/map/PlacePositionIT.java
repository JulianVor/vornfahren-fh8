package de.vornfahren.map;

import static org.assertj.core.api.Assertions.assertThat;

import de.vornfahren.support.AbstractIT;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

/** Orte ohne eigene Koordinaten liegen auf den Karten ersatzweise dort, wo das GOV sie verortet. */
class PlacePositionIT extends AbstractIT {

    @Autowired
    JdbcClient jdbc;

    @Test
    void usesTheGovPositionOnlyWhileThePlaceHasNone() throws Exception {
        UUID tree = newTree("Lage " + UUID.randomUUID());
        uploadAndConfirm(tree);
        UUID place = jdbc.sql("SELECT id FROM places WHERE tree_id = :t").param("t", tree).query(UUID.class).single();
        UUID person = jdbc.sql("SELECT id FROM persons WHERE tree_id = :t").param("t", tree).query(UUID.class).single();
        String map = "/api/trees/" + tree + "/map/events";
        assertThat(json(getJson(map), "$.withoutCoordinates")).isEqualTo(1);

        String gov = "object_lage_" + UUID.randomUUID().toString().substring(0, 8);
        jdbc.sql("INSERT INTO gov_objects (gov_id, primary_name, latitude, longitude, fetched_at) VALUES (:g, 'Fort', 51.5, 9.5, now())")
                .param("g", gov).update();
        jdbc.sql("INSERT INTO place_external_identifiers (place_id, system, identifier) VALUES (:p, 'GOV', :g)").param("p", place)
                .param("g", gov).update();

        String fallback = getJson(map);
        assertThat(json(fallback, "$.withoutCoordinates")).isEqualTo(0);
        assertThat(json(fallback, "$.places[0].latitude")).isEqualTo(51.5);
        assertThat(json(fallback, "$.places[0].positionFromGov")).isEqualTo(true);
        String journey = getJson("/api/persons/" + person + "/life-journey");
        assertThat(json(journey, "$.stations[0].place.latitude")).isEqualTo(51.5);
        assertThat(json(journey, "$.stations[0].place.positionFromGov")).isEqualTo(true);

        // eigene Koordinaten (aus Family Historian) gehen immer vor
        jdbc.sql("UPDATE places SET latitude = 53, longitude = 10 WHERE id = :p").param("p", place).update();
        String own = getJson(map);
        assertThat(json(own, "$.places[0].latitude")).isEqualTo(53.0);
        assertThat(json(own, "$.places[0].positionFromGov")).isEqualTo(false);
    }

    private void uploadAndConfirm(UUID tree) throws Exception {
        String ged = "0 HEAD\n1 CHAR UTF-8\n0 @I1@ INDI\n1 NAME A /B/\n1 BIRT\n2 DATE 1850\n2 PLAC Fort\n0 TRLR\n";
        confirmImport(uuid(uploadGedcom(tree, "lage.ged", ged.getBytes(java.nio.charset.StandardCharsets.UTF_8)), "$.id"), false, org.springframework.http.HttpStatus.OK);
    }
}
