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

/** Orte mit dem GOV abgleichen: einzeln (mit Kandidaten) und in einem Durchlauf fuer alle Orte eines Stammbaums. */
@Import(GovBulkIT.Config.class)
class GovBulkIT extends AbstractIT {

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

    @BeforeEach
    void reset() {
        person = null;
        SERVER.mode = "normal";
        jdbc.sql("delete from gov_objects").update();
        jdbc.sql("delete from gov_search_cache").update();
    }

    private UUID place(UUID tree, String name) throws Exception {
        return uuid(postJson("/api/places", "{\"treeId\":\"" + tree + "\",\"name\":\"" + name + "\"}"), "$.id");
    }

    /** Wie ein GEDCOM-Import: Ort mit undatierter, ungeprueft uebernommener Zugehoerigkeit zu einem uebergeordneten Ort. */
    private void undatedParent(UUID child, UUID parent) throws Exception {
        postJson("/api/places/" + child + "/affiliations", "{\"parentPlaceId\":\"" + parent + "\",\"validity\":\"UNDATED\",\"confidence\":\"UNVERIFIED\"}");
    }

    private UUID person;

    /** Ort, an dem ein Ereignis haengt (nur solche Orte gehoeren in den Sammelabgleich). */
    private UUID usedPlace(UUID tree, String name) throws Exception {
        UUID id = place(tree, name);
        if (person == null) {
            person = newPerson(tree, "Test", "Person", "MALE", null, null);
        }
        postJson("/api/persons/" + person + "/events", "{\"type\":\"RESI\",\"placeId\":\"" + id + "\"}");
        return id;
    }

    private String waitForJob(UUID jobId) throws Exception {
        for (int i = 0; i < 100; i++) {
            String v = getJson("/api/gov/bulk/" + jobId);
            if (!"RUNNING".equals(json(v, "$.state"))) {
                return v;
            }
            Thread.sleep(200);
        }
        throw new AssertionError("Abgleich wurde nicht fertig");
    }

    @Test
    void parentHierarchyDecidesBetweenSameNamedGovObjects() throws Exception {
        UUID tree = newTree("GOV Abgleich 1");
        UUID land = place(tree, "Musterland");
        UUID ort = place(tree, "Musterort");
        undatedParent(ort, land);

        String m = postJson("/api/gov/places/" + ort + "/match", "{}", HttpStatus.OK);
        assertThat(json(m, "$.status")).isEqualTo("MATCHED");
        assertThat(json(m, "$.govId")).isEqualTo("TEST_M1");          // nicht TEST_M2 (Anderland)
        assertThat(json(m, "$.reason").toString()).contains("überein");
        // nichts veraendert, solange nicht uebernommen wird
        assertThat(jsonList(getJson("/api/places/" + ort), "$.externalIds[*]")).isEmpty();
    }

    @Test
    void applyEnrichesExistingPlaceWithoutOverwritingOrDeletingAnything() throws Exception {
        UUID tree = newTree("GOV Abgleich 2");
        UUID land = place(tree, "Musterland");
        UUID ort = place(tree, "Musterort");
        undatedParent(ort, land);

        String p = postJson("/api/gov/places/" + ort + "/apply", "{\"govId\":\"TEST_M1\"}", HttpStatus.OK);
        assertThat(jsonList(p, "$.externalIds[*].identifier")).containsExactly("TEST_M1");
        assertThat(json(p, "$.typeCode")).isEqualTo("VILLAGE");
        assertThat(json(p, "$.latitude")).isEqualTo(50.1);
        // eigener Name unveraendert, GOV-Name nicht doppelt
        assertThat(jsonList(p, "$.names[*].name")).containsExactly("Musterort");
        // vorhandene ungepruefte Zugehoerigkeit bleibt, GOV-Zugehoerigkeit mit Zeitraum kommt dazu
        assertThat(jsonList(p, "$.affiliations[?(@.origin=='MANUAL')].validity")).containsExactly("UNDATED");
        assertThat(jsonList(p, "$.affiliations[?(@.origin=='GOV')].period.from")).containsExactly("1814");
        assertThat(jsonList(p, "$.sources[*].attribution").toString()).contains("GOV");
        // wiederholtes Uebernehmen ist idempotent
        String again = postJson("/api/gov/places/" + ort + "/apply", "{\"govId\":\"TEST_M1\"}", HttpStatus.OK);
        assertThat(jsonList(again, "$.affiliations[*].id")).hasSize(2);
        assertThat(jsonList(again, "$.externalIds[*].id")).hasSize(1);
        // anderes GOV-Objekt fuer denselben Ort wird abgelehnt
        postJson("/api/gov/places/" + ort + "/apply", "{\"govId\":\"TEST_M2\"}", HttpStatus.UNPROCESSABLE_ENTITY);
        // historische Abfrage nutzt jetzt die GOV-Daten
        assertThat(json(getJson("/api/places/" + ort + "/historical-context?date=1900"), "$.historicalChain.length()")).isEqualTo(1);
    }

    @Test
    void bulkRunMatchesUnambiguousPlacesAndListsTheRestForReview() throws Exception {
        UUID tree = newTree("GOV Abgleich 3");
        UUID land = usedPlace(tree, "Musterland");
        UUID einzel = usedPlace(tree, "Einzelort");
        undatedParent(einzel, land);
        UUID doppel = usedPlace(tree, "Doppelort");
        usedPlace(tree, "Nirgendwo");
        place(tree, "Ohne Ereignis");

        String started = postJson("/api/gov/bulk", "{\"treeId\":\"" + tree + "\"}", HttpStatus.ACCEPTED);
        assertThat(json(started, "$.total")).isEqualTo(4);
        String done = waitForJob(uuid(started, "$.id"));
        assertThat(json(done, "$.state")).isEqualTo("DONE");
        assertThat(json(done, "$.processed")).isEqualTo(4);
        assertThat(json(done, "$.matched")).isEqualTo(1);        // Einzelort (Hierarchie stimmt)
        assertThat(json(done, "$.ambiguous")).isEqualTo(1);      // Doppelort: zwei Kandidaten, kein Hinweis
        assertThat(json(done, "$.notFound")).isEqualTo(2);       // Musterland (nicht im GOV), Nirgendwo
        assertThat(json(done, "$.failed")).isEqualTo(0);

        assertThat(jsonList(getJson("/api/places/" + einzel), "$.externalIds[*].identifier")).containsExactly("TEST_E1");
        assertThat(jsonList(getJson("/api/places/" + doppel), "$.externalIds[*]")).isEmpty();   // nichts geraten
        String ambiguous = getJson("/api/gov/review?treeId=" + tree + "&tab=AMBIGUOUS");
        assertThat(jsonList(ambiguous, "$.content[*].candidates[*].govId")).containsExactlyInAnyOrder("TEST_D1", "TEST_D2");
        assertThat(jsonList(ambiguous, "$.content[*].candidates[*].modernLabel")).containsExactlyInAnyOrder("Doppelort, Musterland", "Doppelort, Anderland");
        assertThat(jsonList(getJson("/api/gov/review?treeId=" + tree + "&tab=NOT_FOUND"), "$.content[*].name"))
                .containsExactlyInAnyOrder("Musterland", "Nirgendwo");

        // zweiter Durchlauf: alles ist geprueft, nichts wird erneut gefragt
        String second = postJson("/api/gov/bulk", "{\"treeId\":\"" + tree + "\"}", HttpStatus.ACCEPTED);
        assertThat(json(waitForJob(uuid(second, "$.id")), "$.total")).isEqualTo(0);
        // nicht Gefundene nur auf ausdruecklichen Wunsch
        String retry = postJson("/api/gov/bulk", "{\"treeId\":\"" + tree + "\",\"mode\":\"RETRY_NOT_FOUND\"}", HttpStatus.ACCEPTED);
        assertThat(json(waitForJob(uuid(retry, "$.id")), "$.total")).isEqualTo(2);
        assertThat(json(getJson("/api/gov/bulk/latest?treeId=" + tree), "$.state")).isEqualTo("DONE");
    }

    @Test
    void outageStopsTheJobCleanlyAndLeavesAllDataUntouched() throws Exception {
        UUID tree = newTree("GOV Abgleich 4");
        for (String n : new String[]{"Ort A", "Ort B", "Ort C", "Ort D", "Ort E"}) {
            usedPlace(tree, n);
        }
        SERVER.mode = "html";   // keine JSON-Antwort
        String started = postJson("/api/gov/bulk", "{\"treeId\":\"" + tree + "\"}", HttpStatus.ACCEPTED);
        String done = waitForJob(uuid(started, "$.id"));
        assertThat(json(done, "$.state")).isEqualTo("FAILED");
        assertThat(json(done, "$.message").toString()).contains("nicht erreichbar").contains("fortsetzen");
        assertThat((Integer) json(done, "$.failed")).isGreaterThanOrEqualTo(3);
        assertThat(json(done, "$.matched")).isEqualTo(0);
        assertThat(json(getJson("/api/places?treeId=" + tree), "$.length()")).isEqualTo(5);
    }

    @Test
    void aMatchingCountryAloneIsNoProofAndAConcreteParentDecides() throws Exception {
        UUID tree = newTree("GOV Abgleich 5");
        UUID de = place(tree, "Germany");
        UUID kreis = place(tree, "Xhausen");
        undatedParent(kreis, de);
        UUID weit = place(tree, "Weitort");
        undatedParent(weit, kreis);
        UUID fremd = place(tree, "Fremdort");
        UUID yheim = place(tree, "Yheim");
        undatedParent(yheim, de);
        undatedParent(fremd, yheim);

        // Kreis Xhausen steht in der GOV-Kette von TEST_W2, nicht von TEST_W1 (nur Deutschland)
        String m = postJson("/api/gov/places/" + weit + "/match", "{}", HttpStatus.OK);
        assertThat(json(m, "$.status")).isEqualTo("MATCHED");
        assertThat(json(m, "$.govId")).isEqualTo("TEST_W2");

        // Fremdort: nur "Deutschland" stimmt - das reicht nicht, es wird nichts zugeordnet
        String f = postJson("/api/gov/places/" + fremd + "/match", "{}", HttpStatus.OK);
        assertThat(json(f, "$.status")).isEqualTo("AMBIGUOUS");
        assertThat(jsonList(f, "$.candidates[*].govId")).containsExactly("TEST_F1");
    }

    @Test
    void unlinkRemovesGovDataButKeepsOwnData() throws Exception {
        UUID tree = newTree("GOV Abgleich 6");
        UUID land = place(tree, "Musterland");
        UUID ort = place(tree, "Musterort");
        undatedParent(ort, land);
        postJson("/api/gov/places/" + ort + "/apply", "{\"govId\":\"TEST_M1\"}", HttpStatus.OK);

        // von Hand Uebernommenes gilt als bestaetigt und bleibt beim Zuruecksetzen erhalten
        String kept = postJson("/api/gov/unlink", "{\"treeId\":\"" + tree + "\"}", HttpStatus.OK);
        assertThat(json(kept, "$.placesUnlinked")).isEqualTo(0);
        String r = postJson("/api/gov/unlink", "{\"treeId\":\"" + tree + "\",\"includeConfirmed\":true}", HttpStatus.OK);
        assertThat(json(r, "$.placesUnlinked")).isEqualTo(1);
        assertThat((Integer) json(r, "$.orphanPlacesRemoved")).isGreaterThanOrEqualTo(1);   // vom GOV angelegte, nun unbenutzte Oberorte
        String p = getJson("/api/places/" + ort);
        assertThat(jsonList(p, "$.externalIds[*]")).isEmpty();
        assertThat(jsonList(p, "$.affiliations[*].origin")).containsExactly("MANUAL");
        assertThat(jsonList(p, "$.names[*].name")).containsExactly("Musterort");
        assertThat(json(p, "$.latitude")).isNull();
    }
}
