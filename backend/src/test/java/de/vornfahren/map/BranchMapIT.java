package de.vornfahren.map;

import static org.assertj.core.api.Assertions.assertThat;

import de.vornfahren.support.AbstractIT;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;

/** Familienzweige: Zuordnung der Vorfahren zu Linien und Wahl des kennzeichnenden Ortes. */
class BranchMapIT extends AbstractIT {

    @Autowired
    JdbcClient jdbc;

    private UUID tree;
    private UUID root;
    private UUID father;
    private UUID mother;

    @BeforeEach
    void family() throws Exception {
        tree = newTree("Zweige " + UUID.randomUUID());
        root = person("Kim", "MALE", null);
        father = parent(root, "Vater", "MALE", "1950");
        mother = parent(root, "Mutter", "FEMALE", "1952");
    }

    private UUID person(String name, String sex, String birth) throws Exception {
        return newPerson(tree, name, "Zweig", sex, birth, null);
    }

    private UUID parent(UUID child, String name, String sex, String birth) throws Exception {
        UUID id = person(name, sex, birth);
        link(child, id);
        return id;
    }

    private void link(UUID child, UUID parentId) throws Exception {
        postJson("/api/persons/" + child + "/parents", "{\"existingPersonId\":\"" + parentId + "\"}");
    }

    private UUID place(String name, Double lat, Double lon) throws Exception {
        UUID id = uuid(postJson("/api/places", "{\"treeId\":\"" + tree + "\",\"name\":\"" + name + "\"}"), "$.id");
        if (lat != null) {
            putJson("/api/places/" + id, "{\"latitude\":" + lat + ",\"longitude\":" + lon + "}");
        }
        return id;
    }

    private void event(UUID person, String type, String date, UUID placeId) throws Exception {
        postJson("/api/persons/" + person + "/events", "{\"type\":\"" + type + "\",\"date\":\"" + date + "\",\"placeId\":\"" + placeId + "\"}");
    }

    private String branches(int depth) throws Exception {
        return getJson("/api/trees/" + tree + "/map/branches?rootId=" + root + "&depth=" + depth);
    }

    private static String of(UUID id, String field) {
        return "$.persons[?(@.id=='" + id + "')]." + field;
    }

    @Test
    void fourBranchesFollowTheGrandparentsAndKeepTheirKeyWhenOneIsUnknown() throws Exception {
        UUID ff = parent(father, "Opa", "MALE", "1920");
        UUID fm = parent(father, "Oma", "FEMALE", "1922");
        UUID mm = parent(mother, "Andere", "FEMALE", "1925");   // Mutters Vater ist unbekannt
        UUID old = parent(fm, "Uralt", "FEMALE", "1890");

        String j = branches(4);
        assertThat(jsonList(j, "$.branches[*].key")).containsExactly("FF", "FM", "MM");
        assertThat(jsonList(j, "$.branches[*].personCount")).containsExactly(1, 2, 1);
        assertThat(jsonList(j, "$.persons[*].id")).containsExactlyInAnyOrder(ff.toString(), fm.toString(), mm.toString(), old.toString());
        assertThat(jsonList(j, of(old, "branches[*]"))).containsExactly("FM");
        assertThat(jsonList(j, of(old, "generation"))).containsExactly(3);
        assertThat(json(j, "$.connecting")).as("die Eltern verbinden Zweige").isEqualTo(2);

        String two = branches(2);
        assertThat(jsonList(two, "$.branches[*].key")).containsExactly("F", "M");
        assertThat(jsonList(two, of(father, "branches[*]"))).containsExactly("F");
        assertThat(json(two, "$.connecting")).isEqualTo(0);
        assertThat(jsonList(branches(8), "$.branches[*].key")).containsExactly("FMM");
    }

    @Test
    void saysWhatEveryAncestorIsToTheStartingPerson() throws Exception {
        UUID opa = parent(father, "Opa", "MALE", null);
        UUID oma = parent(mother, "Oma", "FEMALE", null);
        UUID unknown = parent(oma, "Offen", "UNKNOWN", null);
        UUID greatGreat = parent(unknown, "Alt", "MALE", null);

        String j = branches(4);
        assertThat(jsonList(j, of(opa, "relation"))).containsExactly("Großvater");
        assertThat(jsonList(j, of(oma, "relation"))).containsExactly("Großmutter");
        assertThat(jsonList(j, of(unknown, "relation"))).containsExactly("Urgroßelternteil");
        assertThat(jsonList(j, of(greatGreat, "relation"))).containsExactly("Ururgroßvater");
        assertThat(jsonList(j, "$.junctions[?(@.id=='" + mother + "')].relation")).containsExactly("Mutter");
    }

    @Test
    void someoneWhoIsAncestorOnTwoLinesBelongsToBoth() throws Exception {
        UUID ff = parent(father, "Opa", "MALE", null);
        UUID mf = parent(mother, "OpaZwei", "MALE", null);
        UUID shared = parent(ff, "Gemeinsam", "FEMALE", "1850");
        link(mf, shared);

        String j = branches(4);
        assertThat(jsonList(j, of(shared, "branches[*]"))).containsExactly("FF", "MF");
        assertThat(jsonList(j, "$.persons[?(@.id=='" + shared + "')]")).hasSize(1);
    }

    @Test
    void adoptiveParentsDoNotEnterTheLinesWhenBirthParentsAreKnown() throws Exception {
        UUID ff = parent(father, "Opa", "MALE", null);
        UUID adoptive = person("Adoptiv", "MALE", null);
        postJson("/api/persons/" + root + "/parents", "{\"existingPersonId\":\"" + adoptive + "\",\"relation\":\"ADOPTED\"}");

        String two = branches(2);
        assertThat(jsonList(two, "$.persons[*].id")).contains(father.toString(), ff.toString()).doesNotContain(adoptive.toString());
    }

    @Test
    void eachAncestorGetsTheMostTellingPlaceThatHasCoordinates() throws Exception {
        UUID born = parent(father, "Opa", "MALE", null);
        UUID substitute = parent(father, "Oma", "FEMALE", "1901");
        UUID nowhere = parent(mother, "OpaZwei", "MALE", null);
        UUID empty = parent(mother, "OmaZwei", "FEMALE", null);
        UUID dorf = place("Dorf", 52.0, 10.0);
        UUID stadt = place("Stadt", 53.0, 10.0);
        UUID ohne = place("Ohnelage", null, null);
        event(born, "DEAT", "1980", stadt);
        event(born, "BIRT", "1900", dorf);
        event(substitute, "BIRT", "1901", ohne);
        event(substitute, "DEAT", "1981", stadt);
        event(nowhere, "BIRT", "1899", ohne);
        event(nowhere, "RESI", "1930", ohne);

        String j = branches(4);
        assertThat(jsonList(j, of(born, "spot.name"))).containsExactly("Dorf");
        assertThat(jsonList(j, of(born, "spot.eventType"))).containsExactly("BIRT");
        assertThat(jsonList(j, of(born, "year"))).containsExactly(1900);
        assertThat(jsonList(j, of(substitute, "spot.name"))).containsExactly("Stadt");
        assertThat(jsonList(j, of(substitute, "passedOver.name"))).containsExactly("Ohnelage");
        assertThat(jsonList(j, of(substitute, "passedOver.eventLabel"))).containsExactly("Geburt");
        assertThat(jsonList(j, of(nowhere, "spot"))).containsExactly((Object) null);
        assertThat(jsonList(j, of(nowhere, "unlocated[*].name"))).containsExactly("Ohnelage");
        assertThat(jsonList(j, of(empty, "unlocated[*]"))).isEmpty();
    }

    @Test
    void marriagePlaceCountsForBothAndNonPlacesAreIgnored() throws Exception {
        UUID ff = parent(father, "Opa", "MALE", null);
        UUID fm = parent(father, "Oma", "FEMALE", null);
        UUID kirche = place("Heiratsort", 51.0, 9.0);
        UUID family = jdbc.sql("select family_id from family_members where person_id = :p and role = 'PARTNER'").param("p", ff)
                .query(UUID.class).single();
        postJson("/api/families/" + family + "/events", "{\"type\":\"MARR\",\"date\":\"1920\",\"placeId\":\"" + kirche + "\"}");
        UUID note = place("siehe Notiz", null, null);
        event(ff, "BIRT", "1890", note);
        jdbc.sql("insert into place_review (place_id, tree_id, status) values (:p, :t, 'NOT_A_PLACE')").param("p", note).param("t", tree).update();

        String j = branches(4);
        assertThat(jsonList(j, of(ff, "spot.name"))).containsExactly("Heiratsort");
        assertThat(jsonList(j, of(fm, "spot.name"))).containsExactly("Heiratsort");
        assertThat(jsonList(j, of(ff, "passedOver"))).containsExactly((Object) null);
    }

    @Test
    void deliversTheStepsAndWhereTheBranchesComeTogether() throws Exception {
        UUID ff = parent(father, "Opa", "MALE", "1920");
        UUID fm = parent(father, "Oma", "FEMALE", "1922");
        UUID old = parent(fm, "Uralt", "FEMALE", "1890");
        UUID dorf = place("Dorf", 52.0, 10.0);
        event(father, "BIRT", "1950", dorf);

        String j = branches(4);
        assertThat(jsonList(j, of(fm, "parents[*]"))).containsExactly(old.toString());
        assertThat(jsonList(j, of(old, "parents[*]"))).isEmpty();
        assertThat(jsonList(j, "$.junctions[*].id")).containsExactlyInAnyOrder(root.toString(), father.toString(), mother.toString());
        assertThat(jsonList(j, "$.persons[*].id")).doesNotContain(root.toString(), father.toString(), mother.toString());
        String atFather = "$.junctions[?(@.id=='" + father + "')].";
        assertThat(jsonList(j, atFather + "branches[*]")).containsExactly("FF", "FM");
        assertThat(jsonList(j, atFather + "parents[*]")).containsExactlyInAnyOrder(ff.toString(), fm.toString());
        assertThat(jsonList(j, atFather + "spot.name")).containsExactly("Dorf");
        assertThat(jsonList(j, "$.junctions[?(@.id=='" + mother + "')].branches[*]")).as("ohne erfasste Eltern kein Zweig").isEmpty();
        assertThat(jsonList(j, "$.junctions[?(@.id=='" + root + "')].parents[*]")).containsExactlyInAnyOrder(father.toString(), mother.toString());
    }

    private void textEvent(UUID person, String type, String date, String placeText) throws Exception {
        postJson("/api/persons/" + person + "/events",
                "{\"type\":\"" + type + "\",\"date\":\"" + date + "\",\"placeText\":\"" + placeText + "\"}");
    }

    private UUID familyOf(UUID partner) {
        return jdbc.sql("select family_id from family_members where person_id = :p and role = 'PARTNER' order by family_id limit 1")
                .param("p", partner).query(UUID.class).single();
    }

    @Test
    void namesTheCouplesInWhichTheLinesMeetWithTheirWedding() throws Exception {
        UUID ff = parent(father, "Opa", "MALE", "1920");
        UUID fm = parent(father, "Oma", "FEMALE", "1922");
        parent(mother, "OpaZwei", "MALE", null);
        UUID kirche = place("Heiratsort", 51.0, 9.0);
        postJson("/api/families/" + familyOf(ff) + "/events",
                "{\"type\":\"MARR\",\"date\":\"3 MAY 1946\",\"placeId\":\"" + kirche + "\"}");

        String j = branches(4);
        assertThat(jsonList(j, "$.couples[*].childId")).containsExactlyInAnyOrder(root.toString(), father.toString());
        String atFather = "$.couples[?(@.childId=='" + father + "')].";
        assertThat(jsonList(j, atFather + "fatherId")).containsExactly(ff.toString());
        assertThat(jsonList(j, atFather + "motherId")).containsExactly(fm.toString());
        assertThat(jsonList(j, atFather + "wedding.place")).containsExactly("Heiratsort");
        assertThat(jsonList(j, atFather + "wedding.year")).containsExactly(1946);
        assertThat(jsonList(j, "$.couples[?(@.childId=='" + root + "')].wedding")).containsExactly((Object) null);
    }

    @Test
    void listsEntriesOfOneLifeThatBelongTogetherButLieFarApart() throws Exception {
        UUID ff = parent(father, "Opa", "MALE", null);
        UUID fm = parent(father, "Oma", "FEMALE", null);
        UUID mf = parent(mother, "OpaZwei", "MALE", null);
        UUID nah = place("Nah", 52.0, 10.0);
        UUID daneben = place("Daneben", 52.1, 10.0);
        UUID weit = place("Weit", 54.0, 10.0);
        // Geburt und Taufe 222 km auseinander
        event(ff, "BIRT", "1 FEB 1890", nah);
        event(ff, "CHR", "18 FEB 1890", weit);
        // Tod und Bestattung nah beieinander; Wohnort weit weg, aber an einem anderen Tag
        event(ff, "DEAT", "3 MAR 1960", nah);
        event(ff, "BURI", "7 MAR 1960", daneben);
        event(ff, "RESI", "1930", weit);
        // ohne Koordinaten zaehlt nur ein anderes Bundesland im Ortstext
        textEvent(fm, "BIRT", "FEB 1892", "Kiebitzmoor, Tannenburg, Schleswig-Holstein, Germany");
        textEvent(fm, "CHR", "18 FEB 1892", "Ilsum, Hollenburg, Niedersachsen, Germany");
        textEvent(fm, "DEAT", "1950", "Elskop, Tannenburg, Schleswig-Holstein, Germany");
        textEvent(fm, "BURI", "1950", "Krempe, Tannenburg, Schleswig-Holstein, Germany");
        // derselbe Tag; Jahresangaben allein reichen dafuer nicht
        event(mf, "RESI", "21 OCT 1895", weit);
        postJson("/api/persons/" + mf + "/events", "{\"type\":\"BIRT\",\"date\":\"1870\",\"placeId\":\"" + nah + "\"}");
        event(mf, "DEAT", "21 OCT 1895", nah);

        String j = branches(4);
        assertThat(jsonList(j, "$.checks[?(@.personId=='" + ff + "')].rule")).containsExactly("BIRTH_BAPTISM");
        assertThat(jsonList(j, "$.checks[?(@.personId=='" + ff + "')].km")).containsExactly(222);
        assertThat(jsonList(j, "$.checks[?(@.personId=='" + ff + "')].first.place")).containsExactly("Nah");
        assertThat(jsonList(j, "$.checks[?(@.personId=='" + ff + "')].second.place")).containsExactly("Weit");
        assertThat(jsonList(j, "$.checks[?(@.personId=='" + fm + "')].rule")).containsExactly("BIRTH_BAPTISM");
        assertThat(jsonList(j, "$.checks[?(@.personId=='" + fm + "')].km")).containsExactly((Object) null);
        assertThat(jsonList(j, "$.checks[?(@.personId=='" + fm + "')].first.region")).containsExactly("Schleswig-Holstein");
        assertThat(jsonList(j, "$.checks[?(@.personId=='" + fm + "')].second.region")).containsExactly("Niedersachsen");
        assertThat(jsonList(j, "$.checks[?(@.personId=='" + mf + "')].rule")).containsExactly("SAME_DAY");
        assertThat(jsonList(j, "$.checks[*].personId")).last().isEqualTo(fm.toString());
    }

    @Test
    void wrongDepthOrForeignPersonIsRejected() throws Exception {
        getJson("/api/trees/" + tree + "/map/branches?rootId=" + root + "&depth=3", HttpStatus.UNPROCESSABLE_ENTITY);
        UUID other = newTree("Anderer " + UUID.randomUUID());
        getJson("/api/trees/" + other + "/map/branches?rootId=" + root, HttpStatus.NOT_FOUND);
    }
}
