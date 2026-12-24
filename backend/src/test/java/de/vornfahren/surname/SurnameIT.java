package de.vornfahren.surname;

import static org.assertj.core.api.Assertions.assertThat;

import de.vornfahren.support.AbstractIT;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Nachnamen-Auswertung: Schreibvarianten nur mit Grund zusammenzaehlen, sonst vorschlagen; eigene Entscheidungen. */
class SurnameIT extends AbstractIT {

    private UUID tree;

    private UUID person(String surname, String birth) throws Exception {
        return newPerson(tree, "P", surname, "MALE", birth, null);
    }

    private void fatherOf(UUID father, UUID child) throws Exception {
        postJson("/api/persons/" + father + "/children", "{\"existingPersonId\":\"" + child + "\"}");
    }

    private String report() throws Exception {
        return getJson("/api/trees/" + tree + "/surnames");
    }

    private java.util.List<Object> variants(String report, String group) {
        return jsonList(report, "$.groups[?(@.name=='" + group + "')].variants[*].surname");
    }

    @BeforeEach
    void data() throws Exception {
        tree = newTree("Nachnamen " + UUID.randomUUID());
    }

    @Test
    void documentedChangeFromFatherToChildGroupsSimilarSpellings() throws Exception {
        UUID alt = person("Lindfett", "1750");
        person("Lindfett", "1720");
        person("Lindfett", "1760");
        UUID neu = person("Lindfeld", "1785");
        fatherOf(alt, neu);

        String r = report();
        assertThat(variants(r, "Lindfett")).containsExactly("Lindfett", "Lindfeld");
        assertThat(jsonList(r, "$.groups[?(@.name=='Lindfett')].persons")).containsExactly(4);
        assertThat(jsonList(r, "$.groups[?(@.name=='Lindfett')].variants[1].reasons[*]").toString()).contains("Eltern → Kind (1x) mit Lindfett");
        assertThat(jsonList(r, "$.groups[?(@.name=='Lindfett')].variants[0].firstBirthYear")).containsExactly(1720);
        assertThat(jsonList(r, "$.groups[?(@.name=='Lindfett')].variants[1].firstBirthYear")).containsExactly(1785);
    }

    @Test
    void sameSoundIsGroupedButMerelySimilarNamesAreOnlySuggested() throws Exception {
        person("Meyer", null);
        person("Meyer", null);
        person("Meier", null);
        person("Hofmann", null);
        person("Hoffmann", null);
        person("Kolbes", null);      // aehnlich zu Kolber, ohne Beleg
        person("Kolber", null);

        String r = report();
        assertThat(variants(r, "Meyer")).containsExactly("Meyer", "Meier");
        assertThat(jsonList(r, "$.groups[*].variants[*].reasons[*]").toString()).contains("klingt wie Meyer");
        assertThat(jsonList(r, "$.groups[?(@.name=='Hoffmann' || @.name=='Hofmann')].persons")).containsExactly(2);
        assertThat(variants(r, "Kolber")).containsExactly("Kolber");
        assertThat(jsonList(r, "$.suggestions[*].reason")).containsExactly("ähnlich geschrieben, ohne Beleg");
        assertThat(json(r, "$.spellings")).isEqualTo(6);
        assertThat(json(r, "$.groups[0].name")).isEqualTo("Meyer");
    }

    @Test
    void unrelatedNameChangeBetweenGenerationsIsNotAVariant() throws Exception {
        UUID vater = person("Tannhauer", null);
        UUID kind = person("Eisenbach", null);
        fatherOf(vater, kind);
        assertThat(variants(report(), "Tannhauer")).containsExactly("Tannhauer");
    }

    @Test
    void marriedNamesDoNotCountAndPlaceholdersAreSkipped() throws Exception {
        postJson("/api/persons", "{\"treeId\":\"" + tree + "\",\"sex\":\"FEMALE\",\"names\":[{\"type\":\"BIRTH\",\"given\":\"A\",\"surname\":\"Alt\",\"primary\":true},"
                + "{\"type\":\"MARRIED\",\"given\":\"A\",\"surname\":\"Neumann\"}]}");
        person("?", null);
        person("unbekannt", null);
        String r = report();
        assertThat(jsonList(r, "$.groups[*].name")).containsExactly("Alt");
        assertThat(json(r, "$.personsTotal")).isEqualTo(3);
        assertThat(json(r, "$.personsWithSurname")).isEqualTo(1);
    }

    @Test
    void ownDecisionsMergeSplitAndCanBeRemovedEvenAcrossDetours() throws Exception {
        person("Kolbes", null);
        person("Kolber", null);
        String decisions = "/api/trees/" + tree + "/surnames/decisions";
        mvcPost(decisions, "{\"name\":\"Kolbes\",\"others\":[\"Kolber\"],\"same\":true}");
        String r = report();
        assertThat(jsonList(r, "$.groups[*].persons")).containsExactly(2);
        assertThat(jsonList(r, "$.suggestions[*]")).isEmpty();

        // Trennen eines gleich klingenden Namens gilt auch ueber Umwege (Meyer - Meier - Maier)
        person("Meyer", null);
        person("Meyer", null);
        person("Meier", null);
        person("Maier", null);
        mvcPost(decisions, "{\"name\":\"Maier\",\"others\":[\"Meyer\"],\"same\":false}");
        r = report();
        assertThat(variants(r, "Meyer")).containsExactly("Meyer", "Meier");
        assertThat(variants(r, "Maier")).containsExactly("Maier");

        deleteOk(decisions + "?a=Meyer&b=Maier");
        assertThat(variants(report(), "Meyer")).containsExactlyInAnyOrder("Meyer", "Meier", "Maier");
    }

    private void mvcPost(String url, String body) throws Exception {
        postJson(url, body, org.springframework.http.HttpStatus.NO_CONTENT);
    }
}
