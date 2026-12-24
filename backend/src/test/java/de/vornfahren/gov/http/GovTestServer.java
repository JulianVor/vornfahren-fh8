package de.vornfahren.gov.http;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Lokaler Testserver, der den GOV-Webservice im Format der OpenAPI-Spezifikation nachbildet. Die Daten sind frei
 * erfundene Testdaten (Kennungen beginnen mit TEST_) in der Struktur echter GOV-Antworten: Julianische Tageszahlen mit
 * precision (0 = Jahr, 2 = Tag), Namen mit Sprache, Typen und part-of-Beziehungen mit Zeitraeumen.
 */
public final class GovTestServer implements AutoCloseable {

    public final AtomicInteger requests = new AtomicInteger();
    public volatile String mode = "normal";   // normal | html | error | slow
    public volatile boolean failDescendants;
    public volatile String lastDescendantQuery = "";

    private final HttpServer server;

    static long jd(String isoDate) {
        return LocalDate.parse(isoDate).toEpochDay() + 2440588L;
    }

    private static String time(String isoDate, int precision) {
        return "{\"jd\":" + jd(isoDate) + ",\"precision\":" + precision + "}";
    }

    private static final String NEUGRABEN = "{\"id\":\"TEST_N\","
            + "\"name\":[{\"lang\":\"pol\",\"beginYear\":1945,\"value\":\"Graby\"},{\"lang\":\"deu\",\"value\":\"Neugraben\"}],"
            + "\"type\":[{\"value\":\"55\",\"timespan\":{\"end\":" + time("1885-12-31", 0) + "}},"
            + "{\"value\":\"39\",\"timespan\":{\"begin\":" + time("1885-01-01", 0) + ",\"end\":" + time("1938-03-31", 2) + "}},"
            + "{\"value\":\"129\",\"timespan\":{\"begin\":" + time("1951-01-01", 0) + "}}],"
            + "\"position\":{\"lat\":53.47,\"lon\":9.84,\"type\":\"p\"},"
            + "\"partOf\":[{\"ref\":\"TEST_GEM\",\"timespan\":{\"begin\":" + time("1814-01-01", 0) + ",\"end\":" + time("1938-03-31", 2) + "}},"
            + "{\"ref\":\"TEST_HH\",\"timespan\":{\"begin\":" + time("1938-04-01", 2) + "}},"
            + "{\"ref\":\"TEST_KIRCHE\"},{\"ref\":\"TEST_JAHR\",\"year\":1700}],"
            + "\"externalReference\":[{\"value\":\"geonames:1\"}],\"unbekannt\":123}";

    private static String simple(String id, String name, String type, String parent) {
        return "{\"id\":\"" + id + "\",\"name\":[{\"lang\":\"deu\",\"value\":\"" + name + "\"}],\"type\":[{\"value\":\"" + type + "\"}]"
                + (parent == null ? "" : ",\"partOf\":[{\"ref\":\"" + parent + "\",\"timespan\":{\"begin\":" + time("1814-01-01", 0) + "}}]")
                + ",\"position\":{\"lat\":50.1,\"lon\":8.2}}";
    }

    private static final Map<String, String> OBJECTS = Map.ofEntries(
            Map.entry("TEST_N", NEUGRABEN),
            Map.entry("TEST_GEM", "{\"id\":\"TEST_GEM\",\"name\":[{\"lang\":\"deu\",\"value\":\"Gemeinde Neugraben\"}],\"type\":[{\"value\":\"18\"}],"
                    + "\"partOf\":[{\"ref\":\"TEST_KOENIGREICH\",\"timespan\":{\"begin\":" + time("1814-01-01", 0) + ",\"end\":" + time("1866-12-31", 0) + "}}]}"),
            Map.entry("TEST_KOENIGREICH", "{\"id\":\"TEST_KOENIGREICH\",\"name\":[{\"lang\":\"deu\",\"value\":\"Königreich Hannover\"},{\"lang\":\"eng\",\"value\":\"Kingdom of Hanover\"}],"
                    + "\"type\":[{\"value\":\"31\"}]}"),
            Map.entry("TEST_HH", "{\"id\":\"TEST_HH\",\"name\":[{\"lang\":\"deu\",\"value\":\"Hamburg\"}],\"type\":[{\"value\":\"150\"}],"
                    + "\"partOf\":[{\"ref\":\"TEST_DE\",\"timespan\":{\"begin\":" + time("1871-01-01", 0) + "}}]}"),
            Map.entry("TEST_DE", "{\"id\":\"TEST_DE\",\"name\":[{\"lang\":\"deu\",\"value\":\"Deutschland\"}],\"type\":[{\"value\":\"50\"}]}"),
            Map.entry("TEST_KIRCHE", "{\"id\":\"TEST_KIRCHE\",\"name\":[{\"lang\":\"deu\",\"value\":\"Kirchengemeinde Test\"}],\"type\":[{\"value\":\"42\"}]}"),
            Map.entry("TEST_JAHR", "{\"id\":\"TEST_JAHR\",\"name\":[{\"lang\":\"deu\",\"value\":\"Jahresort\"}],\"type\":[{\"value\":\"39\"}]}"),
            // Orte fuer den Sammelabgleich: Musterort gibt es zweimal (Musterland / Anderland), Einzelort einmal, Doppelort zweimal
            Map.entry("TEST_ML1", simple("TEST_ML1", "Musterland", "7", null)),
            Map.entry("TEST_ML2", simple("TEST_ML2", "Anderland", "7", null)),
            Map.entry("TEST_M1", simple("TEST_M1", "Musterort", "55", "TEST_ML1")),
            Map.entry("TEST_M2", simple("TEST_M2", "Musterort", "55", "TEST_ML2")),
            Map.entry("TEST_E1", simple("TEST_E1", "Einzelort", "39", "TEST_ML1")),
            Map.entry("TEST_D1", simple("TEST_D1", "Doppelort", "55", "TEST_ML1")),
            Map.entry("TEST_D2", simple("TEST_D2", "Doppelort", "55", "TEST_ML2")),
            // Staat allein beweist nichts: Weitort liegt einmal nur "in Deutschland", einmal im Kreis Xhausen; Fremdort nur "in Deutschland"
            Map.entry("TEST_KX", simple("TEST_KX", "Xhausen", "25", "TEST_DE")),
            Map.entry("TEST_W1", simple("TEST_W1", "Weitort", "55", "TEST_DE")),
            Map.entry("TEST_W2", simple("TEST_W2", "Weitort", "55", "TEST_KX")),
            Map.entry("TEST_F1", simple("TEST_F1", "Fremdort", "55", "TEST_DE")),
            // Paarort: Dorf und Gemeinde gleichen Namens im selben Kreis; Grenzort: liegt nur in einem reinen Staat
            Map.entry("TEST_P1", simple("TEST_P1", "Paarort", "55", "TEST_KX")),
            Map.entry("TEST_P2", simple("TEST_P2", "Paarort", "18", "TEST_KX")),
            Map.entry("TEST_FR", simple("TEST_FR", "Fantasiereich", "50", null)),
            Map.entry("TEST_G1", simple("TEST_G1", "Grenzort", "55", "TEST_FR")));

    private static String at(String id, String name, String type, String parent, String position) {
        return "{\"id\":\"" + id + "\",\"name\":[{\"lang\":\"deu\",\"value\":\"" + name + "\"}],\"type\":[{\"value\":\"" + type + "\"}]"
                + ",\"partOf\":[{\"ref\":\"" + parent + "\"}]" + (position == null ? "" : ",\"position\":{" + position + "}") + "}";
    }

    private static final String ELBE = "\"lat\":53.50,\"lon\":9.99";
    private static final Map<String, String> MORE = Map.ofEntries(
            // eine Stadt aus mehreren GOV-Objekten: Siedlungspunkt (Teil der Stadt), Stadt, gleichnamiger Kreis, Verzeichniseintrag
            Map.entry("TEST_SX", at("TEST_SX", "Doppelstadt", "55", "TEST_SC", "\"lat\":50.5,\"lon\":8.5")),
            Map.entry("TEST_SC", at("TEST_SC", "Doppelstadt", "51", "TEST_SD", null)),
            Map.entry("TEST_SD", at("TEST_SD", "Doppelstadt", "25", "TEST_KX", null)),
            Map.entry("TEST_SO", at("TEST_SO", "Doppelstadt", "103", "TEST_SC", null)),
            // Dorf und gleichnamiger Kreis: bleibt offen
            Map.entry("TEST_VD", at("TEST_VD", "Kreisname", "25", "TEST_KX", null)),
            Map.entry("TEST_V1", at("TEST_V1", "Kreisname", "55", "TEST_VD", null)),
            // Umlaut ist ein anderer Name
            Map.entry("TEST_U1", at("TEST_U1", "Hannöver", "55", "TEST_KX", null)),
            Map.entry("TEST_U2", at("TEST_U2", "Hannover", "51", "TEST_KX", null)),
            // die Namenssuche kennt nur die Kirche; den Ort findet nur der Kartenausschnitt
            Map.entry("TEST_IK", at("TEST_IK", "Inselort", "26", "TEST_KX", ELBE)),
            Map.entry("TEST_IW", at("TEST_IW", "Inselort", "40", "TEST_KX", "\"lat\":53.49,\"lon\":10.01")),
            // Stadt ohne eigene Koordinaten, die Lage liefert der Positionsdienst
            Map.entry("TEST_NP", at("TEST_NP", "Lageort", "51", "TEST_KX", null)));

    // Flaechen: Kreise ohne eigene Koordinaten; eine Gemeinde, von der nur die Zugehoerigkeit bekannt ist
    private static final Map<String, String> AREAS = Map.of(
            "TEST_AK", at("TEST_AK", "Flaechenkreis", "32", "TEST_KX", null),
            "TEST_AK2", at("TEST_AK2", "Zweitkreis", "32", "TEST_KX", null),
            "TEST_AK3", at("TEST_AK3", "Drittkreis", "32", "TEST_KX", null),
            "TEST_AG", "{\"id\":\"TEST_AG\",\"name\":[{\"lang\":\"deu\",\"value\":\"Nirgendgemeinde\"}],\"type\":[{\"value\":\"85\"}],"
                    + "\"partOf\":[{\"ref\":\"TEST_KIRCHE\"},{\"ref\":\"TEST_AK\",\"year\":1888}]}",
            "TEST_AN", "{\"id\":\"TEST_AN\",\"name\":[{\"lang\":\"deu\",\"value\":\"Ohnelage\"}],\"type\":[{\"value\":\"55\"}]}");

    /** Orte eines Kreises: ein Viereck, ein Punkt darin, ein Ausreisser weit weg, ein Ort ohne Koordinaten. */
    private static final String MEMBERS = "[" + member(51.0, 10.0) + "," + member(51.1, 10.0) + "," + member(51.1, 10.1) + ","
            + member(51.0, 10.1) + "," + member(51.05, 10.05) + "," + member(40.0, -3.0) + ",{\"id\":\"TEST_OHNE\"}]";

    private static String member(double lat, double lon) {
        return "{\"id\":\"TEST_MEMBER\",\"position\":{\"lat\":" + lat + ",\"lon\":" + lon + "}}";
    }

    private static String land(String id, String name, String type, String parent, String formerName) {
        return "{\"id\":\"" + id + "\",\"name\":[" + (formerName == null ? ""
                : "{\"lang\":\"deu\",\"value\":\"" + formerName + "\",\"beginYear\":1920,\"endYear\":1990},")
                + "{\"lang\":\"deu\",\"value\":\"" + name + "\"}],\"type\":[{\"value\":\"" + type + "\"}],\"partOf\":[{\"ref\":\"" + parent + "\"}]}";
    }

    /**
     * Stadtstaaten: Berlinstadt ist ein einziger Eintrag (frueher anders benannt), Zweistadt hat Land und Stadt; beide
     * fehlen in der gewoehnlichen Namenssuche. Provinzname ist heute kein Bundesland.
     */
    private static final Map<String, String> CITY_STATES = Map.of(
            "TEST_CS", land("TEST_CS", "Einstadt", "7", "TEST_DE", "Gross-Einstadt"),
            "TEST_BL", land("TEST_BL", "Zweistadt", "7", "TEST_DE", null),
            "TEST_BS", land("TEST_BS", "Zweistadt", "150", "TEST_BL", null),
            "TEST_CV", land("TEST_CV", "Einstadt", "55", "TEST_DE", null),
            "TEST_PR", land("TEST_PR", "Provinzname", "10", "TEST_DE", null),
            // Dreistadt: neben dem Land eine Stadt Dreistadt in einem zweiten Dreistadt, das nicht dazugehoert
            "TEST_RL", land("TEST_RL", "Dreistadt", "7", "TEST_DE", null),
            "TEST_RO", land("TEST_RO", "Dreistadt", "150", "TEST_DE", null),
            "TEST_RC", land("TEST_RC", "Dreistadt", "51", "TEST_RO", null));

    private static final Map<String, String> TYPED_SEARCH = Map.of(
            "Einstadt", "[" + CITY_STATES.get("TEST_CS") + "]",
            "Zweistadt", "[" + CITY_STATES.get("TEST_BS") + "," + CITY_STATES.get("TEST_BL") + "]",
            "Dreistadt", "[" + CITY_STATES.get("TEST_RL") + "," + CITY_STATES.get("TEST_RO") + "," + CITY_STATES.get("TEST_RC") + "]");

    private static String all(String... ids) {
        return "[" + java.util.Arrays.stream(ids).map(i -> MORE.containsKey(i) ? MORE.get(i) : OBJECTS.get(i))
                .collect(java.util.stream.Collectors.joining(",")) + "]";
    }

    private static final Map<String, String> MORE_SEARCH = Map.of(
            "Doppelstadt", all("TEST_SO", "TEST_SD", "TEST_SC", "TEST_SX"),
            "Kreisname", all("TEST_VD", "TEST_V1"),
            "Hannover", all("TEST_U1", "TEST_U2"),
            "Inselort", all("TEST_IK"),
            "Lageort", all("TEST_NP"));

    private static final Map<String, String> SEARCH = Map.of(
            "Neugraben", "[" + NEUGRABEN + "]",
            "Musterort", "[" + OBJECTS.get("TEST_M1") + "," + OBJECTS.get("TEST_M2") + "]",
            "Einzelort", "[" + OBJECTS.get("TEST_E1") + "]",
            "Doppelort", "[" + OBJECTS.get("TEST_D1") + "," + OBJECTS.get("TEST_D2") + "]",
            "Weitort", "[" + OBJECTS.get("TEST_W1") + "," + OBJECTS.get("TEST_W2") + "]",
            "Fremdort", "[" + OBJECTS.get("TEST_F1") + "]",
            "Paarort", "[" + OBJECTS.get("TEST_P1") + "," + OBJECTS.get("TEST_P2") + "]",
            "Grenzort", "[" + OBJECTS.get("TEST_G1") + "]");

    public GovTestServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/searchByNameAndType", ex -> {
            requests.incrementAndGet();
            String q = ex.getRequestURI().getQuery() == null ? "" : java.net.URLDecoder.decode(ex.getRequestURI().getQuery(), StandardCharsets.UTF_8);
            String name = q.replaceFirst(".*placename=([^&]*).*", "$1");
            String body = q.contains("types=") ? TYPED_SEARCH.getOrDefault(name, "[]")
                    : name.equals("Einstadt") ? "[" + CITY_STATES.get("TEST_CV") + "]"
                    : name.equals("Provinzname") ? "[" + CITY_STATES.get("TEST_PR") + "]"
                    : SEARCH.getOrDefault(name, MORE_SEARCH.getOrDefault(name, "[]"));
            respond(ex, body);
        });
        server.createContext("/api/getObject", ex -> {
            requests.incrementAndGet();
            String q = ex.getRequestURI().getQuery() == null ? "" : ex.getRequestURI().getQuery();
            String id = q.replaceFirst(".*itemId=([^&]*).*", "$1");
            String obj = OBJECTS.containsKey(id) ? OBJECTS.get(id) : MORE.containsKey(id) ? MORE.get(id) : AREAS.containsKey(id) ? AREAS.get(id) : CITY_STATES.get(id);
            if (obj == null && "normal".equals(mode)) {
                ex.sendResponseHeaders(404, -1);
                ex.close();
                return;
            }
            respond(ex, obj);
        });
        server.createContext("/api/searchRelatedByName", ex -> {
            requests.incrementAndGet();
            String q = java.net.URLDecoder.decode(String.valueOf(ex.getRequestURI().getQuery()), StandardCharsets.UTF_8);
            respond(ex, q.contains("superordinateName=Xhausen") && q.contains("subordinateName=Inselort") ? all("TEST_IK") : "[]");
        });
        server.createContext("/api/searchByBoundingBox", ex -> {
            requests.incrementAndGet();
            String q = String.valueOf(ex.getRequestURI().getQuery());
            double lat0 = Double.parseDouble(q.replaceFirst(".*latitude0=([^&]*).*", "$1"));
            double lat1 = Double.parseDouble(q.replaceFirst(".*latitude1=([^&]*).*", "$1"));
            respond(ex, lat0 < 53.5 && lat1 > 53.5 ? all("TEST_IK", "TEST_IW") : "[]");
        });
        server.createContext("/api/searchDescendantsByType", ex -> {
            requests.incrementAndGet();
            String q = java.net.URLDecoder.decode(String.valueOf(ex.getRequestURI().getQuery()), StandardCharsets.UTF_8);
            lastDescendantQuery = q;
            if (failDescendants) {
                ex.sendResponseHeaders(500, -1);
                ex.close();
                return;
            }
            respond(ex, q.matches(".*parentId=TEST_AK[23]?(&.*)?") ? MEMBERS : "[]");
        });
        server.createContext("/api/position/", ex -> {
            requests.incrementAndGet();
            if (!ex.getRequestURI().getPath().endsWith("/TEST_NP")) {
                ex.sendResponseHeaders(404, -1);
                ex.close();
                return;
            }
            respond(ex, "9.5,52.5");
        });
        server.start();
    }

    private void respond(com.sun.net.httpserver.HttpExchange ex, String body) throws IOException {
        try {
            switch (mode) {
                case "html" -> {
                    byte[] html = "<!doctype html><html><title>Making sure you're not a bot!</title></html>".getBytes(StandardCharsets.UTF_8);
                    ex.getResponseHeaders().add("Content-Type", "text/html;charset=utf-8");
                    ex.sendResponseHeaders(200, html.length);
                    ex.getResponseBody().write(html);
                    return;
                }
                case "error" -> {
                    ex.sendResponseHeaders(500, -1);
                    return;
                }
                case "slow" -> {
                    try {
                        Thread.sleep(3000);
                    } catch (InterruptedException ignored) {
                        Thread.currentThread().interrupt();
                    }
                }
                default -> { }
            }
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            ex.getResponseHeaders().add("Content-Type", "application/json");
            ex.sendResponseHeaders(200, bytes.length);
            ex.getResponseBody().write(bytes);
        } catch (IOException ignored) {
            // Client hat wegen Zeitueberschreitung abgebrochen
        } finally {
            ex.close();
        }
    }

    public String baseUrl() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    @Override
    public void close() {
        server.stop(0);
    }
}
