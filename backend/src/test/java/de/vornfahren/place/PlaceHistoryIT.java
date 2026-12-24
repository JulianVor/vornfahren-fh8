package de.vornfahren.place;

import static org.assertj.core.api.Assertions.assertThat;

import de.vornfahren.demo.SampleDataService;
import de.vornfahren.support.AbstractIT;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;

/**
 * Historische Ortszuordnung am Beispiel Neugraben (fiktive Beispieldaten, siehe SampleDataService):
 * 1854 Koenigreich Hannover, 1866-1937 Provinz Hannover/Preussen, seit 1. April 1937 Hamburg.
 */
class PlaceHistoryIT extends AbstractIT {

    @Autowired
    SampleDataService sampleData;

    SampleDataService.SampleResult s;

    @BeforeEach
    void setUp() {
        s = sampleData.create();
    }

    private String context(UUID place, String date) throws Exception {
        return getJson("/api/places/" + place + "/historical-context" + (date == null ? "" : "?date=" + date));
    }

    @Test
    void neugraben1854BelongedToKingdomOfHanoverNotToHamburg() throws Exception {
        String c = context(s.neugraben(), "1854-06-12");
        assertThat(json(c, "$.historicalLabel")).isEqualTo("Neugraben, Königreich Hannover");
        assertThat(json(c, "$.certainty")).isEqualTo("CERTAIN");
        assertThat(jsonList(c, "$.historicalChain[*].name")).containsExactly("Königreich Hannover");
        assertThat(json(c, "$.modernLabel")).isEqualTo("Neugraben, Hamburg, Deutschland");
        assertThat(json(c, "$.hasHistoricalData")).isEqualTo(true);
        assertThat(c).doesNotContain("\"historicalLabel\":\"Neugraben, Hamburg");
    }

    @Test
    void affiliationChangesOverTime() throws Exception {
        assertThat(json(context(s.neugraben(), "1900-01-01"), "$.historicalLabel")).isEqualTo("Neugraben, Provinz Hannover, Preußen, Deutschland");
        assertThat(json(context(s.neugraben(), "1936-12-31"), "$.historicalLabel")).isEqualTo("Neugraben, Provinz Hannover, Preußen, Deutschland");
        // Stichtag Groß-Hamburg-Gesetz: 1. April 1937
        assertThat(json(context(s.neugraben(), "1937-03-31"), "$.historicalLabel")).isEqualTo("Neugraben, Provinz Hannover, Preußen, Deutschland");
        assertThat(json(context(s.neugraben(), "1937-04-01"), "$.historicalLabel")).isEqualTo("Neugraben, Hamburg, Deutschland");
        assertThat(json(context(s.neugraben(), "1950"), "$.historicalLabel")).isEqualTo("Neugraben, Hamburg, Deutschland");
    }

    @Test
    void uncertainBoundaryYearsAreReportedAsPossibleWithBothCandidates() throws Exception {
        // 1866 ist nur als Jahr bekannt -> sowohl Hannover als auch Provinz Hannover sind moeglich
        String c = context(s.neugraben(), "1866-06-01");
        assertThat(json(c, "$.certainty")).isEqualTo("POSSIBLE");
        assertThat(jsonList(c, "$.conflicts[*].parentNames[*]")).contains("Königreich Hannover", "Provinz Hannover");
        // das Anfragejahr 1937 ueberdeckt den Stichtag
        String y = context(s.neugraben(), "1937");
        assertThat(json(y, "$.certainty")).isEqualTo("POSSIBLE");
    }

    @Test
    void noHistoricalDataIsNeverInvented() throws Exception {
        // vor 1814 gibt es im Beispiel keine Zugehoerigkeit
        String c = context(s.neugraben(), "1800");
        assertThat(json(c, "$.historicalLabel")).isEqualTo("Neugraben");
        assertThat(jsonList(c, "$.historicalChain[*]")).isEmpty();
        assertThat(json(c, "$.certainty")).isEqualTo("UNKNOWN");
        assertThat(jsonList(c, "$.notes[*]").toString()).contains("keine historische Zugehörigkeit belegt");

        // ohne Datum: keine historische Ansicht, nur die heutige
        String none = context(s.neugraben(), null);
        assertThat(json(none, "$.historicalLabel")).isNull();
        assertThat(json(none, "$.modernLabel")).isEqualTo("Neugraben, Hamburg, Deutschland");
        assertThat(json(none, "$.certainty")).isEqualTo("UNKNOWN");
    }

    @Test
    void placeSuggestionsAreDateAwareAndShowHistoricalAndCurrentLocation() throws Exception {
        String r = getJson("/api/places/search?treeId=" + s.treeId() + "&q=Neugraben&date=1854&includeGov=false");
        assertThat(json(r, "$.candidates.length()")).isEqualTo(1);
        assertThat(json(r, "$.candidates[0].historicalLabel")).isEqualTo("Neugraben, Königreich Hannover");
        assertThat(json(r, "$.candidates[0].modernLabel")).isEqualTo("Neugraben, Hamburg, Deutschland");
        assertThat(json(r, "$.candidates[0].typeLabel")).isEqualTo("Dorf");
        assertThat(json(r, "$.candidates[0].source")).isEqualTo("LOCAL");
        // Teilstrings und Gross-/Kleinschreibung
        assertThat(json(getJson("/api/places/search?treeId=" + s.treeId() + "&q=neugra&includeGov=false"), "$.candidates.length()")).isEqualTo(1);
        // zu kurze Eingabe -> keine Vorschlaege
        assertThat(json(getJson("/api/places/search?treeId=" + s.treeId() + "&q=n"), "$.candidates.length()")).isEqualTo(0);
    }

    @Test
    void ambiguousPlaceNamesYieldSeveralCandidatesWithDistinguishingContext() throws Exception {
        String r = getJson("/api/places/search?treeId=" + s.treeId() + "&q=Beispielstadt&date=1800&includeGov=false");
        assertThat(json(r, "$.candidates.length()")).isEqualTo(2);
        assertThat(jsonList(r, "$.candidates[*].historicalLabel")).containsExactlyInAnyOrder(
                "Beispielstadt, Herzogtum Nordland (fiktiv)", "Beispielstadt, Fürstentum Südland (fiktiv)");
        // 1900: der nördliche Ort ist schon aufgelöst -> dort keine belegte Zugehörigkeit, der südliche schon
        String later = getJson("/api/places/search?treeId=" + s.treeId() + "&q=Beispielstadt&date=1900&includeGov=false");
        assertThat(jsonList(later, "$.candidates[?(@.certainty=='CERTAIN')].historicalLabel")).containsExactly("Beispielstadt, Fürstentum Südland (fiktiv)");
        assertThat(jsonList(later, "$.candidates[?(@.certainty=='UNKNOWN')].placeId")).containsExactly(s.beispielstadtNord().toString());
    }

    @Test
    void eventsShowBothDisplayModesWithTheirOwnDate() throws Exception {
        String detail = getJson("/api/persons/" + s.johann());
        // Geburt 12.06.1854 in Neugraben -> Koenigreich Hannover
        assertThat(jsonList(detail, "$.events[?(@.type=='BIRT')].place.historicalLabel")).containsExactly("Neugraben, Königreich Hannover");
        assertThat(jsonList(detail, "$.events[?(@.type=='BIRT')].place.modernLabel")).containsExactly("Neugraben, Hamburg, Deutschland");
        assertThat(jsonList(detail, "$.events[?(@.type=='BIRT')].place.original")).containsExactly("Neugraben");
        // Tod 1921 in Harburg -> Provinz Hannover
        assertThat(jsonList(detail, "$.events[?(@.type=='DEAT')].place.historicalLabel")).containsExactly("Harburg, Provinz Hannover, Preußen, Deutschland");
        // Urenkelin 1950 -> Hamburg
        String gisela = getJson("/api/persons/" + s.gisela());
        assertThat(jsonList(gisela, "$.events[?(@.type=='BIRT')].place.historicalLabel")).containsExactly("Neugraben, Hamburg, Deutschland");
        // Zitat mit Beleg zur Geburt
        assertThat(jsonList(detail, "$.citations[*].page")).contains("Nr. 17");
    }

    @Test
    void placeHasHistoryNamesExternalIdsAndSources() throws Exception {
        String p = getJson("/api/places/" + s.neugraben());
        assertThat(json(p, "$.origin")).isEqualTo("MANUAL");
        assertThat(jsonList(p, "$.history[*].eventLabel")).containsExactly("Gebietsübergang");
        assertThat(jsonList(p, "$.history[*].date")).containsExactly("1937-04-01");
        assertThat(jsonList(p, "$.affiliations[*].parentName")).containsExactly("Königreich Hannover", "Provinz Hannover", "Hamburg");
        assertThat(jsonList(p, "$.externalIds[*].system")).containsExactly("BEISPIEL");
        assertThat(jsonList(p, "$.sources[*].reference").toString()).contains("Groß-Hamburg");
        // Mehrsprachigkeit
        UUID kingdom = uuid(getJson("/api/places?treeId=" + s.treeId() + "&q=Hannover"), "$[?(@.modernLabel=='Königreich Hannover')].id");
        assertThat(jsonList(getJson("/api/places/" + kingdom), "$.names[*].language")).contains("de", "en");
    }

    @Test
    void invalidAndContradictoryInputsAreRejectedOrFlagged() throws Exception {
        UUID tree = s.treeId();
        String place = postJson("/api/places", "{\"treeId\":\"" + tree + "\",\"name\":\"Testdorf\",\"typeCode\":\"VILLAGE\"}");
        UUID dorf = uuid(place, "$.id");
        UUID landA = uuid(postJson("/api/places", "{\"treeId\":\"" + tree + "\",\"name\":\"Land A\"}"), "$.id");
        UUID landB = uuid(postJson("/api/places", "{\"treeId\":\"" + tree + "\",\"name\":\"Land B\"}"), "$.id");

        // unverstaendliche Zeitangabe -> 400 mit Hinweis
        String bad = postJson("/api/places/" + dorf + "/affiliations", "{\"parentPlaceId\":\"" + landA + "\",\"from\":\"irgendwann\"}", HttpStatus.BAD_REQUEST);
        assertThat(json(bad, "$.detail").toString()).contains("nicht verständlich");
        // Selbstzugehörigkeit
        postJson("/api/places/" + dorf + "/affiliations", "{\"parentPlaceId\":\"" + dorf + "\"}", HttpStatus.UNPROCESSABLE_ENTITY);
        // Unbekannter Ortstyp
        postJson("/api/places", "{\"treeId\":\"" + tree + "\",\"name\":\"X\",\"typeCode\":\"GIBTSNICHT\"}", HttpStatus.UNPROCESSABLE_ENTITY);

        // widerspruechliche Angaben: zwei sichere, ueberlappende Zugehoerigkeiten
        postJson("/api/places/" + dorf + "/affiliations", "{\"parentPlaceId\":\"" + landA + "\",\"kind\":\"POLITICAL\",\"from\":\"1800\",\"to\":\"1850-12-31\"}");
        postJson("/api/places/" + dorf + "/affiliations", "{\"parentPlaceId\":\"" + landB + "\",\"kind\":\"POLITICAL\",\"from\":\"1820-01-01\",\"to\":\"1830-12-31\"}");
        String c = context(dorf, "1825-05-05");
        assertThat(jsonList(c, "$.conflicts[*].parentNames[*]")).contains("Land A", "Land B");
        assertThat(jsonList(c, "$.notes[*]").toString()).contains("Widersprüchliche");
        assertThat(json(c, "$.certainty")).isEqualTo("POSSIBLE");

        // letzter Name kann nicht geloescht werden
        UUID nameId = uuid(getJson("/api/places/" + dorf), "$.names[0].id");
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete("/api/places/" + dorf + "/names/" + nameId))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isUnprocessableEntity());
    }

    @Test
    void historicalNamesOfAPlaceDependOnTheDate() throws Exception {
        UUID tree = s.treeId();
        UUID ort = uuid(postJson("/api/places", "{\"treeId\":\"" + tree + "\",\"name\":\"Neustadtname\"}"), "$.id");
        // erster (undatierter) Name wird durch zwei datierte Namen ersetzt
        UUID first = uuid(getJson("/api/places/" + ort), "$.names[0].id");
        putJson("/api/places/" + ort + "/names/" + first, "{\"name\":\"Altdorf\",\"language\":\"de\",\"from\":\"1700\",\"to\":\"1899\"}");
        postJson("/api/places/" + ort + "/names", "{\"name\":\"Neudorf\",\"language\":\"de\",\"from\":\"1900\"}");
        postJson("/api/places/" + ort + "/names", "{\"name\":\"Newtown\",\"language\":\"en\",\"type\":\"ALTERNATIVE\",\"from\":\"1900\"}");

        assertThat(json(context(ort, "1850-01-01"), "$.historicalName")).isEqualTo("Altdorf");
        assertThat(json(context(ort, "1950-01-01"), "$.historicalName")).isEqualTo("Neudorf");   // amtlicher deutscher Name vor Alternativname
        assertThat(json(context(ort, "1950-01-01"), "$.modernName")).isEqualTo("Neudorf");
        // vor dem ersten Namen: naechstliegender Name, aber als "nicht belegt" gekennzeichnet
        String early = context(ort, "1500");
        assertThat(json(early, "$.historicalName")).isEqualTo("Altdorf");
        assertThat(json(early, "$.nameEvidence")).isEqualTo("NOT_ATTESTED");
    }
}
