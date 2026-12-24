package de.vornfahren.gov;

import static org.assertj.core.api.Assertions.assertThat;

import de.vornfahren.support.AbstractIT;
import java.time.Instant;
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

/** GOV-Anbindung gegen den Mock-Adapter: Suche, Cache in PostgreSQL, Import, Fehlerverhalten bei Ausfall. */
@Import(GovIT.StubConfig.class)
class GovIT extends AbstractIT {

    @TestConfiguration
    static class StubConfig {
        @Bean
        @Primary
        StubGovGateway stubGovGateway() {
            return new StubGovGateway();
        }
    }

    @Autowired
    StubGovGateway gateway;
    @Autowired
    JdbcClient jdbc;

    @BeforeEach
    void reset() {
        gateway.down = false;
        gateway.enabled = true;
        gateway.searchCalls.set(0);
        gateway.fetchCalls.set(0);
        jdbc.sql("delete from gov_objects").update();
        jdbc.sql("delete from gov_search_cache").update();
    }

    @Test
    void searchIsCachedInPostgresAndServedWithoutCallingGovAgain() throws Exception {
        String first = getJson("/api/gov/search?q=Neugraben");
        assertThat(json(first, "$.available")).isEqualTo(true);
        assertThat(jsonList(first, "$.hits[*].govId")).containsExactly("TEST_NEUGRABEN");
        assertThat(json(first, "$.attribution").toString()).contains("GOV");
        assertThat(gateway.searchCalls.get()).isEqualTo(1);

        getJson("/api/gov/search?q=neugraben");   // gleiche Anfrage (Gross-/Kleinschreibung) -> Cache
        assertThat(gateway.searchCalls.get()).isEqualTo(1);
        assertThat(jdbc.sql("select count(*) from gov_search_cache").query(Integer.class).single()).isEqualTo(1);
    }

    @Test
    void objectDetailsAreCachedWithNamesTypesAndRelations() throws Exception {
        String o = getJson("/api/gov/objects/TEST_NEUGRABEN");
        assertThat(jsonList(o, "$.names[*].name")).containsExactlyInAnyOrder("Neugraben", "Nygraven");
        assertThat(jsonList(o, "$.relations[*].parentGovId")).contains("TEST_HANNOVER", "TEST_HAMBURG");
        getJson("/api/gov/objects/TEST_NEUGRABEN");
        assertThat(gateway.fetchCalls.get()).isEqualTo(1);
        assertThat(jdbc.sql("select count(*) from gov_object_relations where gov_id = 'TEST_NEUGRABEN'").query(Integer.class).single()).isEqualTo(3);
        getJson("/api/gov/objects/GIBT_ES_NICHT", HttpStatus.NOT_FOUND);
    }

    @Test
    void dateBasedHistoricalQueryDirectlyOnGovData() throws Exception {
        String c = getJson("/api/gov/objects/TEST_NEUGRABEN/historical-context?date=1854-06-12");
        assertThat(json(c, "$.historicalLabel")).isEqualTo("Neugraben, Königreich Hannover");
        assertThat(json(c, "$.certainty")).isEqualTo("CERTAIN");
        // historischer Name zum Zeitpunkt
        assertThat(json(c, "$.historicalName")).isIn("Neugraben", "Nygraven");
        assertThat(json(getJson("/api/gov/objects/TEST_NEUGRABEN/historical-context?date=1950"), "$.historicalLabel")).isEqualTo("Neugraben, Hamburg");
        // Angabe ohne verstaendliche Zeit ("sometime") wird nie geraten: kein Eintrag in der historischen Kette
        assertThat(getJson("/api/gov/objects/TEST_NEUGRABEN/historical-context?date=1854")).doesNotContain("Unbekannter Kreis\",\"typeCode\":\"DISTRICT\",\"kind\":\"ADMINISTRATIVE\",\"evidence\":\"CERTAIN");
    }

    @Test
    void placeSuggestionsIncludeGovCandidatesWithHistoricalContext() throws Exception {
        UUID tree = newTree("GOV Vorschläge");
        String r = getJson("/api/places/search?treeId=" + tree + "&q=Neugraben&date=1854");
        assertThat(json(r, "$.govEnabled")).isEqualTo(true);
        assertThat(json(r, "$.govAvailable")).isEqualTo(true);
        assertThat(jsonList(r, "$.candidates[*].source")).containsExactly("GOV");
        assertThat(json(r, "$.candidates[0].historicalLabel")).isEqualTo("Neugraben, Königreich Hannover");
        assertThat(json(r, "$.candidates[0].modernLabel").toString()).startsWith("Neugraben");
        assertThat(json(r, "$.attribution").toString()).contains("GOV");
    }

    @Test
    void importCreatesLocalPlaceWithHistoricalNamesAffiliationsAndGovId() throws Exception {
        UUID tree = newTree("GOV Import");
        String place = postJson("/api/places/from-gov", "{\"treeId\":\"" + tree + "\",\"govId\":\"TEST_NEUGRABEN\"}");
        UUID id = uuid(place, "$.id");

        assertThat(json(place, "$.origin")).isEqualTo("GOV");
        assertThat(jsonList(place, "$.externalIds[*].identifier")).containsExactly("TEST_NEUGRABEN");
        assertThat(jsonList(place, "$.externalIds[*].system")).containsExactly("GOV");
        assertThat(jsonList(place, "$.names[*].name")).containsExactlyInAnyOrder("Neugraben", "Nygraven");
        assertThat(jsonList(place, "$.names[?(@.name=='Nygraven')].period.to")).containsExactly("1866");
        assertThat(jsonList(place, "$.names[?(@.name=='Nygraven')].language")).containsExactly("nds");
        assertThat(jsonList(place, "$.affiliations[*].parentName")).contains("Königreich Hannover", "Hamburg");
        assertThat(jsonList(place, "$.sources[*].attribution").toString()).contains("GOV");
        assertThat(jsonList(place, "$.sources[*].url").toString()).contains("TEST_NEUGRABEN");

        // Historische Abfrage auf dem lokal uebernommenen Ort
        String c = getJson("/api/places/" + id + "/historical-context?date=1854-06-12");
        assertThat(json(c, "$.historicalLabel")).isEqualTo("Neugraben, Königreich Hannover");
        // Angabe mit unverstaendlicher GOV-Zeit bleibt undatiert und ohne historische Wirkung, aber nicht verloren
        assertThat(jsonList(place, "$.affiliations[?(@.parentName=='Unbekannter Kreis')].validity")).containsExactly("UNDATED");

        // zweiter Import desselben GOV-Objekts erzeugt keinen Duplikat-Ort
        String again = postJson("/api/places/from-gov", "{\"treeId\":\"" + tree + "\",\"govId\":\"TEST_NEUGRABEN\"}");
        assertThat(json(again, "$.id")).isEqualTo(id.toString());
        assertThat(json(getJson("/api/places?treeId=" + tree + "&q=Hamburg"), "$.length()")).isEqualTo(1);
        // lokale Suche findet den Ort jetzt auch ohne GOV
        gateway.down = true;
        String offline = getJson("/api/places/search?treeId=" + tree + "&q=Neugraben&date=1854");
        assertThat(jsonList(offline, "$.candidates[*].source")).contains("LOCAL");
        assertThat(jsonList(offline, "$.candidates[?(@.source=='LOCAL')].historicalLabel")).containsExactly("Neugraben, Königreich Hannover");
    }

    @Test
    void unavailableGovDegradesGracefullyForSearchAndReportsServiceUnavailableForDetails() throws Exception {
        UUID tree = newTree("GOV Ausfall");
        gateway.down = true;

        String r = getJson("/api/places/search?treeId=" + tree + "&q=Neugraben&date=1854");
        assertThat(json(r, "$.govEnabled")).isEqualTo(true);
        assertThat(json(r, "$.govAvailable")).isEqualTo(false);
        assertThat(json(r, "$.govMessage").toString()).contains("nicht erreichbar");
        assertThat(jsonList(r, "$.candidates[*]")).isEmpty();

        // direkter Abruf: 503 mit verstaendlicher Meldung, Anwendung bleibt bedienbar
        String err = getJson("/api/gov/objects/TEST_NEUGRABEN", HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(json(err, "$.detail").toString()).contains("GOV").contains("lokalen Daten");
        postJson("/api/places/from-gov", "{\"treeId\":\"" + tree + "\",\"govId\":\"TEST_NEUGRABEN\"}", HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(json(getJson("/api/persons?treeId=" + tree), "$.totalElements")).isEqualTo(0);   // Rest funktioniert
        postJson("/api/places", "{\"treeId\":\"" + tree + "\",\"name\":\"Lokaler Ort\"}");
    }

    @Test
    void staleCacheIsUsedWhenGovBecomesUnreachable() throws Exception {
        getJson("/api/gov/search?q=Neugraben");
        getJson("/api/gov/objects/TEST_NEUGRABEN");
        // Cache kuenstlich veralten lassen
        jdbc.sql("update gov_search_cache set fetched_at = :t").param("t", java.sql.Timestamp.from(Instant.now().minusSeconds(40L * 86400))).update();
        jdbc.sql("update gov_objects set fetched_at = :t").param("t", java.sql.Timestamp.from(Instant.now().minusSeconds(40L * 86400))).update();
        gateway.down = true;

        String s = getJson("/api/gov/search?q=Neugraben");
        assertThat(json(s, "$.available")).isEqualTo(false);
        assertThat(json(s, "$.fromStaleCache")).isEqualTo(true);
        assertThat(jsonList(s, "$.hits[*].govId")).containsExactly("TEST_NEUGRABEN");
        assertThat(jsonList(getJson("/api/gov/objects/TEST_NEUGRABEN"), "$.names[*].name")).contains("Neugraben");
    }

    @Test
    void staleCacheIsRefreshedWhenGovIsReachable() throws Exception {
        getJson("/api/gov/objects/TEST_HAMBURG");
        assertThat(gateway.fetchCalls.get()).isEqualTo(1);
        jdbc.sql("update gov_objects set fetched_at = :t").param("t", java.sql.Timestamp.from(Instant.now().minusSeconds(40L * 86400))).update();
        getJson("/api/gov/objects/TEST_HAMBURG");
        assertThat(gateway.fetchCalls.get()).isEqualTo(2);
    }

    @Test
    void govStatusReflectsConfiguration() throws Exception {
        assertThat(json(getJson("/api/gov/status"), "$.enabled")).isEqualTo(true);
        gateway.enabled = false;
        assertThat(json(getJson("/api/gov/status"), "$.enabled")).isEqualTo(false);
    }
}
