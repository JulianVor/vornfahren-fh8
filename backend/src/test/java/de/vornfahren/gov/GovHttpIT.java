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

/** Gesamtablauf mit dem echten HTTP-Adapter gegen einen lokalen Testserver (Format der GOV-OpenAPI). */
@Import(GovHttpIT.Config.class)
class GovHttpIT extends AbstractIT {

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
            factory.setReadTimeout(java.time.Duration.ofSeconds(1));
            return new GovHttpGateway(RestClient.builder().baseUrl(SERVER.baseUrl()).requestFactory(factory).build());
        }
    }

    @Autowired
    JdbcClient jdbc;

    @BeforeEach
    void reset() {
        SERVER.mode = "normal";
        jdbc.sql("delete from gov_objects").update();
        jdbc.sql("delete from gov_search_cache").update();
    }

    @Test
    void searchSuggestsGovCandidatesWithDateBasedHistoricalContext() throws Exception {
        UUID tree = newTree("GOV HTTP");
        String r = getJson("/api/places/search?treeId=" + tree + "&q=Neugraben&date=1854-06-12");
        assertThat(json(r, "$.govAvailable")).isEqualTo(true);
        assertThat(jsonList(r, "$.candidates[*].source")).containsExactly("GOV");
        assertThat(json(r, "$.candidates[0].historicalLabel")).isEqualTo("Neugraben, Gemeinde Neugraben, Königreich Hannover");
        assertThat(json(r, "$.candidates[0].certainty")).isEqualTo("CERTAIN");
        assertThat(json(r, "$.candidates[0].modernLabel")).isEqualTo("Neugraben, Hamburg, Deutschland");
        assertThat(json(r, "$.candidates[0].typeLabel")).isEqualTo("Ortsteil / Wohnplatz");
    }

    @Test
    void dateQueriesOnGovDataRespectDayExactAndYearLevelBoundaries() throws Exception {
        getJson("/api/gov/objects/TEST_N");
        String day = "/api/gov/objects/TEST_N/historical-context?date=";
        // 31.03.1938: die Gemeinde gilt noch (Ende tagesgenau), deren Koenigreich-Zugehoerigkeit endete schon 1866
        assertThat(json(getJson(day + "1938-03-31"), "$.historicalLabel")).isEqualTo("Neugraben, Gemeinde Neugraben");
        // 1938-04-01 (Tagesgenau): Hamburg gilt sicher, die Gemeinde nicht mehr
        String after = getJson(day + "1938-04-01");
        assertThat(json(after, "$.historicalLabel")).isEqualTo("Neugraben, Hamburg, Deutschland");
        assertThat(json(after, "$.certainty")).isEqualTo("CERTAIN");
        // Ende der Koenigreich-Zugehoerigkeit nur als Jahr bekannt: 1866 ist unsicher
        String uncertain = getJson("/api/gov/objects/TEST_GEM/historical-context?date=1866-06-01");
        assertThat(json(uncertain, "$.certainty")).isEqualTo("POSSIBLE");
        // vor 1814 keine belegte Zugehoerigkeit
        assertThat(json(getJson("/api/gov/objects/TEST_N/historical-context?date=1800"), "$.certainty")).isEqualTo("UNKNOWN");
    }

    @Test
    void importCreatesLocalPlaceWithTypeNamesPositionAndAffiliations() throws Exception {
        UUID tree = newTree("GOV HTTP Import");
        String p = postJson("/api/places/from-gov", "{\"treeId\":\"" + tree + "\",\"govId\":\"TEST_N\"}");
        assertThat(json(p, "$.typeCode")).isEqualTo("LOCALITY");
        assertThat(json(p, "$.latitude")).isEqualTo(53.47);
        assertThat(jsonList(p, "$.names[*].name")).containsExactlyInAnyOrder("Neugraben", "Graby");
        assertThat(jsonList(p, "$.names[?(@.name=='Graby')].period.from")).containsExactly("1945");
        assertThat(jsonList(p, "$.affiliations[*].parentName")).contains("Gemeinde Neugraben", "Hamburg");
        assertThat(jsonList(p, "$.affiliations[?(@.parentName=='Kirchengemeinde Test')].validity")).containsExactly("UNDATED");
        assertThat(jsonList(p, "$.externalIds[*].identifier")).containsExactly("TEST_N");
        // Zeitraum mit Tagesgenauigkeit uebernommen
        assertThat(jsonList(p, "$.affiliations[?(@.parentName=='Hamburg')].period.from")).containsExactly("1938-04-01");
        UUID id = uuid(p, "$.id");
        assertThat(json(getJson("/api/places/" + id + "/historical-context?date=1854"), "$.historicalLabel"))
                .isEqualTo("Neugraben, Gemeinde Neugraben, Königreich Hannover");
    }

    @Test
    void nonJsonAnswerOrOutageDoesNotBreakTheApplication() throws Exception {
        UUID tree = newTree("GOV HTTP Ausfall");
        SERVER.mode = "html";   // z. B. Bot-Schutz-Seite statt JSON
        String r = getJson("/api/places/search?treeId=" + tree + "&q=Neugraben&date=1854");
        assertThat(json(r, "$.govAvailable")).isEqualTo(false);
        assertThat(jsonList(r, "$.candidates[*]")).isEmpty();
        getJson("/api/gov/objects/TEST_KIRCHE", HttpStatus.SERVICE_UNAVAILABLE);
        postJson("/api/places", "{\"treeId\":\"" + tree + "\",\"name\":\"Lokal\"}");
    }
}
