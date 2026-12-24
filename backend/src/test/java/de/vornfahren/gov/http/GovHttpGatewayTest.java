package de.vornfahren.gov.http;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.vornfahren.gov.GovGateway.GovObject;
import de.vornfahren.gov.GovUnavailableException;
import de.vornfahren.place.PlaceEnums.AffiliationKind;
import java.net.http.HttpClient;
import java.time.Duration;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/** Der HTTP-Adapter gegen einen lokalen Testserver im Format der GOV-OpenAPI-Spezifikation. */
class GovHttpGatewayTest {

    static GovTestServer server;
    GovHttpGateway gateway;

    @BeforeAll
    static void start() throws Exception {
        server = new GovTestServer();
    }

    @AfterAll
    static void stop() {
        server.close();
    }

    @BeforeEach
    void setUp() {
        server.mode = "normal";
        server.requests.set(0);
        var factory = new JdkClientHttpRequestFactory(HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(1)).build());
        factory.setReadTimeout(Duration.ofMillis(2000));
        gateway = new GovHttpGateway(RestClient.builder().baseUrl(server.baseUrl()).requestFactory(factory).build());
    }

    @Test
    void searchReturnsHitsWithGermanPrimaryName() {
        var hits = gateway.search("Neugraben", 10);
        assertThat(hits).hasSize(1);
        assertThat(hits.get(0).govId()).isEqualTo("TEST_N");
        assertThat(hits.get(0).name()).isEqualTo("Neugraben");   // deutscher Name vor "Graby"
        assertThat(gateway.search("Gibtesnicht", 10)).isEmpty();
    }

    @Test
    void objectIsMappedWithNamesTypesRelationsAndPosition() {
        GovObject o = gateway.fetch("TEST_N").orElseThrow();
        assertThat(o.latitude()).isEqualTo(53.47);
        assertThat(o.longitude()).isEqualTo(9.84);
        // Namen: deutscher zeitloser Name zuerst; polnischer Name ab 1945
        assertThat(o.names()).extracting(n -> n.name()).containsExactly("Neugraben", "Graby");
        assertThat(o.names().get(0).language()).isEqualTo("de");
        assertThat(o.names().get(1).language()).isEqualTo("pol");
        assertThat(o.names().get(1).begin()).isEqualTo("1945");
        // Typen laut offizieller GOV-Typenliste: 129 Wohnplatz (aktuell) zuerst, 39 Ort, 55 Dorf
        assertThat(o.types()).extracting(t -> t.typeCode()).containsExactly("LOCALITY", "LOCALITY", "VILLAGE");
        // Beziehungen: part-of -> Verwaltungszugehoerigkeit mit Zeitraum; Jahresangaben (precision 0) nur als Jahr, Tagesangaben (precision 2) exakt
        var gem = o.relations().stream().filter(r -> r.parentGovId().equals("TEST_GEM")).findFirst().orElseThrow();
        assertThat(gem.kind()).isEqualTo(AffiliationKind.ADMINISTRATIVE);
        assertThat(gem.begin()).isEqualTo("1814");
        assertThat(gem.end()).isEqualTo("1938-03-31");
        var hh = o.relations().stream().filter(r -> r.parentGovId().equals("TEST_HH")).findFirst().orElseThrow();
        assertThat(hh.begin()).isEqualTo("1938-04-01");
        assertThat(hh.end()).isNull();
        // Beziehung ohne Zeitangabe bleibt ohne Zeitraum; reine "year"-Angabe wird nicht als Zeitraum geraten
        assertThat(o.relations().stream().filter(r -> r.parentGovId().equals("TEST_KIRCHE")).findFirst().orElseThrow().begin()).isNull();
        var jahr = o.relations().stream().filter(r -> r.parentGovId().equals("TEST_JAHR")).findFirst().orElseThrow();
        assertThat(jahr.begin()).isNull();
        assertThat(jahr.end()).isNull();
    }

    @Test
    void searchResultsAreReusedForTheFollowingDetailCall() {
        gateway.search("Neugraben", 10);
        int afterSearch = server.requests.get();
        gateway.fetch("TEST_N");
        assertThat(server.requests.get()).isEqualTo(afterSearch);
        gateway.fetch("TEST_DE");
        assertThat(server.requests.get()).isEqualTo(afterSearch + 1);
    }

    @Test
    void unknownIdIsEmptyNotAnError() {
        assertThat(gateway.fetch("GIBT_ES_NICHT")).isEmpty();
    }

    @Test
    void anythingButJsonIsReportedAsUnavailableWithoutCrashing() {
        server.mode = "html";   // z. B. eine Bot-Schutz-Seite
        assertThatThrownBy(() -> gateway.fetch("TEST_DE")).isInstanceOf(GovUnavailableException.class);
        assertThatThrownBy(() -> gateway.search("Neugraben", 5)).isInstanceOf(GovUnavailableException.class);
        server.mode = "error";
        assertThatThrownBy(() -> gateway.fetch("TEST_DE")).isInstanceOf(GovUnavailableException.class);
    }

    @Test
    void timeoutIsReportedAsUnavailable() {
        server.mode = "slow";
        assertThatThrownBy(() -> gateway.fetch("TEST_DE")).isInstanceOf(GovUnavailableException.class);
    }

    @Test
    void unreachableServerIsReportedAsUnavailable() {
        var dead = new GovHttpGateway(RestClient.builder().baseUrl("http://127.0.0.1:1").build());
        assertThatThrownBy(() -> dead.fetch("X")).isInstanceOf(GovUnavailableException.class);
    }

    @Test
    void typeMappingFollowsOfficialList() {
        assertThat(GovTypeMapping.toLocal("31")).isEqualTo("KINGDOM");     // Königreich
        assertThat(GovTypeMapping.toLocal("45")).isEqualTo("PROVINCE");    // Provinz
        assertThat(GovTypeMapping.toLocal("36")).isEqualTo("DISTRICT");    // Landkreis
        assertThat(GovTypeMapping.toLocal("18")).isEqualTo("MUNICIPALITY"); // Gemeinde
        assertThat(GovTypeMapping.toLocal("150")).isEqualTo("TOWN");       // Stadt (Gebietskörperschaft)
        assertThat(GovTypeMapping.toLocal("42")).isEqualTo("PARISH");      // Pfarrei
        assertThat(GovTypeMapping.toLocal("8")).isEqualTo("OTHER");        // Burg: nicht abgebildet
        assertThat(GovTypeMapping.toLocal("abc")).isEqualTo("OTHER");
    }

    @Test
    void timeTextNeverClaimsMorePrecisionThanGiven() {
        var jan1 = new GovApi.Time((int) GovTestServer.jd("1814-01-01"), 0);
        assertThat(GovMapper.timeText(jan1, true)).isEqualTo("1814");
        assertThat(GovMapper.timeText(new GovApi.Time((int) GovTestServer.jd("1938-03-31"), 2), false)).isEqualTo("1938-03-31");
        assertThat(GovMapper.timeText(new GovApi.Time((int) GovTestServer.jd("1938-03-31"), 1), false)).isEqualTo("1938-03");
        // ohne precision: nur 1.1. / 31.12. gelten als Jahresangabe
        assertThat(GovMapper.timeText(new GovApi.Time((int) GovTestServer.jd("1900-01-01"), null), true)).isEqualTo("1900");
        assertThat(GovMapper.timeText(new GovApi.Time((int) GovTestServer.jd("1900-06-15"), null), true)).isEqualTo("1900-06-15");
        assertThat(GovMapper.timeText(null, true)).isNull();
    }
}
