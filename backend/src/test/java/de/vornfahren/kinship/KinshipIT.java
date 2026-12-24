package de.vornfahren.kinship;

import static org.assertj.core.api.Assertions.assertThat;

import de.vornfahren.support.AbstractIT;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

/** Verwandtschaft zweier Personen: Blutsverwandtschaft, Halbverwandtschaft, Heirat, Adoption, keine Verbindung. */
class KinshipIT extends AbstractIT {

    private UUID tree;
    private UUID opa;
    private UUID oma;
    private UUID vater;
    private UUID onkel;
    private UUID ich;
    private UUID schwester;
    private UUID cousine;
    private UUID kindDerCousine;

    private UUID person(String name, String sex) throws Exception {
        return newPerson(tree, name, "Test", sex, null, null);
    }

    /** Partnerschaft anlegen und die Familien-Kennung liefern. */
    private UUID marry(UUID a, UUID b) throws Exception {
        return uuid(postJson("/api/persons/" + a + "/partners", "{\"existingPersonId\":\"" + b + "\",\"partnershipType\":\"MARRIAGE\"}"), "$.familyId");
    }

    private void child(UUID parent, UUID family, UUID child, String relation) throws Exception {
        postJson("/api/persons/" + parent + "/children", "{\"existingPersonId\":\"" + child + "\""
                + (family == null ? "" : ",\"familyId\":\"" + family + "\"") + (relation == null ? "" : ",\"relation\":\"" + relation + "\"") + "}");
    }

    private String relation(UUID from, UUID to) throws Exception {
        return getJson("/api/trees/" + tree + "/relationship?from=" + from + "&to=" + to);
    }

    private String summary(UUID from, UUID to) throws Exception {
        return (String) json(relation(from, to), "$.summary");
    }

    @BeforeEach
    void family() throws Exception {
        tree = newTree("Verwandtschaft " + UUID.randomUUID());
        opa = person("Opa", "MALE");
        oma = person("Oma", "FEMALE");
        vater = person("Vater", "MALE");
        onkel = person("Onkel", "MALE");
        ich = person("Ich", "MALE");
        schwester = person("Schwester", "FEMALE");
        cousine = person("Cousine", "FEMALE");
        kindDerCousine = person("Nachwuchs", "UNKNOWN");
        UUID grosseltern = marry(opa, oma);
        child(opa, grosseltern, vater, null);
        child(opa, grosseltern, onkel, null);
        UUID eltern = marry(vater, person("Mutter", "FEMALE"));
        child(vater, eltern, ich, null);
        child(vater, eltern, schwester, null);
        child(onkel, null, cousine, null);
        child(cousine, null, kindDerCousine, null);
    }

    @Test
    void directLineAndSiblings() throws Exception {
        assertThat(summary(opa, ich)).isEqualTo("Opa Test ist Großvater von Ich Test.");
        assertThat(summary(ich, oma)).isEqualTo("Ich Test ist Enkel von Oma Test.");
        assertThat(summary(vater, ich)).isEqualTo("Vater Test ist Vater von Ich Test.");
        assertThat(summary(schwester, ich)).isEqualTo("Schwester Test ist Schwester von Ich Test.");
        assertThat(summary(oma, kindDerCousine)).isEqualTo("Oma Test ist Urgroßmutter von Nachwuchs Test.");
    }

    @Test
    void sideLinesWithBothDirectionsAndCommonAncestors() throws Exception {
        assertThat(summary(onkel, ich)).isEqualTo("Onkel Test ist Onkel von Ich Test.");
        String r = relation(cousine, ich);
        assertThat(json(r, "$.kind")).isEqualTo("BLOOD");
        assertThat(json(r, "$.summary")).isEqualTo("Cousine Test ist Cousine 1. Grades von Ich Test.");
        assertThat(json(r, "$.reverseSummary")).isEqualTo("Ich Test ist Cousin 1. Grades von Cousine Test.");
        assertThat(jsonList(r, "$.lines[0].ancestors[*].name")).containsExactlyInAnyOrder("Opa Test", "Oma Test");
        assertThat(jsonList(r, "$.lines[0].pathA[*].name")).containsExactly("Cousine Test", "Onkel Test");
        assertThat(jsonList(r, "$.lines[0].pathB[*].name")).containsExactly("Ich Test", "Vater Test");
        // versetzte Generationen und unbekanntes Geschlecht
        assertThat(summary(kindDerCousine, ich)).isEqualTo("Nachwuchs Test ist Neffe bzw. Nichte 2. Grades von Ich Test.");
        assertThat(summary(ich, kindDerCousine)).isEqualTo("Ich Test ist Onkel 2. Grades von Nachwuchs Test.");
    }

    @Test
    void halfSiblingsOnlyWhenBothOtherParentsAreKnownAndDiffer() throws Exception {
        UUID zweiteFrau = person("Zweite", "FEMALE");
        UUID halb = person("Halb", "MALE");
        child(vater, marry(vater, zweiteFrau), halb, null);
        assertThat(summary(halb, ich)).isEqualTo("Halb Test ist Halbbruder von Ich Test.");
        // nur ein Elternteil bekannt: nichts behaupten, aber darauf hinweisen
        UUID solo = person("Solo", "FEMALE");
        UUID erste = person("Erste", "FEMALE");
        UUID zweite = person("Zwei", "MALE");
        child(solo, null, erste, null);
        child(solo, null, zweite, null);
        String r = relation(zweite, erste);
        assertThat(json(r, "$.summary")).isEqualTo("Zwei Test ist Bruder von Erste Test.");
        assertThat(jsonList(r, "$.notes[*]").toString()).contains("voll- oder halbblütig");
    }

    @Test
    void relationshipsByMarriage() throws Exception {
        UUID mannDerSchwester = person("Karl", "MALE");
        marry(schwester, mannDerSchwester);
        assertThat(summary(mannDerSchwester, ich)).isEqualTo("Karl Test ist Schwager von Ich Test.");
        assertThat(summary(mannDerSchwester, vater)).isEqualTo("Karl Test ist Schwiegersohn von Vater Test.");
        assertThat(summary(vater, mannDerSchwester)).isEqualTo("Vater Test ist Schwiegervater von Karl Test.");
        assertThat(summary(schwester, mannDerSchwester)).isEqualTo("Schwester Test ist Ehefrau von Karl Test.");

        UUID mannDerCousine = person("Paul", "MALE");
        marry(cousine, mannDerCousine);
        String r = relation(mannDerCousine, ich);
        assertThat(json(r, "$.kind")).isEqualTo("IN_LAW");
        assertThat(json(r, "$.summary")).isEqualTo("Paul Test ist Ehemann von Cousine Test, und Cousine Test ist Cousine 1. Grades von Ich Test.");
        assertThat(jsonList(r, "$.connection[*].person.name")).startsWith("Paul Test", "Cousine Test").endsWith("Ich Test");
    }

    @Test
    void adoptionIsNotReportedAsBloodRelation() throws Exception {
        UUID adoptiert = person("Adi", "MALE");
        child(vater, null, adoptiert, "ADOPTED");
        String r = relation(adoptiert, ich);
        assertThat(json(r, "$.kind")).isEqualTo("NON_BIOLOGICAL");
        assertThat(jsonList(r, "$.notes[*]").toString()).contains("Nicht blutsverwandt");
    }

    @Test
    void longChainsSameAndUnconnectedPersons() throws Exception {
        UUID fremd = person("Fremd", "FEMALE");
        String r = relation(fremd, ich);
        assertThat(json(r, "$.kind")).isEqualTo("NONE");
        assertThat(jsonList(r, "$.notes[*]").toString()).contains("fehlen");
        assertThat(json(relation(ich, ich), "$.kind")).isEqualTo("SAME");

        // zwei Heiraten Abstand: nur noch als Verbindungskette
        UUID bruderDesMannes = person("Bruno", "MALE");
        UUID schwiegereltern = marry(person("SvA", "MALE"), person("SvB", "FEMALE"));
        UUID mann = person("Gatte", "MALE");
        UUID svater = uuid(getJson("/api/families/" + schwiegereltern), "$.partners[0].person.id");
        child(svater, schwiegereltern, mann, null);
        child(svater, schwiegereltern, bruderDesMannes, null);
        marry(cousine, mann);
        marry(bruderDesMannes, fremd);
        String c = relation(fremd, ich);
        assertThat(json(c, "$.kind")).isEqualTo("CONNECTED");
        assertThat(jsonList(c, "$.connection[*].person.name")).startsWith("Fremd Test").endsWith("Ich Test");
        assertThat((String) json(c, "$.connection[1].link")).isEqualTo("Ehemann");
        // die Richtung jedes Schritts, damit der Stammbaum den Weg zeichnen kann
        assertThat((String) json(c, "$.connection[0].type")).isNull();
        assertThat((String) json(c, "$.connection[1].type")).isEqualTo("PARTNER");
        assertThat(jsonList(c, "$.connection[1:].type").stream().map(String::valueOf).toList()).contains("PARENT", "CHILD", "PARTNER");
    }

    @Test
    void personsOfAnotherTreeAreRejected() throws Exception {
        UUID other = newPerson(newTree("anderer " + UUID.randomUUID()), "X", "Y", "MALE", null, null);
        getJson("/api/trees/" + tree + "/relationship?from=" + other + "&to=" + ich, HttpStatus.NOT_FOUND);
    }

    @Test
    void rootPersonCanBeSetRemovedAndSurvivesRenameAndDeletion() throws Exception {
        String t = putJson("/api/trees/" + tree + "/root-person", "{\"personId\":\"" + ich + "\"}");
        assertThat(json(t, "$.rootPersonName")).isEqualTo("Ich Test");
        assertThat(json(putJson("/api/trees/" + tree, "{\"name\":\"Umbenannt\"}"), "$.rootPersonId")).isEqualTo(ich.toString());
        UUID other = newPerson(newTree("fremd " + UUID.randomUUID()), "X", "Y", "MALE", null, null);
        mvcPutExpectNotFound(other);
        assertThat(json(putJson("/api/trees/" + tree + "/root-person", "{\"personId\":null}"), "$.rootPersonId")).isNull();
        putJson("/api/trees/" + tree + "/root-person", "{\"personId\":\"" + ich + "\"}");
        deleteOk("/api/persons/" + ich);
        assertThat(json(getJson("/api/trees/" + tree), "$.rootPersonId")).isNull();
        putJson("/api/trees/" + tree + "/root-person", "{\"personId\":\"" + vater + "\"}");
        deleteOk("/api/trees/" + tree);
    }

    private void mvcPutExpectNotFound(UUID foreignPerson) throws Exception {
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put("/api/trees/" + tree + "/root-person")
                        .contentType(org.springframework.http.MediaType.APPLICATION_JSON).content("{\"personId\":\"" + foreignPerson + "\"}"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isNotFound());
    }
}
