package de.vornfahren.gov;

import static org.assertj.core.api.Assertions.assertThat;

import de.vornfahren.gov.http.GovHttpGateway;
import de.vornfahren.gov.http.GovTestServer;
import de.vornfahren.support.AbstractIT;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.client.RestClient;

/** Lage und Flaeche fuer die Karte: Gebiete als Umriss, Unbekanntes nie als scheinbar genauer Punkt. */
@Import(GovExtentIT.Config.class)
class GovExtentIT extends AbstractIT {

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
    void setUp() {
        SERVER.mode = "normal";
        jdbc.sql("delete from gov_objects").update();
        jdbc.sql("delete from gov_search_cache").update();
    }

    private String extent(String id) throws Exception {
        return getJson("/api/gov/objects/" + id + "/extent");
    }

    @Test
    void districtIsDrawnAsOutlineOfItsPlacesWithoutFarOutliers() throws Exception {
        String e = extent("TEST_AK");
        assertThat(json(e, "$.basis")).isEqualTo("MEMBERS");
        assertThat((Integer) json(e, "$.places")).isEqualTo(5);   // der Ausreisser bei 40 Grad zaehlt nicht
        assertThat(jsonList(e, "$.outline[*][0]")).hasSize(4);    // der Punkt in der Mitte ist keine Ecke
        assertThat((Double) json(e, "$.latitude")).isBetween(50.99, 51.11);
        assertThat((Double) json(e, "$.longitude")).isBetween(9.99, 10.11);
        assertThat(SERVER.lastDescendantQuery).contains("parentId=TEST_AK").contains("childTypes=").contains("55");
    }

    @Test
    void municipalityWithoutAnyLocationShowsTheAreaItBelongsTo() throws Exception {
        String e = extent("TEST_AG");
        assertThat(json(e, "$.basis")).isEqualTo("PARENT");
        assertThat(json(e, "$.areaName")).isEqualTo("Flaechenkreis");
        assertThat(json(e, "$.areaType")).isEqualTo("DISTRICT");
        assertThat(jsonList(e, "$.outline[*][0]")).hasSize(4);   // die Kirchengemeinde als erste Zugehoerigkeit wird uebergangen
    }

    @Test
    void villageIsJustItsPointAndUnlocatableObjectsSaySo() throws Exception {
        String village = extent("TEST_M1");
        assertThat(json(village, "$.basis")).isEqualTo("OWN");
        assertThat(jsonList(village, "$.outline[*]")).isEmpty();
        String nowhere = extent("TEST_AN");
        assertThat(json(nowhere, "$.basis")).isEqualTo("UNKNOWN");
        assertThat(json(nowhere, "$.latitude")).isNull();
    }

    @Test
    void serviceFailureIsNotRemembered() throws Exception {
        extent("TEST_AK2");   // Objekt in den Cache holen, waehrend der Dienst laeuft
        SERVER.failDescendants = true;
        String broken = extent("TEST_AK3");
        assertThat(json(broken, "$.complete")).isEqualTo(false);
        SERVER.failDescendants = false;
        assertThat(json(extent("TEST_AK3"), "$.basis")).isEqualTo("MEMBERS");
    }
}
