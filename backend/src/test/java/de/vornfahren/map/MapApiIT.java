package de.vornfahren.map;

import static org.assertj.core.api.Assertions.assertThat;

import de.vornfahren.demo.SampleDataService;
import de.vornfahren.support.AbstractIT;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;

/** Lebensstationen einer Person und Familienlandkarte eines Stammbaums. */
class MapApiIT extends AbstractIT {

    @Autowired
    SampleDataService sampleData;
    @Autowired
    JdbcClient jdbc;

    private UUID place(UUID tree, String name, Double lat, Double lon) throws Exception {
        UUID id = uuid(postJson("/api/places", "{\"treeId\":\"" + tree + "\",\"name\":\"" + name + "\"}"), "$.id");
        if (lat != null) {
            putJson("/api/places/" + id, "{\"latitude\":" + lat + ",\"longitude\":" + lon + "}");
        }
        return id;
    }

    private void event(UUID person, String type, String date, UUID placeId, String placeText) throws Exception {
        StringBuilder sb = new StringBuilder("{\"type\":\"" + type + "\"");
        if (date != null) {
            sb.append(",\"date\":\"").append(date).append("\"");
        }
        if (placeId != null) {
            sb.append(",\"placeId\":\"").append(placeId).append("\"");
        }
        if (placeText != null) {
            sb.append(",\"placeText\":\"").append(placeText).append("\"");
        }
        postJson("/api/persons/" + person + "/events", sb.append("}").toString());
    }

    private UUID child(UUID parent, String given) throws Exception {
        return uuid(postJson("/api/persons/" + parent + "/children", "{\"newPerson\":{\"names\":[{\"given\":\"" + given + "\",\"surname\":\"Karte\"}]}}"), "$.personId");
    }

    private String map(UUID tree, String query) throws Exception {
        return getJson("/api/trees/" + tree + "/map/events" + (query.isEmpty() ? "" : "?" + query));
    }

    // ------------------------------------------------------------------ Lebensstationen

    @Test
    void lifeJourneyIsChronologicalAndUsesHistoricalContextOfTheEventDate() throws Exception {
        var s = sampleData.create();
        String j = getJson("/api/persons/" + s.johann() + "/life-journey");

        List<Object> numbers = jsonList(j, "$.stations[*].number");
        assertThat(numbers).isEqualTo(java.util.stream.IntStream.rangeClosed(1, numbers.size()).boxed().map(i -> (Object) i).toList());
        List<Object> years = jsonList(j, "$.stations[?(@.dateKnown==true)].sortYear");
        assertThat(years).isSorted();

        // Geburt 1854: Koenigreich Hannover - nicht Hamburg; heute: Hamburg
        assertThat(json(j, "$.stations[0].eventType")).isEqualTo("BIRT");
        assertThat(json(j, "$.stations[0].place.name")).isEqualTo("Neugraben");
        assertThat(json(j, "$.stations[0].place.historicalLabel")).isEqualTo("Neugraben, Königreich Hannover");
        assertThat(json(j, "$.stations[0].place.modernLabel")).isEqualTo("Neugraben, Hamburg, Deutschland");
        assertThat(json(j, "$.stations[0].hasCoordinates")).isEqualTo(true);
        assertThat(j).doesNotContain("\"historicalLabel\":\"Neugraben, Hamburg");

        // Heirat 1880 in Harburg (Familienereignis) mit Partnerin
        assertThat(jsonList(j, "$.stations[?(@.eventType=='MARR')].place.name")).containsExactly("Harburg");
        assertThat(jsonList(j, "$.stations[?(@.eventType=='MARR')].withPartner").get(0).toString()).contains("Marie");
        assertThat(json(j, "$.withoutCoordinates")).isEqualTo(0);
    }

    @Test
    void eventsWithoutCoordinatesStayInTheListButCreateNoMarker() throws Exception {
        UUID tree = newTree("Karte ohne Koordinaten");
        UUID person = newPerson(tree, "Anna", "Karte", "FEMALE", null, null);
        UUID ohne = place(tree, "Irgendwo", null, null);
        UUID mit = place(tree, "Dorf", 50.0, 9.0);
        event(person, "BIRT", "1850", ohne, null);
        event(person, "RESI", "1860", null, "Unbekanntes Gehöft");
        event(person, "DEAT", "1900", mit, null);
        event(person, "OCCU", "1870", null, null);    // Beruf ohne Ort: gehoert nicht in die Stationen

        String j = getJson("/api/persons/" + person + "/life-journey");
        assertThat(jsonList(j, "$.stations[*].eventType")).containsExactly("BIRT", "RESI", "DEAT");
        assertThat(jsonList(j, "$.stations[*].hasCoordinates")).containsExactly(false, false, true);
        assertThat(json(j, "$.stations[0].place.latitude")).isNull();
        assertThat(json(j, "$.stations[1].placeOriginal")).isEqualTo("Unbekanntes Gehöft");
        assertThat(json(j, "$.withCoordinates")).isEqualTo(1);
        assertThat(json(j, "$.withoutCoordinates")).isEqualTo(2);

        // auch die Familienlandkarte zeigt nur den Ort mit Koordinaten und zaehlt die uebrigen
        String m = map(tree, "");
        assertThat(jsonList(m, "$.places[*].name")).containsExactly("Dorf");
        assertThat(json(m, "$.withoutCoordinates")).isEqualTo(2);
    }

    @Test
    void unknownDatesAreNotInventedAndContradictionsAreMarked() throws Exception {
        UUID tree = newTree("Karte unvollständig");
        UUID person = newPerson(tree, "Bruno", "Karte", "MALE", null, null);
        UUID a = place(tree, "Ort A", 51.0, 10.0);
        UUID b = place(tree, "Ort B", 52.0, 11.0);
        event(person, "BIRT", "um 1850", a, null);
        event(person, "BIRT", "1851", b, null);
        event(person, "RESI", null, b, null);       // Wohnort ohne Datum

        String j = getJson("/api/persons/" + person + "/life-journey");
        assertThat(jsonList(j, "$.stations[?(@.eventType=='BIRT')].conflict").stream().allMatch(c -> c != null)).isTrue();
        assertThat(jsonList(j, "$.stations[?(@.eventType=='BIRT')].dateKnown")).containsExactly(true, true);
        assertThat(json(j, "$.stations[0].dateApproximate")).isEqualTo(true);   // "um 1850"
        // undatiert: ans Ende, ohne historische Ortsangabe und ohne Annahme eines Zeitraums
        assertThat(json(j, "$.stations[2].eventType")).isEqualTo("RESI");
        assertThat(json(j, "$.stations[2].dateKnown")).isEqualTo(false);
        assertThat(json(j, "$.stations[2].sortYear")).isNull();
        assertThat(json(j, "$.stations[2].place.historicalLabel")).isNull();
    }

    @Test
    void unknownPersonIsNotFound() throws Exception {
        getJson("/api/persons/" + UUID.randomUUID() + "/life-journey", HttpStatus.NOT_FOUND);
    }

    // ------------------------------------------------------------------ Familienlandkarte

    @Test
    void multipleEventsAtOnePlaceAreGroupedWithPersonsAndHistoricalLabels() throws Exception {
        var s = sampleData.create();
        String m = map(s.treeId(), "");
        // Neugraben: Geburten mehrerer Personen -> ein Marker
        assertThat(jsonList(m, "$.places[?(@.name=='Neugraben')]")).hasSize(1);
        assertThat((Integer) jsonList(m, "$.places[?(@.name=='Neugraben')].eventCount").get(0)).isGreaterThanOrEqualTo(3);
        assertThat((Integer) jsonList(m, "$.places[?(@.name=='Neugraben')].personCount").get(0)).isGreaterThanOrEqualTo(3);
        assertThat(jsonList(m, "$.places[?(@.name=='Neugraben')].events[*].personIds[*]")).isNotEmpty();
        assertThat(jsonList(m, "$.places[?(@.name=='Neugraben')].modernLabel").get(0)).isEqualTo("Neugraben, Hamburg, Deutschland");
        assertThat(jsonList(m, "$.places[?(@.name=='Neugraben')].historicalLabels[*]").toString()).contains("Königreich Hannover");
        // Ereignisse eines Ortes chronologisch
        List<Object> yrs = jsonList(m, "$.places[?(@.name=='Neugraben')].events[?(@.sortYear!=null)].sortYear");
        assertThat(yrs).isSorted();
    }

    @Test
    void typeAndTimeFiltersCombine() throws Exception {
        var s = sampleData.create();
        String all = map(s.treeId(), "");
        String births = map(s.treeId(), "eventTypes=BIRT");
        assertThat(jsonList(births, "$.places[*].events[*].type").stream().distinct().toList()).containsExactly("BIRT");
        assertThat((Integer) json(births, "$.eventCount")).isLessThan((Integer) json(all, "$.eventCount"));

        String late = map(s.treeId(), "eventTypes=BIRT&fromYear=1900");
        assertThat(jsonList(late, "$.places[*].events[*].sortYear").stream().allMatch(y -> (Integer) y >= 1900)).isTrue();
        String early = map(s.treeId(), "eventTypes=BIRT&toYear=1860");
        assertThat(jsonList(early, "$.places[*].events[*].sortYear").stream().allMatch(y -> (Integer) y <= 1860)).isTrue();
        assertThat((Integer) json(early, "$.eventCount")).isGreaterThanOrEqualTo(1);

        // zu strenger Zeitraum -> leer, ohne Fehler
        String none = map(s.treeId(), "fromYear=1000&toYear=1100");
        assertThat(json(none, "$.eventCount")).isEqualTo(0);
        assertThat(jsonList(none, "$.places[*]")).isEmpty();

        getJson("/api/trees/" + s.treeId() + "/map/events?fromYear=1900&toYear=1800", HttpStatus.UNPROCESSABLE_ENTITY);
    }

    @Test
    void ancestorAndDescendantScopes() throws Exception {
        UUID tree = newTree("Karte Linien");
        UUID oma = newPerson(tree, "Oma", "Karte", "FEMALE", null, null);
        UUID vater = child(oma, "Vater");
        UUID kind = child(vater, "Kind");
        UUID onkel = child(oma, "Onkel");      // Geschwister des Vaters: weder Vorfahr noch Nachkomme des Vaters
        UUID p1 = place(tree, "Oma-Ort", 50.0, 8.0);
        UUID p2 = place(tree, "Vater-Ort", 51.0, 9.0);
        UUID p3 = place(tree, "Kind-Ort", 52.0, 10.0);
        UUID p4 = place(tree, "Onkel-Ort", 53.0, 11.0);
        event(oma, "BIRT", "1800", p1, null);
        event(vater, "BIRT", "1830", p2, null);
        event(kind, "BIRT", "1860", p3, null);
        event(onkel, "BIRT", "1832", p4, null);

        assertThat(jsonList(map(tree, "scope=ANCESTORS&personId=" + vater), "$.places[*].name")).containsExactlyInAnyOrder("Oma-Ort", "Vater-Ort");
        assertThat(jsonList(map(tree, "scope=DESCENDANTS&personId=" + vater), "$.places[*].name")).containsExactlyInAnyOrder("Vater-Ort", "Kind-Ort");
        assertThat(jsonList(map(tree, "scope=PERSON&personId=" + kind), "$.places[*].name")).containsExactly("Kind-Ort");
        assertThat(jsonList(map(tree, ""), "$.places[*].name")).hasSize(4);
        // Kombination mit Zeitraum
        assertThat(jsonList(map(tree, "scope=ANCESTORS&personId=" + kind + "&fromYear=1820"), "$.places[*].name")).containsExactlyInAnyOrder("Vater-Ort", "Kind-Ort");

        getJson("/api/trees/" + tree + "/map/events?scope=ANCESTORS", HttpStatus.UNPROCESSABLE_ENTITY);
        // Person eines anderen Stammbaums
        UUID other = newTree("Anderer Baum");
        getJson("/api/trees/" + other + "/map/events?scope=PERSON&personId=" + kind, HttpStatus.NOT_FOUND);
    }

    @Test
    void marriageBelongsToBothPartnersLines() throws Exception {
        UUID tree = newTree("Karte Heirat");
        UUID mann = newPerson(tree, "Mann", "Karte", "MALE", null, null);
        UUID fam = uuid(postJson("/api/persons/" + mann + "/partners", "{\"newPerson\":{\"names\":[{\"given\":\"Frau\",\"surname\":\"Karte\"}]}}"), "$.familyId");
        UUID harburg = place(tree, "Harburg", 53.46, 9.98);
        postJson("/api/families/" + fam + "/events", "{\"type\":\"MARR\",\"date\":\"1878\",\"placeId\":\"" + harburg + "\"}");
        String m = map(tree, "scope=PERSON&personId=" + mann);
        assertThat(jsonList(m, "$.places[*].events[*].type")).containsExactly("MARR");
    }

    @Test
    void boundingBoxLimitsPlacesServerSide() throws Exception {
        UUID tree = newTree("Karte bbox");
        UUID person = newPerson(tree, "Bea", "Karte", "FEMALE", null, null);
        event(person, "BIRT", "1850", place(tree, "Süd", 48.0, 9.0), null);
        event(person, "RESI", "1860", place(tree, "Nord", 54.0, 10.0), null);
        assertThat(jsonList(map(tree, "bbox=7,47,12,49"), "$.places[*].name")).containsExactly("Süd");
        assertThat(jsonList(map(tree, "bbox=7,47,12,55"), "$.places[*].name")).containsExactlyInAnyOrder("Süd", "Nord");
        getJson("/api/trees/" + tree + "/map/events?bbox=abc", HttpStatus.UNPROCESSABLE_ENTITY);
    }

    @Test
    void largeDataSetIsFilteredAndCappedOnTheServer() throws Exception {
        UUID tree = newTree("Karte groß");
        UUID person = newPerson(tree, "Gross", "Karte", "MALE", null, null);
        // 3000 Orte mit Koordinaten, 12000 Ereignisse (je Ort 4 Ereignisse an einer Person)
        jdbc.sql("INSERT INTO places (id, tree_id, origin, latitude, longitude) SELECT gen_random_uuid(), CAST(:t AS uuid), 'MANUAL', "
                + "47 + (g % 100) * 0.07, 6 + (g / 100) * 0.1 FROM generate_series(1, 3000) g").param("t", tree).update();
        jdbc.sql("INSERT INTO events (id, tree_id, person_id, type, date_original, date_earliest, date_latest, place_id, sort_order) "
                + "SELECT gen_random_uuid(), CAST(:t AS uuid), CAST(:p AS uuid), 'RESI', (1800 + ((pl.rn + n) % 150))::text, "
                + "make_date(1800 + ((pl.rn + n)::int % 150), 1, 1), make_date(1800 + ((pl.rn + n)::int % 150), 12, 31), pl.id, n "
                + "FROM (SELECT id, row_number() OVER () AS rn FROM places WHERE tree_id = CAST(:t AS uuid)) pl "
                + "CROSS JOIN generate_series(1, 4) n").param("t", tree).param("p", person).update();

        long start = System.nanoTime();
        String all = map(tree, "");
        long ms = (System.nanoTime() - start) / 1_000_000;
        assertThat(json(all, "$.eventCount")).isEqualTo(12000);
        assertThat(json(all, "$.truncated")).isEqualTo(false);
        assertThat(jsonList(all, "$.places[*]")).hasSize(3000);
        assertThat(ms).as("Antwortzeit 12000 Ereignisse").isLessThan(15000);

        String slice = map(tree, "fromYear=1900&toYear=1909&bbox=6,47,9,50");
        assertThat((Integer) json(slice, "$.eventCount")).isGreaterThan(0).isLessThan(12000);
    }
}
