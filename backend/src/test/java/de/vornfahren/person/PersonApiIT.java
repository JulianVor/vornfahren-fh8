package de.vornfahren.person;

import static org.assertj.core.api.Assertions.assertThat;

import de.vornfahren.support.AbstractIT;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

class PersonApiIT extends AbstractIT {

    @Test
    void createWithNamesAndFuzzyBirthDateKeepsOriginalText() throws Exception {
        UUID tree = newTree("Personen 1");
        String body = postJson("/api/persons", """
                {"treeId":"%s","sex":"MALE","notes":"Müller im Dorf",
                 "names":[{"type":"BIRTH","given":"Johann Heinrich","surname":"Meyer","primary":true},
                          {"type":"AKA","given":"Hinrich","surname":"Meier"}],
                 "birth":{"date":"um 1854","placeText":"Neugraben"},
                 "death":{"date":"zwischen 1920 und 1925"}}""".formatted(tree));

        assertThat(json(body, "$.summary.displayName")).isEqualTo("Johann Heinrich Meyer");
        assertThat(json(body, "$.summary.birthDate")).isEqualTo("um 1854");
        assertThat(json(body, "$.summary.birthYear")).isEqualTo(1854);
        assertThat(json(body, "$.summary.birthPlace")).isEqualTo("Neugraben");
        assertThat(json(body, "$.summary.deathDate")).isEqualTo("zwischen 1920 und 1925");
        assertThat(json(body, "$.names.length()")).isEqualTo(2);

        List<Object> qualifiers = jsonList(body, "$.events[?(@.type=='BIRT')].date.qualifier");
        assertThat(qualifiers).containsExactly("ABOUT");
        List<Object> gedcom = jsonList(body, "$.events[?(@.type=='DEAT')].date.gedcom");
        assertThat(gedcom).containsExactly("BET 1920 AND 1925");
    }

    @Test
    void invalidDateIsRejectedWithUnderstandableMessage() throws Exception {
        UUID tree = newTree("Personen 2");
        String body = postJson("/api/persons", """
                {"treeId":"%s","names":[{"given":"Anna","surname":"X"}],"birth":{"date":"31.02.1854"}}""".formatted(tree),
                HttpStatus.BAD_REQUEST);
        assertThat(json(body, "$.detail").toString()).contains("gibt es nicht");
    }

    @Test
    void freeTextDateIsStoredAsPhraseWithoutLosingInformation() throws Exception {
        UUID tree = newTree("Personen 3");
        String body = postJson("/api/persons", """
                {"treeId":"%s","names":[{"given":"Anna","surname":"X"}],"birth":{"date":"Anfang des 18. Jahrhunderts"}}"""
                .formatted(tree));
        assertThat(json(body, "$.summary.birthDate")).isEqualTo("Anfang des 18. Jahrhunderts");
        assertThat(json(body, "$.events[0].date.parsed")).isEqualTo(false);
    }

    @Test
    void personWithoutAnyNameIsAllowed() throws Exception {
        UUID tree = newTree("Personen 4");
        String body = postJson("/api/persons", "{\"treeId\":\"" + tree + "\"}");
        assertThat(json(body, "$.summary.displayName")).isEqualTo("Unbekannt");
    }

    @Test
    void searchCoversNameVariantsYearsPlacesPaginationAndSorting() throws Exception {
        UUID tree = newTree("Personen Suche");
        for (int i = 0; i < 30; i++) {
            newPerson(tree, "Person" + i, "Muster", "UNKNOWN", (1800 + i) + "", null);
        }
        UUID anna = uuid(postJson("/api/persons", """
                {"treeId":"%s","sex":"FEMALE","names":[{"type":"BIRTH","given":"Anna","surname":"Schmidt","primary":true},
                 {"type":"MARRIED","given":"Anna","surname":"Brinkmann"}],
                 "birth":{"date":"vor 1850","placeText":"Neugraben"},"death":{"date":"1901","placeText":"Harburg"}}"""
                .formatted(tree)), "$.summary.id");

        // Namensvariante (Ehename) findet die Person
        String byVariant = getJson("/api/persons?treeId=" + tree + "&q=Brinkmann");
        assertThat(json(byVariant, "$.totalElements")).isEqualTo(1);
        assertThat(json(byVariant, "$.content[0].id")).isEqualTo(anna.toString());

        // Vorname + Nachname getrennt, beliebige Reihenfolge im Freitext
        assertThat(json(getJson("/api/persons?treeId=" + tree + "&q=Schmidt Anna"), "$.totalElements")).isEqualTo(1);
        assertThat(json(getJson("/api/persons?treeId=" + tree + "&given=ann&surname=schm"), "$.totalElements")).isEqualTo(1);

        // Orte und Sterbejahr
        assertThat(json(getJson("/api/persons?treeId=" + tree + "&birthPlace=neugra"), "$.totalElements")).isEqualTo(1);
        assertThat(json(getJson("/api/persons?treeId=" + tree + "&deathPlace=harburg"), "$.totalElements")).isEqualTo(1);
        assertThat(json(getJson("/api/persons?treeId=" + tree + "&deathYearFrom=1900&deathYearTo=1902"), "$.totalElements")).isEqualTo(1);

        // "vor 1850" ueberschneidet Anfrage 1840-1849 (unscharfes Datum), nicht aber 1851-1860
        assertThat(json(getJson("/api/persons?treeId=" + tree + "&surname=Schmidt&birthYearFrom=1840&birthYearTo=1849"), "$.totalElements")).isEqualTo(1);
        assertThat(json(getJson("/api/persons?treeId=" + tree + "&surname=Schmidt&birthYearFrom=1851&birthYearTo=1860"), "$.totalElements")).isEqualTo(0);

        // Pagination serverseitig
        String page = getJson("/api/persons?treeId=" + tree + "&size=10&page=1");
        assertThat(json(page, "$.totalElements")).isEqualTo(31);
        assertThat(json(page, "$.totalPages")).isEqualTo(4);
        assertThat(json(page, "$.content.length()")).isEqualTo(10);

        // Sortierung nach Geburtsjahr absteigend: Anna ("vor 1850" -> 1849) vor 1829, 1828
        String sorted = getJson("/api/persons?treeId=" + tree + "&sort=birthYear&dir=desc&size=3");
        List<Object> years = jsonList(sorted, "$.content[*].birthYear");
        assertThat(years).containsExactly(1849, 1829, 1828);

        // andere Staemme bleiben unsichtbar
        UUID other = newTree("Anderer Baum");
        assertThat(json(getJson("/api/persons?treeId=" + other), "$.totalElements")).isEqualTo(0);
    }

    @Test
    void updateReplacesNamesAndDetectsConcurrentModification() throws Exception {
        UUID tree = newTree("Personen Update");
        UUID id = newPerson(tree, "Karl", "Alt", "MALE", "1900", null);
        String detail = getJson("/api/persons/" + id);
        Object version = json(detail, "$.version");
        UUID nameId = uuid(detail, "$.names[0].id");

        String updated = putJson("/api/persons/" + id, """
                {"sex":"MALE","version":%s,"names":[{"id":"%s","type":"BIRTH","given":"Karl-Heinz","surname":"Neu","primary":true}],
                 "birth":{"date":"12.03.1900","placeText":"Hamburg"},"death":{}}""".formatted(version, nameId));
        assertThat(json(updated, "$.summary.displayName")).isEqualTo("Karl-Heinz Neu");
        assertThat(json(updated, "$.summary.birthDate")).isEqualTo("12.03.1900");
        assertThat(json(updated, "$.names.length()")).isEqualTo(1);

        // veraltete Version -> 409 mit verstaendlicher Meldung
        String conflict = mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put("/api/persons/" + id)
                        .contentType("application/json").content("{\"version\":" + version + ",\"notes\":\"x\"}"))
                .andReturn().getResponse().getContentAsString();
        assertThat(conflict).contains("Zwischenzeitlich");
    }

    @Test
    void deleteRemovesPersonEventsAndEmptyFamilies() throws Exception {
        UUID tree = newTree("Personen Delete");
        UUID id = newPerson(tree, "Karl", "Weg", "MALE", "1900", "1950");
        postJson("/api/persons/" + id + "/partners", "{\"newPerson\":{\"names\":[{\"given\":\"Eva\",\"surname\":\"Weg\"}]}}");
        deleteOk("/api/persons/" + id);
        getJson("/api/persons/" + id, HttpStatus.NOT_FOUND);
        // Eva bleibt, die Familie mit nur noch einem Mitglied bleibt bestehen (Eva als Partnerin)
        assertThat(json(getJson("/api/persons?treeId=" + tree), "$.totalElements")).isEqualTo(1);
    }

    @Test
    void timelineContainsOwnAndRelatedEventsSortedByDate() throws Exception {
        UUID tree = newTree("Zeitachse");
        UUID father = newPerson(tree, "Heinrich", "Alt", "MALE", "1820", "1880");
        String added = postJson("/api/persons/" + father + "/partners",
                "{\"newPerson\":{\"names\":[{\"given\":\"Marie\",\"surname\":\"Alt\"}]},\"partnershipType\":\"MARRIAGE\"}");
        UUID fam = uuid(added, "$.familyId");
        postJson("/api/families/" + fam + "/events", "{\"type\":\"MARR\",\"date\":\"1850-05-01\",\"placeText\":\"Harburg\"}");
        postJson("/api/persons/" + father + "/children", "{\"familyId\":\"" + fam + "\",\"newPerson\":{\"names\":[{\"given\":\"Karl\",\"surname\":\"Alt\"}],\"birth\":{\"date\":\"1852\"}}}");
        postJson("/api/persons/" + father + "/events", "{\"type\":\"OCCU\",\"description\":\"Schmied\",\"date\":\"1845\"}");

        String detail = getJson("/api/persons/" + father);
        List<Object> labels = jsonList(detail, "$.timeline[*].label");
        assertThat(labels).containsSubsequence("Geburt", "Beruf: Schmied", "Heirat mit Marie Alt", "Geburt des Kindes Karl Alt", "Tod");
    }
}
