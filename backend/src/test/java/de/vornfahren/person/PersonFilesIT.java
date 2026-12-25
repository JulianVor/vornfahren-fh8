package de.vornfahren.person;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import de.vornfahren.support.AbstractIT;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

/** Die Personenseite sammelt alle Dateien, gleich woran sie in Family Historian hängen. */
class PersonFilesIT extends AbstractIT {

    private static final String GEDCOM = """
            0 HEAD
            1 SOUR FAMILY_HISTORIAN
            1 CHAR UTF-8
            0 @I1@ INDI
            1 NAME Anna /Probe/
            1 OBJE @O1@
            1 OBJE @O6@
            1 BIRT
            2 DATE 1901
            2 SOUR @S1@
            3 PAGE S. 3
            3 OBJE @O2@
            1 FAMS @F1@
            0 @I2@ INDI
            1 NAME Bert /Probe/
            1 FAMS @F1@
            1 OBJE @O5@
            0 @F1@ FAM
            1 HUSB @I2@
            1 WIFE @I1@
            1 MARR
            2 DATE 1920
            2 SOUR @S1@
            3 OBJE @O3@
            3 OBJE @O2@
            1 OBJE @O4@
            0 @S1@ SOUR
            1 TITL Kirchenbuch
            0 @O1@ OBJE
            1 FILE Media\\anna.jpg
            0 @O2@ OBJE
            1 FILE Media\\geburt.pdf
            0 @O3@ OBJE
            1 FILE Media\\trauung.pdf
            0 @O4@ OBJE
            1 FILE Media\\familie.jpg
            0 @O5@ OBJE
            1 FILE Media\\nur-bert.jpg
            0 @O6@ OBJE
            1 FILE Media\\scan.djvu
            0 TRLR
            """;

    @Test
    void filesOfEventsMarriageAndSourcesBelongToThePerson() throws Exception {
        String name = "Dateien" + UUID.randomUUID();
        var sent = mvc.perform(pluginSync("C:\\Daten\\" + name + ".fh_data\\" + name + ".ged")
                .content(GEDCOM.getBytes(StandardCharsets.UTF_8))).andReturn().getResponse();
        assertThat(sent.getStatus()).isEqualTo(HttpStatus.OK.value());
        String tree = JsonPath.read(sent.getContentAsString(), "$.mirror.treeId");
        String found = getJson("/api/persons?treeId=" + tree + "&given=Anna");
        String person = getJson("/api/persons/" + uuid(found, "$.content[0].id"));

        Map<String, List<String>> files = new LinkedHashMap<>();
        List<Map<String, Object>> entries = jsonList(person, "$.files");
        for (int i = 0; i < entries.size(); i++) {
            files.put(JsonPath.read(person, "$.files[" + i + "].media.originalFileRef"), jsonList(person, "$.files[" + i + "].contexts"));
        }

        assertThat(files.keySet()).containsExactly("Media\\anna.jpg", "Media\\scan.djvu", "Media\\familie.jpg", "Media\\geburt.pdf", "Media\\trauung.pdf");
        assertThat(files.get("Media\\anna.jpg")).isEmpty();
        assertThat(files.get("Media\\familie.jpg")).containsExactly("Familie");
        assertThat(files.get("Media\\trauung.pdf")).hasSize(1).first().asString().contains("1920").endsWith("Kirchenbuch");
        // dieselbe Datei an zwei Quellenangaben erscheint einmal, mit beiden
        assertThat(files.get("Media\\geburt.pdf")).hasSize(2).anyMatch(c -> c.contains("1901") && c.endsWith("Kirchenbuch, S. 3"));
    }
}
