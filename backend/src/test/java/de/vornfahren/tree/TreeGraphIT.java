package de.vornfahren.tree;

import static org.assertj.core.api.Assertions.assertThat;

import de.vornfahren.support.AbstractIT;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class TreeGraphIT extends AbstractIT {

    /** Legt rekursiv eine vollstaendige Ahnentafel an (jede Person hat Vater und Mutter) und liefert die Wurzelperson. */
    private UUID pedigree(UUID tree, int generations) throws Exception {
        UUID root = newPerson(tree, "Proband", "G0", "MALE", "2000", null);
        addAncestors(root, "G", 1, generations);
        return root;
    }

    private void addAncestors(UUID child, String prefix, int gen, int max) throws Exception {
        if (gen > max) {
            return;
        }
        UUID father = uuid(postJson("/api/persons/" + child + "/parents", """
                {"newPerson":{"sex":"MALE","names":[{"given":"Vater","surname":"G%d"}],"birth":{"date":"%d"}}}""".formatted(gen, 2000 - 30 * gen)), "$.personId");
        UUID mother = uuid(postJson("/api/persons/" + child + "/parents", """
                {"newPerson":{"sex":"FEMALE","names":[{"given":"Mutter","surname":"G%d"}],"birth":{"date":"%d"}}}""".formatted(gen, 2000 - 30 * gen)), "$.personId");
        addAncestors(father, prefix, gen + 1, max);
        addAncestors(mother, prefix, gen + 1, max);
    }

    @Test
    void ancestorsAreLoadedGenerationWiseWithLoadBoundaryFlags() throws Exception {
        UUID tree = newTree("Ahnentafel");
        UUID root = pedigree(tree, 4);   // 1 + 2 + 4 + 8 + 16 = 31 Personen

        String g2 = getJson("/api/trees/" + tree + "/ancestors?personId=" + root + "&generations=2");
        assertThat(json(g2, "$.persons.length()")).isEqualTo(7);       // Proband + 2 + 4
        assertThat(json(g2, "$.families.length()")).isEqualTo(3);      // Familie des Probanden + 2 Elternfamilien
        List<Object> more = jsonList(g2, "$.persons[?(@.hasMoreAncestors==true)].id");
        assertThat(more).hasSize(4);                                   // die vier Grosseltern haben weitere Vorfahren

        String g4 = getJson("/api/trees/" + tree + "/ancestors?personId=" + root + "&generations=4");
        assertThat(json(g4, "$.persons.length()")).isEqualTo(31);
        assertThat(jsonList(g4, "$.persons[?(@.hasMoreAncestors==true)].id")).isEmpty();
        assertThat(json(g4, "$.truncated")).isEqualTo(false);
    }

    @Test
    void descendantsIncludePartnersAndMarkMoreDescendants() throws Exception {
        UUID tree = newTree("Nachkommen");
        UUID root = newPerson(tree, "Ahn", "D", "MALE", "1800", null);
        UUID c1 = uuid(postJson("/api/persons/" + root + "/children", "{\"newPerson\":{\"names\":[{\"given\":\"Kind1\"}]}}"), "$.personId");
        uuid(postJson("/api/persons/" + root + "/children", "{\"newPerson\":{\"names\":[{\"given\":\"Kind2\"}]}}"), "$.personId");
        UUID g1 = uuid(postJson("/api/persons/" + c1 + "/children", "{\"newPerson\":{\"names\":[{\"given\":\"Enkel\"}]}}"), "$.personId");
        uuid(postJson("/api/persons/" + g1 + "/children", "{\"newPerson\":{\"names\":[{\"given\":\"Urenkel\"}]}}"), "$.personId");
        postJson("/api/persons/" + c1 + "/partners", "{\"newPerson\":{\"names\":[{\"given\":\"Schwiegertochter\"}]}}");

        String d1 = getJson("/api/trees/" + tree + "/descendants?personId=" + root + "&generations=1");
        assertThat(jsonList(d1, "$.persons[?(@.displayName=='Kind1')]")).hasSize(1);
        assertThat(jsonList(d1, "$.persons[?(@.displayName=='Enkel')]")).isEmpty();
        // Kind1 hat weitere Nachkommen -> Markierung zum Nachladen
        assertThat(jsonList(d1, "$.persons[?(@.displayName=='Kind1' && @.hasMoreDescendants==true)]")).hasSize(1);

        String d3 = getJson("/api/trees/" + tree + "/descendants?personId=" + root + "&generations=3");
        assertThat(json(d3, "$.persons.length()")).isEqualTo(6);  // Ahn, 2 Kinder, Schwiegertochter, Enkel, Urenkel
    }

    @Test
    void familyViewShowsParentsSiblingsPartnersAndChildren() throws Exception {
        UUID tree = newTree("Familienansicht");
        UUID me = newPerson(tree, "Ich", "F", "MALE", "1970", null);
        postJson("/api/persons/" + me + "/parents", "{\"newPerson\":{\"names\":[{\"given\":\"Vater\"}]}}");
        UUID mom = uuid(postJson("/api/persons/" + me + "/parents", "{\"newPerson\":{\"names\":[{\"given\":\"Mutter\"}]}}"), "$.personId");
        UUID fam = uuid(getJson("/api/persons/" + me + "/relatives"), "$.parentFamilies[0].familyId");
        postJson("/api/families/" + fam + "/members", "{\"personId\":\"" + newPerson(tree, "Schwester", "F", "FEMALE", "1972", null) + "\",\"role\":\"CHILD\"}");
        postJson("/api/persons/" + me + "/partners", "{\"newPerson\":{\"names\":[{\"given\":\"Partnerin\"}]}}");
        postJson("/api/persons/" + me + "/children", "{\"newPerson\":{\"names\":[{\"given\":\"Tochter\"}]}}");

        String g = getJson("/api/trees/" + tree + "/family?personId=" + me);
        List<Object> names = jsonList(g, "$.persons[*].displayName");
        assertThat(names).containsExactlyInAnyOrder("Ich F", "Vater", "Mutter", "Schwester F", "Partnerin", "Tochter");
        assertThat(mom).isNotNull();
    }

    @Test
    void selectionContainsThePersonsAndTheirParentsAndMarksWhatCanBeOpened() throws Exception {
        UUID tree = newTree("Auswahl");
        UUID root = pedigree(tree, 3);

        String g = getJson("/api/trees/" + tree + "/selection?persons=" + root);
        assertThat(json(g, "$.persons.length()")).isEqualTo(3);                                  // Proband und Eltern
        assertThat(jsonList(g, "$.persons[?(@.hasMoreAncestors==true)].displayName"))
                .containsExactlyInAnyOrder("Vater G1", "Mutter G1");                              // deren Eltern fehlen noch
        assertThat(jsonList(g, "$.persons[?(@.displayName=='Vater G1')].childCount")).containsExactly(1);

        UUID father = UUID.fromString((String) TreeGraphIT.<Object>jsonList(g, "$.persons[?(@.displayName=='Vater G1')].id").get(0));
        String both = getJson("/api/trees/" + tree + "/selection?persons=" + root + "," + father);
        assertThat(json(both, "$.persons.length()")).isEqualTo(5);                               // dazu die Eltern des Vaters
        getJson("/api/trees/" + newTree("fremd") + "/selection?persons=" + root, org.springframework.http.HttpStatus.NOT_FOUND);
    }

    @Test
    void personFromAnotherTreeIsNotFound() throws Exception {
        UUID t1 = newTree("A");
        UUID t2 = newTree("B");
        UUID p = newPerson(t1, "X", "Y", "MALE", null, null);
        getJson("/api/trees/" + t2 + "/ancestors?personId=" + p, org.springframework.http.HttpStatus.NOT_FOUND);
    }
}
