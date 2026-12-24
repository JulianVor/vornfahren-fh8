package de.vornfahren.gov;

import static org.assertj.core.api.Assertions.assertThat;

import de.vornfahren.gov.http.GovHttpGateway;
import de.vornfahren.gov.http.GovTestServer;
import de.vornfahren.support.AbstractIT;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.client.RestClient;

/** Zuordnungsregeln ("im Zweifel mehrdeutig"), gespeicherte Arbeitsliste und Ausblenden der GOV-Hilfsorte. */
@Import(PlaceReviewIT.Config.class)
class PlaceReviewIT extends AbstractIT {

    static final GovTestServer SERVER;

    static {
        try {
            SERVER = new GovTestServer();
        } catch (java.io.IOException e) {
            throw new IllegalStateException(e);
        }
    }

    @TestConfiguration
    static class Config {
        @Bean
        @Primary
        GovGateway httpGateway() {
            var factory = new org.springframework.http.client.JdkClientHttpRequestFactory();
            factory.setReadTimeout(java.time.Duration.ofSeconds(2));
            return new GovHttpGateway(RestClient.builder().baseUrl(SERVER.baseUrl()).requestFactory(factory).build());
        }
    }

    @Autowired
    JdbcClient jdbc;

    private UUID tree;
    private UUID person;

    @BeforeEach
    void setUp() throws Exception {
        SERVER.mode = "normal";
        jdbc.sql("delete from gov_objects").update();
        jdbc.sql("delete from gov_search_cache").update();
        tree = newTree("Arbeitsliste " + UUID.randomUUID());
        person = newPerson(tree, "Test", "Person", "MALE", null, null);
    }

    /** Legt "Ort > Eltern..." an wie ein GEDCOM-Import und haengt events Ereignisse an den Ort. */
    private UUID place(String name, UUID parent, int events) throws Exception {
        UUID id = uuid(postJson("/api/places", "{\"treeId\":\"" + tree + "\",\"name\":\"" + name + "\"}"), "$.id");
        if (parent != null) {
            postJson("/api/places/" + id + "/affiliations", "{\"parentPlaceId\":\"" + parent + "\",\"validity\":\"UNDATED\",\"confidence\":\"UNVERIFIED\"}");
        }
        for (int i = 0; i < events; i++) {
            postJson("/api/persons/" + person + "/events", "{\"type\":\"RESI\",\"placeId\":\"" + id + "\"}");
        }
        return id;
    }

    private String match(UUID place) throws Exception {
        return postJson("/api/gov/places/" + place + "/match", "{}", HttpStatus.OK);
    }

    private String decide(UUID place, String body) throws Exception {
        return postJson("/api/gov/review/" + place + "/decision", body, HttpStatus.OK);
    }

    private String bulk(String mode) throws Exception {
        String started = postJson("/api/gov/bulk", "{\"treeId\":\"" + tree + "\",\"mode\":\"" + mode + "\"}", HttpStatus.ACCEPTED);
        UUID id = uuid(started, "$.id");
        for (int i = 0; i < 100; i++) {
            String v = getJson("/api/gov/bulk/" + id);
            if (!"RUNNING".equals(json(v, "$.state"))) {
                return v;
            }
            Thread.sleep(100);
        }
        throw new AssertionError("Abgleich wurde nicht fertig");
    }

    private String summary() throws Exception {
        return getJson("/api/gov/review/summary?treeId=" + tree);
    }

    // ------------------------------------------------------------------ Regeln

    @Test
    void cityStateNamedTwiceIsClear() throws Exception {
        // "Einstadt, Einstadt, Deutschland": die Namenssuche kennt nur ein Dorf, die gezielte Suche das Bundesland
        UUID germany = place("Deutschland", null, 0);
        String one = match(place("Einstadt", place("Einstadt", germany, 0), 1));
        assertThat(json(one, "$.status")).isEqualTo("MATCHED");
        assertThat(json(one, "$.govId")).isEqualTo("TEST_CS");
        assertThat(json(one, "$.candidates[0].name")).isEqualTo("Einstadt");
        String two = match(place("Zweistadt", place("Zweistadt", germany, 0), 1));
        assertThat(json(two, "$.govId")).as("die Stadt, nicht das Land").isEqualTo("TEST_BS");
    }

    @Test
    void secondPlaceOfThatNameOutsideTheLandKeepsItOpen() throws Exception {
        UUID germany = place("Deutschland", null, 0);
        String m = match(place("Dreistadt", place("Dreistadt", germany, 0), 1));
        assertThat(json(m, "$.reason").toString()).doesNotContain("Stadtstaat");
    }

    @Test
    void cityStateRuleNeedsTheDoubleNameAndARealLand() throws Exception {
        UUID germany = place("Deutschland", null, 0);
        // ohne die zweite Nennung bleibt es bei den allgemeinen Regeln
        assertThat(json(match(place("Einstadt", germany, 1)), "$.govId")).isNotEqualTo("TEST_CS");
        String province = match(place("Provinzname", place("Provinzname", germany, 0), 1));
        assertThat(json(province, "$.reason").toString()).doesNotContain("Stadtstaat");
        // anderer Staat als der genannte
        String elsewhere = match(place("Einstadt", place("Einstadt", place("Fantasiereich", null, 0), 0), 1));
        assertThat(json(elsewhere, "$.govId")).isNotEqualTo("TEST_CS");
    }

    @Test
    void twoFittingObjectsStayAmbiguousEvenIfOneIsAVillage() throws Exception {
        UUID ort = place("Paarort", place("Xhausen", null, 0), 1);
        String m = match(ort);
        assertThat(json(m, "$.status")).isEqualTo("AMBIGUOUS");
        assertThat(json(m, "$.govId")).isNull();
        assertThat(jsonList(m, "$.candidates[*].govId")).containsExactlyInAnyOrder("TEST_P1", "TEST_P2");
        assertThat(json(m, "$.reason").toString()).contains("passen gleich gut");
    }

    @Test
    void everyOwnParentMustFit() throws Exception {
        UUID land = place("Niemandsland", null, 0);
        UUID ort = place("Weitort", place("Xhausen", land, 0), 1);
        assertThat(json(match(ort), "$.status")).isEqualTo("AMBIGUOUS");
    }

    @Test
    void statesAndSupranationalNamesAreNeverEvidence() throws Exception {
        UUID eu = place("Europäische Union", null, 0);
        UUID brd = place("Bundesrepublik Deutschland", eu, 0);
        UUID fremd = place("Fremdort", place("Yheim", brd, 0), 1);
        assertThat(json(match(fremd), "$.status")).isEqualTo("AMBIGUOUS");
        UUID nurStaat = place("Weitort", brd, 1);
        assertThat(json(match(nurStaat), "$.status")).isEqualTo("AMBIGUOUS");
        // auch ein unbekannter Name, der laut GOV-Objektart ein reiner Staat ist, beweist nichts
        UUID grenz = place("Grenzort", place("Fantasiereich", null, 0), 1);
        assertThat(json(match(grenz), "$.status")).isEqualTo("AMBIGUOUS");
    }

    @Test
    void onlyOwnStatementsCountSoTheOrderDoesNotMatter() throws Exception {
        UUID de = place("Germany", null, 0);
        UUID yheim = place("Yheim", de, 0);
        UUID fremd = place("Fremdort", yheim, 1);
        String before = match(fremd);
        // Elternort wird verknuepft und erhaelt GOV-Namen und -Zugehoerigkeiten
        postJson("/api/gov/places/" + yheim + "/apply", "{\"govId\":\"TEST_W2\"}", HttpStatus.OK);
        assertThat(json(getJson("/api/gov/review/" + fremd), "$.path")).isEqualTo("Fremdort · Yheim · Germany");
        assertThat(json(match(fremd), "$.status")).isEqualTo(json(before, "$.status")).isEqualTo("AMBIGUOUS");
    }

    @Test
    void oneCityRepresentedByServeralGovObjectsIsUnambiguous() throws Exception {
        String m = match(place("Doppelstadt", place("Xhausen", null, 0), 1));
        assertThat(json(m, "$.status")).isEqualTo("MATCHED");
        assertThat(json(m, "$.govId")).isEqualTo("TEST_SX");   // Siedlungspunkt mit Koordinaten, Teil der Stadt
        assertThat(json(m, "$.reason").toString()).contains("desselben Orts");
    }

    @Test
    void aVillageNeverDisplacesADistrictOfTheSameName() throws Exception {
        String m = match(place("Kreisname", place("Xhausen", null, 0), 1));
        assertThat(json(m, "$.status")).isEqualTo("AMBIGUOUS");
        assertThat(jsonList(m, "$.candidates[*].govId")).containsExactlyInAnyOrder("TEST_V1", "TEST_VD");
    }

    @Test
    void spellingWithUmlautIsADifferentName() throws Exception {
        String m = match(place("Hannover", place("Xhausen", null, 0), 1));
        assertThat(json(m, "$.status")).isEqualTo("MATCHED");
        assertThat(json(m, "$.govId")).isEqualTo("TEST_U2");
    }

    @Test
    void placeMissingInTheNameSearchIsFoundNearRelatedObjects() throws Exception {
        UUID ort = place("Inselort", place("Xhausen", null, 0), 1);
        String m = match(ort);
        assertThat(json(m, "$.status")).isEqualTo("MATCHED");
        assertThat(json(m, "$.govId")).isEqualTo("TEST_IW");
        // dieselben Regeln gelten weiter: unter anderen uebergeordneten Orten wird nichts zugeordnet
        assertThat(json(match(place("Inselort", place("Yheim", null, 0), 1)), "$.status")).isNotEqualTo("MATCHED");
    }

    @Test
    void positionIsTakenFromThePositionServiceIfTheObjectHasNone() throws Exception {
        UUID ort = place("Lageort", place("Xhausen", null, 0), 1);
        decide(ort, "{\"action\":\"LINK\",\"govId\":\"TEST_NP\"}");
        String p = getJson("/api/places/" + ort);
        assertThat(json(p, "$.latitude")).isEqualTo(52.5);
        assertThat(json(p, "$.longitude")).isEqualTo(9.5);
    }

    @Test
    void placesThatDoNotFitTheOwnStatementsAreNotOffered() throws Exception {
        // Musterort gibt es in Musterland und Anderland; beide Eltern zusammen passen zu keinem ganz
        UUID ort = place("Musterort", place("Musterland", place("Sonstwo", null, 0), 0), 1);
        String m = match(ort);
        assertThat(json(m, "$.status")).isEqualTo("AMBIGUOUS");
        assertThat(jsonList(m, "$.candidates[*].govId")).containsExactly("TEST_M1");
        assertThat(json(m, "$.reason").toString()).contains("ausgeblendet");
    }

    @Test
    void openResultsCanBeCheckedAgainButRejectedLinksStayUntouched() throws Exception {
        UUID alt = place("Einzelort", place("Musterland", null, 0), 2);
        UUID verworfen = place("Doppelstadt", place("Xhausen", null, 0), 1);
        // wie unter aelteren Regeln als mehrdeutig gespeichert
        jdbc.sql("insert into place_review (place_id, tree_id, status, rules_version) values (:p, :t, 'AMBIGUOUS', 3)")
                .param("p", alt).param("t", tree).update();
        decide(verworfen, "{\"action\":\"LINK\",\"govId\":\"TEST_SX\"}");
        decide(verworfen, "{\"action\":\"UNLINK\"}");

        String job = bulk("RECHECK_OPEN");
        assertThat(json(job, "$.total")).isEqualTo(1);
        assertThat(json(job, "$.matched")).isEqualTo(1);
        assertThat(jsonList(getJson("/api/places/" + verworfen), "$.externalIds[*]")).isEmpty();
        assertThat(json(bulk("RECHECK_OPEN"), "$.total")).isEqualTo(0);
    }

    // ------------------------------------------------------------------ Arbeitsliste

    @Test
    void decisionsArePersistedCountDownAndCanBeUndone() throws Exception {
        UUID doppel = place("Doppelort", null, 3);
        UUID nirgends = place("Nirgendwo", null, 2);
        UUID dokumente = place("Siehe Dokumente", null, 1);
        place("Zwischenstufe", null, 0);   // ohne Ereignis: keine Arbeit

        String s = summary();
        assertThat(json(s, "$.totalPlaces")).isEqualTo(3);
        assertThat(json(s, "$.counts.UNCHECKED")).isEqualTo(3);
        bulk("NEW");
        s = summary();
        assertThat(json(s, "$.counts.AMBIGUOUS")).isEqualTo(1);
        assertThat(json(s, "$.counts.NOT_FOUND")).isEqualTo(2);
        assertThat(json(s, "$.done")).isEqualTo(0);
        assertThat(json(s, "$.openEvents")).isEqualTo(6);

        String d = decide(doppel, "{\"action\":\"LINK\",\"govId\":\"TEST_D2\"}");
        assertThat(json(d, "$.status")).isEqualTo("CONFIRMED");
        assertThat(json(d, "$.linkedGovId")).isEqualTo("TEST_D2");
        assertThat(json(d, "$.canUndo")).isEqualTo(true);
        decide(nirgends, "{\"action\":\"NO_GOV\"}");
        decide(dokumente, "{\"action\":\"NOT_A_PLACE\"}");
        s = summary();
        assertThat(json(s, "$.done")).isEqualTo(3);
        assertThat(json(s, "$.openEvents")).isEqualTo(0);
        assertThat(json(s, "$.counts.AMBIGUOUS")).isEqualTo(0);
        // entschiedene Orte werden nie erneut geprueft
        assertThat(json(bulk("NEW"), "$.total")).isEqualTo(0);
        assertThat(json(bulk("RETRY_NOT_FOUND"), "$.total")).isEqualTo(0);

        // Rueckgaengig: Verknuepfung und alter Stand samt Kandidaten sind wieder da
        String undone = decide(doppel, "{\"action\":\"REOPEN\"}");
        assertThat(json(undone, "$.status")).isEqualTo("AMBIGUOUS");
        assertThat(json(undone, "$.linkedGovId")).isNull();
        assertThat(jsonList(undone, "$.candidates[*].govId")).containsExactlyInAnyOrder("TEST_D1", "TEST_D2");
        assertThat(jsonList(getJson("/api/places/" + doppel), "$.externalIds[*]")).isEmpty();
        postJson("/api/gov/review/" + doppel + "/decision", "{\"action\":\"REOPEN\"}", HttpStatus.UNPROCESSABLE_ENTITY);

        // Zurueckstellen, anderes Objekt waehlen, verwerfen
        assertThat(json(decide(doppel, "{\"action\":\"DEFER\"}"), "$.tab")).isEqualTo("DEFERRED");
        decide(doppel, "{\"action\":\"LINK\",\"govId\":\"TEST_D1\"}");
        String switched = decide(doppel, "{\"action\":\"LINK\",\"govId\":\"TEST_D2\"}");
        assertThat(jsonList(getJson("/api/places/" + doppel), "$.externalIds[*].identifier")).containsExactly("TEST_D2");
        assertThat(json(decide(doppel, "{\"action\":\"REOPEN\"}"), "$.linkedGovId")).isEqualTo("TEST_D1");
        assertThat(json(switched, "$.linkedGovId")).isEqualTo("TEST_D2");
        String rejected = decide(doppel, "{\"action\":\"UNLINK\"}");
        assertThat(json(rejected, "$.status")).isEqualTo("AMBIGUOUS");
        assertThat(json(rejected, "$.linkedGovId")).isNull();
    }

    @Test
    void auditFlagsUnsureLinksWithoutChangingDataAndTheyCanBeTurnedAmbiguous() throws Exception {
        UUID land = place("Musterland", null, 0);
        UUID sicher = place("Einzelort", land, 2);
        UUID unsicher = place("Doppelort", null, 5);
        // wie ein frueherer, zu grosszuegiger Abgleich: verknuepft, zur Kontrolle
        for (var e : new Object[][]{{sicher, "TEST_E1"}, {unsicher, "TEST_D1"}}) {
            postJson("/api/gov/places/" + e[0] + "/apply", "{\"govId\":\"" + e[1] + "\"}", HttpStatus.OK);
            jdbc.sql("update place_review set status = 'AUTO_MATCHED' where place_id = :p").param("p", e[0]).update();
        }

        String job = bulk("AUDIT");
        assertThat(json(job, "$.matched")).isEqualTo(1);
        assertThat(json(job, "$.ambiguous")).isEqualTo(1);
        assertThat(jsonList(getJson("/api/places/" + unsicher), "$.externalIds[*].identifier")).containsExactly("TEST_D1");   // unveraendert
        String control = getJson("/api/gov/review?treeId=" + tree + "&tab=CONTROL");
        assertThat(jsonList(control, "$.content[*].name")).containsExactly("Doppelort", "Einzelort");   // Auffaellige zuerst
        assertThat(jsonList(control, "$.content[*].flagged")).containsExactly(true, false);
        assertThat(json(summary(), "$.flagged")).isEqualTo(1);

        assertThat(json(postJson("/api/gov/review/unlink-flagged?treeId=" + tree, "{}", HttpStatus.OK), "$.unlinked")).isEqualTo(1);
        assertThat(jsonList(getJson("/api/places/" + unsicher), "$.externalIds[*]")).isEmpty();
        assertThat(jsonList(getJson("/api/gov/review?treeId=" + tree + "&tab=AMBIGUOUS"), "$.content[*].name")).containsExactly("Doppelort");
        assertThat(jsonList(getJson("/api/places/" + sicher), "$.externalIds[*].identifier")).containsExactly("TEST_E1");
    }

    @Test
    void searchingUnderAnotherNameOffersCandidatesButAssignsNothing() throws Exception {
        UUID ort = place("Falschgeschrieben", null, 1);
        bulk("NEW");
        String m = getJson("/api/gov/review/" + ort + "/candidates?name=Doppelort");
        assertThat(jsonList(m, "$.candidates[*].govId")).containsExactlyInAnyOrder("TEST_D1", "TEST_D2");
        assertThat(jsonList(getJson("/api/places/" + ort), "$.externalIds[*]")).isEmpty();
        assertThat(json(getJson("/api/gov/review/" + ort), "$.status")).isEqualTo("NOT_FOUND");
    }

    // ------------------------------------------------------------------ Hilfsorte

    @Test
    void govHelperLevelsAreHiddenInListAndSuggestions() throws Exception {
        UUID land = place("Musterland", null, 0);
        UUID ort = place("Einzelort", land, 2);
        decide(ort, "{\"action\":\"LINK\",\"govId\":\"TEST_E1\"}");   // legt "Musterland" als GOV-Ebene an

        String own = getJson("/api/places/overview?treeId=" + tree);
        assertThat(jsonList(own, "$.content[*].origin")).doesNotContain("GOV");
        assertThat(json(own, "$.totalElements")).isEqualTo(2);
        assertThat(json(own, "$.content[0].eventCount")).isEqualTo(2);   // meistgenutzte zuerst
        assertThat(json(own, "$.content[0].govLinked")).isEqualTo(true);
        String all = getJson("/api/places/overview?treeId=" + tree + "&includeGovLevels=true");
        assertThat(jsonList(all, "$.content[*].origin")).contains("GOV");

        String suggestions = getJson("/api/places/search?treeId=" + tree + "&q=Musterland&includeGov=false");
        assertThat(jsonList(suggestions, "$.candidates[*].placeId")).containsExactly(land.toString());
        // Hilfsorte stehen nicht in der Arbeitsliste
        assertThat(json(summary(), "$.counts.CONTROL")).isEqualTo(0);
        assertThat(json(summary(), "$.totalPlaces")).isEqualTo(1);
    }
}
