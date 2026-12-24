package de.vornfahren.family;

import static org.assertj.core.api.Assertions.assertThat;

import de.vornfahren.support.AbstractIT;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

class FamilyRelationshipIT extends AbstractIT {

    private UUID addPartner(UUID person, String given, String surname, String type) throws Exception {
        return uuid(postJson("/api/persons/" + person + "/partners", """
                {"newPerson":{"names":[{"given":"%s","surname":"%s"}]},"partnershipType":"%s"}""".formatted(given, surname, type)), "$.personId");
    }

    private String relatives(UUID p) throws Exception {
        return getJson("/api/persons/" + p + "/relatives");
    }

    @Test
    void multipleMarriagesAndDivorceAreSeparateFamilies() throws Exception {
        UUID tree = newTree("Mehrere Ehen");
        UUID hans = newPerson(tree, "Hans", "Beck", "MALE", "1900", null);
        UUID first = addPartner(hans, "Erna", "Alt", "MARRIAGE");
        UUID second = addPartner(hans, "Frieda", "Neu", "MARRIAGE");

        String rel = relatives(hans);
        assertThat(json(rel, "$.partnerFamilies.length()")).isEqualTo(2);

        UUID firstFamily = uuid(rel, "$.partnerFamilies[?(@.partner.id=='" + first + "')].familyId");
        postJson("/api/families/" + firstFamily + "/events", "{\"type\":\"MARR\",\"date\":\"1925\"}");
        postJson("/api/families/" + firstFamily + "/events", "{\"type\":\"DIV\",\"date\":\"1935\"}");
        putJson("/api/families/" + firstFamily, "{\"status\":\"DIVORCED\"}");

        rel = relatives(hans);
        List<Object> status = jsonList(rel, "$.partnerFamilies[?(@.partner.id=='" + first + "')].status");
        assertThat(status).containsExactly("DIVORCED");
        List<Object> divorce = jsonList(rel, "$.partnerFamilies[?(@.partner.id=='" + first + "')].divorce.date.original");
        assertThat(divorce).containsExactly("1935");
        // Reihenfolge: nach Heiratsdatum (erste Ehe zuerst, Ehe ohne Datum am Ende)
        assertThat(json(rel, "$.partnerFamilies[0].partner.id")).isEqualTo(first.toString());
        assertThat(json(rel, "$.partnerFamilies[1].partner.id")).isEqualTo(second.toString());

        // gleiche Partner nicht doppelt
        postJson("/api/persons/" + hans + "/partners", "{\"existingPersonId\":\"" + first + "\"}", HttpStatus.UNPROCESSABLE_ENTITY);
    }

    @Test
    void parentsChildrenSiblingsAndHalfSiblings() throws Exception {
        UUID tree = newTree("Geschwister");
        UUID father = newPerson(tree, "Vater", "Test", "MALE", "1900", null);
        UUID mother = addPartner(father, "Mutter", "Test", "MARRIAGE");
        UUID famId = uuid(relatives(father), "$.partnerFamilies[0].familyId");
        UUID kid1 = uuid(postJson("/api/persons/" + father + "/children", "{\"newPerson\":{\"names\":[{\"given\":\"Kind1\",\"surname\":\"Test\"}],\"birth\":{\"date\":\"1925\"}}}"), "$.personId");
        UUID kid2 = uuid(postJson("/api/persons/" + mother + "/children", "{\"familyId\":\"" + famId + "\",\"newPerson\":{\"names\":[{\"given\":\"Kind2\",\"surname\":\"Test\"}],\"birth\":{\"date\":\"1927\"}}}"), "$.personId");
        // Halbgeschwister: Vater hat mit anderer Partnerin ein Kind
        UUID second = addPartner(father, "Zweite", "Frau", "MARRIAGE");
        UUID secondFam = uuid(relatives(father), "$.partnerFamilies[?(@.partner.id=='" + second + "')].familyId");
        UUID half = uuid(postJson("/api/persons/" + father + "/children", "{\"familyId\":\"" + secondFam + "\",\"newPerson\":{\"names\":[{\"given\":\"Halb\",\"surname\":\"Test\"}]}}"), "$.personId");

        String rel = relatives(kid1);
        assertThat(json(rel, "$.parentFamilies[0].parents.length()")).isEqualTo(2);
        List<Object> full = jsonList(rel, "$.siblings[?(@.type=='FULL')].person.id");
        List<Object> halves = jsonList(rel, "$.siblings[?(@.type=='HALF')].person.id");
        assertThat(full).containsExactly(kid2.toString());
        assertThat(halves).containsExactly(half.toString());
        // Stiefmutter des Kindes = zweite Frau des Vaters
        List<Object> step = jsonList(rel, "$.stepParents[*].id");
        assertThat(step).containsExactly(second.toString());
        // Kinder der Eltern
        assertThat(json(relatives(father), "$.partnerFamilies[0].children.length()")).isEqualTo(2);
    }

    @Test
    void adoptionAndUnknownParent() throws Exception {
        UUID tree = newTree("Adoption");
        UUID child = newPerson(tree, "Kind", "Adoptiert", "FEMALE", "1950", null);
        // leibliche Mutter bekannt, Vater unbekannt (Familie mit nur einem Partner)
        UUID bio = uuid(postJson("/api/persons/" + child + "/parents", "{\"newPerson\":{\"names\":[{\"given\":\"Leibliche\",\"surname\":\"Mutter\"}]},\"relation\":\"BIRTH\"}"), "$.personId");
        // Adoptiveltern in eigener Familie
        UUID adoptive = uuid(postJson("/api/persons/" + child + "/parents", "{\"newPerson\":{\"names\":[{\"given\":\"Adoptiv\",\"surname\":\"Vater\"}]},\"relation\":\"ADOPTED\"}"), "$.personId");

        String rel = relatives(child);
        assertThat(json(rel, "$.parentFamilies.length()")).isEqualTo(2);
        List<Object> birthParents = jsonList(rel, "$.parentFamilies[?(@.relation=='BIRTH')].parents[*].id");
        assertThat(birthParents).containsExactly(bio.toString());
        List<Object> adoptedParents = jsonList(rel, "$.parentFamilies[?(@.relation=='ADOPTED')].parents[*].id");
        assertThat(adoptedParents).containsExactly(adoptive.toString());
        // unbekannter zweiter Elternteil: nur ein Partner in der leiblichen Familie
        List<Object> parentCounts = jsonList(rel, "$.parentFamilies[?(@.relation=='BIRTH')].parents.length()");
        assertThat(parentCounts).containsExactly(1);
    }

    @Test
    void thirdParentInSameFamilyIsRejectedWithHint() throws Exception {
        UUID tree = newTree("Eltern");
        UUID child = newPerson(tree, "Kind", "X", "MALE", null, null);
        postJson("/api/persons/" + child + "/parents", "{\"newPerson\":{\"names\":[{\"given\":\"A\"}]}}");
        postJson("/api/persons/" + child + "/parents", "{\"newPerson\":{\"names\":[{\"given\":\"B\"}]}}");
        String err = postJson("/api/persons/" + child + "/parents", "{\"newPerson\":{\"names\":[{\"given\":\"C\"}]}}", HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(json(err, "$.detail").toString()).contains("zwei Elternteile");
    }

    @Test
    void cyclesInLineageAreRejected() throws Exception {
        UUID tree = newTree("Zyklus");
        UUID grandpa = newPerson(tree, "Opa", "Z", "MALE", null, null);
        UUID dad = uuid(postJson("/api/persons/" + grandpa + "/children", "{\"newPerson\":{\"names\":[{\"given\":\"Papa\"}]}}"), "$.personId");
        UUID son = uuid(postJson("/api/persons/" + dad + "/children", "{\"newPerson\":{\"names\":[{\"given\":\"Sohn\"}]}}"), "$.personId");
        // Opa soll Kind seines Enkels werden -> Kreis
        String err = postJson("/api/persons/" + son + "/children", "{\"existingPersonId\":\"" + grandpa + "\"}", HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(json(err, "$.detail").toString()).contains("eigener Vorfahr");
        // Selbstreferenz
        postJson("/api/persons/" + son + "/parents", "{\"existingPersonId\":\"" + son + "\"}", HttpStatus.UNPROCESSABLE_ENTITY);
    }

    @Test
    void stepChildRelationAndFamilyEditing() throws Exception {
        UUID tree = newTree("Stief");
        UUID mother = newPerson(tree, "Mutter", "S", "FEMALE", null, null);
        UUID stepFather = addPartner(mother, "Stiefvater", "S", "MARRIAGE");
        UUID fam = uuid(relatives(mother), "$.partnerFamilies[0].familyId");
        UUID kid = uuid(postJson("/api/persons/" + stepFather + "/children", "{\"familyId\":\"" + fam + "\",\"relation\":\"STEP\",\"newPerson\":{\"names\":[{\"given\":\"Stiefkind\"}]}}"), "$.personId");

        String famDto = getJson("/api/families/" + fam);
        assertThat(jsonList(famDto, "$.children[*].childRelation")).containsExactly("STEP");
        putJson("/api/families/" + fam + "/members/" + kid + "/relation?relation=ADOPTED", "{}");
        assertThat(jsonList(getJson("/api/families/" + fam), "$.children[*].childRelation")).containsExactly("ADOPTED");

        // Mitglied entfernen
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete("/api/families/" + fam + "/members/" + kid))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk());
        assertThat(json(getJson("/api/families/" + fam), "$.children.length()")).isEqualTo(0);
    }
}
