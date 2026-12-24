package de.vornfahren.fh;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import de.vornfahren.support.AbstractIT;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;

class FhSyncIT extends AbstractIT {

    @Autowired
    JdbcClient jdbc;

    @TempDir
    Path dir;

    private final String project = "Projekt " + UUID.randomUUID();

    private Path file() {
        return dir.resolve(project + ".fh_data").resolve(project + ".ged");
    }

    private static String ged(String body) {
        return "﻿0 HEAD\r\n1 SOUR FAMILY_HISTORIAN\r\n2 VERS 8.0.6\r\n1 GEDC\r\n2 VERS 5.5.1\r\n1 CHAR UTF-8\r\n1 _ROOT @I2@\r\n"
                + body.replace("\n", "\r\n") + "0 TRLR\r\n";
    }

    private static String person(String xref, String name, String place, String lat) {
        return "0 @" + xref + "@ INDI\n1 NAME " + name + " /Zweig/\n1 SEX M\n1 BIRT\n2 DATE 1 MAY 1850\n2 PLAC " + place + "\n"
                + (lat == null ? "" : "3 MAP\n4 LATI N" + lat + "\n4 LONG E10\n");
    }

    private static final String FIRST = person("I1", "Alt", "Ilsum, Hollenburg, Niedersachsen, Germany", "52.1")
            + person("I2", "Kim", "Fort, Kreis, Land, Staat", "50");

    private String send(String content, int expected) throws Exception {
        var res = mvc.perform(pluginSync(file().toString()).content(content.getBytes(StandardCharsets.UTF_8))).andReturn().getResponse();
        res.setCharacterEncoding("UTF-8");
        assertThat(res.getStatus() / 100).as(res.getContentAsString()).isEqualTo(expected);
        return res.getContentAsString();
    }

    private UUID placeId(UUID tree, String name) {
        return jdbc.sql("SELECT p.id FROM places p JOIN place_names n ON n.place_id = p.id AND n.origin = 'GEDCOM_IMPORT' "
                        + "WHERE p.tree_id = :t AND n.name = :n").param("t", tree).param("n", name)
                .query((rs, i) -> rs.getObject("id", UUID.class)).optional().orElse(null);
    }

    private Double latitude(UUID place) {
        return jdbc.sql("SELECT latitude FROM places WHERE id = :id").param("id", place)
                .query((rs, i) -> rs.getObject("latitude") == null ? null : rs.getDouble("latitude")).list().get(0);
    }

    private UUID root(UUID tree) {
        return jdbc.sql("SELECT root_person_id FROM trees WHERE id = :t").param("t", tree)
                .query((rs, i) -> rs.getObject("root_person_id", UUID.class)).single();
    }

    @Test
    void mirrorsTheProjectAndKeepsIdentitiesPlacesAndChoicesAcrossSyncs() throws Exception {
        String first = send(ged(FIRST), 2);
        assertThat(json(first, "$.changed")).isEqualTo(true);
        assertThat(json(first, "$.mirror.persons")).isEqualTo(2);
        assertThat(json(first, "$.mirror.treeName")).isEqualTo(project);
        UUID tree = uuid(first, "$.mirror.treeId");
        UUID kim = FhSyncService.personId(tree, "I2");
        UUID alt = FhSyncService.personId(tree, "I1");
        assertThat(root(tree)).as("Wurzelperson aus FH").isEqualTo(kim);
        assertThat(json(getJson("/api/persons/" + kim), "$.summary.id")).isEqualTo(kim.toString());

        // Anreicherung wie durch das GOV: Kennung, weiterer Name, und eine vom Nutzer gewaehlte Wurzelperson
        UUID ilsum = placeId(tree, "Ilsum");
        jdbc.sql("INSERT INTO place_external_identifiers (id, place_id, system, identifier) VALUES (gen_random_uuid(), :p, 'GOV', 'object_1')")
                .param("p", ilsum).update();
        jdbc.sql("UPDATE trees SET root_person_id = :p WHERE id = :t").param("p", alt).param("t", tree).update();
        UUID fort = placeId(tree, "Fort");

        assertThat(json(send(ged(FIRST), 2), "$.changed")).as("unveraendert").isEqualTo(false);

        String changed = person("I1", "Neuer", "Ilsum, Hollenburg, Niedersachsen, Germany", "53.5")
                + person("I2", "Kim", "Anderswo, Kreis, Land, Staat", null) + person("I3", "Dazu", "Ilsum, Hollenburg, Niedersachsen, Germany", null);
        String second = send(ged(changed), 2);
        assertThat(uuid(second, "$.mirror.treeId")).isEqualTo(tree);
        assertThat(json(second, "$.mirror.persons")).isEqualTo(3);
        assertThat(json(getJson("/api/persons?treeId=" + tree), "$.totalElements")).isEqualTo(3);
        assertThat(json(getJson("/api/persons/" + alt), "$.summary.displayName").toString()).contains("Neuer");
        assertThat(placeId(tree, "Ilsum")).as("derselbe Ort").isEqualTo(ilsum);
        assertThat(jdbc.sql("SELECT identifier FROM place_external_identifiers WHERE place_id = :p").param("p", ilsum)
                .query(String.class).single()).isEqualTo("object_1");
        assertThat(latitude(ilsum)).isEqualTo(53.5);
        assertThat(placeId(tree, "Fort")).as("nicht mehr vorhandener Ort").isNull();
        assertThat(fort).isNotNull();
        assertThat(latitude(placeId(tree, "Anderswo"))).isNull();
        assertThat(root(tree)).isEqualTo(alt);
    }

    @Test
    void keepsTheLastStateWhenTheFileIsIncompleteOrNotFromFamilyHistorian() throws Exception {
        UUID tree = uuid(send(ged(FIRST), 2), "$.mirror.treeId");
        send(ged(FIRST).replace("0 TRLR\r\n", ""), 4);
        send("0 HEAD\r\n1 SOUR ANDERES\r\n0 TRLR\r\n", 4);
        assertThat(json(getJson("/api/persons?treeId=" + tree), "$.totalElements")).isEqualTo(2);
    }

    @Test
    void readsTheProjectFileItselfAndOnlyThat() throws Exception {
        Files.createDirectories(file().getParent());
        Files.writeString(file(), ged(FIRST));
        String result = postJson("/api/fh/sync-file", "{\"path\":\"" + file().toString().replace("\\", "\\\\") + "\"}",
                org.springframework.http.HttpStatus.OK);
        assertThat(json(result, "$.mirror.persons")).isEqualTo(2);
        assertThat(jsonList(getJson("/api/fh/mirrors"), "$[*].project")).contains(project);

        Path elsewhere = Files.writeString(dir.resolve("irgendwas.ged"), ged(FIRST));
        var res = mvc.perform(post("/api/fh/sync-file").contentType(MediaType.APPLICATION_JSON)
                .content("{\"path\":\"" + elsewhere.toString().replace("\\", "\\\\") + "\"}")).andReturn().getResponse();
        assertThat(res.getStatus() / 100).isEqualTo(4);
    }
}
