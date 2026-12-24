package de.vornfahren.association;

import static org.assertj.core.api.Assertions.assertThat;

import de.vornfahren.support.AbstractIT;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

/** Paten aus geteilten Ereignissen ("_SHAR", Family Tree Maker): Uebernahme, Anzeige, Verwandtschaft, Nachnamen, Export. */
class GodparentIT extends AbstractIT {

    /** Frei erfundene Daten. @I3@ und @I6@ sind nur Paten, @I4@ ist Onkel und Pate, @I7@ steht voellig fuer sich. */
    private static final String GED = String.join("\r\n",
            "0 HEAD", "1 SOUR TEST", "1 GEDC", "2 VERS 5.5.1", "2 FORM LINEAGE-LINKED", "1 CHAR UTF-8",
            "0 @I1@ INDI", "1 NAME Karl /Taufkind/", "1 SEX M", "1 FAMC @F1@",
            "1 CHR", "2 DATE 7 NOV 1915", "2 PLAC Musterdorf",
            "2 _SHAR @I3@", "3 ROLE Godparent", "2 _SHAR @I4@", "3 ROLE Godparent",
            "0 @I2@ INDI", "1 NAME Vater /Taufkind/", "1 SEX M", "1 FAMC @F2@", "1 FAMS @F1@",
            "0 @I3@ INDI", "1 NAME Elise /Patentante/", "1 SEX F",
            "0 @I4@ INDI", "1 NAME Onkel /Taufkind/", "1 SEX M", "1 FAMC @F2@",
            "1 CHR", "2 DATE 1880", "2 _SHAR @I6@", "3 ROLE Godparent",
            "0 @I5@ INDI", "1 NAME Opa /Taufkind/", "1 SEX M", "1 FAMS @F2@",
            "0 @I6@ INDI", "1 NAME Kuno /Gevatter/", "1 SEX M",
            "0 @I7@ INDI", "1 NAME Solo /Allein/", "1 SEX U",
            "0 @F1@ FAM", "1 HUSB @I2@", "1 CHIL @I1@",
            "0 @F2@ FAM", "1 HUSB @I5@", "1 CHIL @I2@", "1 CHIL @I4@",
            "0 TRLR", "");

    private UUID tree;

    private UUID importInto(UUID target, byte[] content) throws Exception {
        String uploaded = uploadGedcom(target, "paten.ged", content);
        confirmImport(uuid(uploaded, "$.id"), true, HttpStatus.OK);
        return target;
    }

    private UUID byName(UUID inTree, String surname, String given) throws Exception {
        String page = getJson("/api/persons?treeId=" + inTree + "&surname=" + surname + "&given=" + given);
        return uuid(page, "$.content[0].id");
    }

    private UUID who(String surname, String given) throws Exception {
        return byName(tree, surname, given);
    }

    private String relation(UUID a, UUID b) throws Exception {
        return getJson("/api/trees/" + tree + "/relationship?from=" + a + "&to=" + b);
    }

    @BeforeEach
    void setUp() throws Exception {
        tree = importInto(newTree("Paten " + UUID.randomUUID()), GED.getBytes(StandardCharsets.UTF_8));
    }

    @Test
    void importMakesGodparentsVisibleOnBothSides() throws Exception {
        String elise = getJson("/api/persons/" + who("Patentante", "Elise") + "/associations");
        assertThat(jsonList(elise, "$.participations[*].roleLabel")).containsExactly("Patin");
        assertThat(jsonList(elise, "$.participations[*].eventType")).containsExactly("CHR");
        assertThat(jsonList(elise, "$.participations[0].owners[*].name")).containsExactly("Karl Taufkind");
        assertThat(jsonList(elise, "$.participations[*].date")).containsExactly("7 NOV 1915");

        String karl = getJson("/api/persons/" + who("Taufkind", "Karl") + "/associations");
        assertThat(jsonList(karl, "$.onOwnEvents[0].participants[*].name")).containsExactly("Elise Patentante", "Onkel Taufkind");
        assertThat(jsonList(karl, "$.onOwnEvents[0].participants[*].roleLabel")).containsExactly("Patin", "Pate");
        assertThat(jsonList(karl, "$.participations[*]")).isEmpty();
    }

    @Test
    void godparenthoodIsNamedButNeverCalledKinship() throws Exception {
        UUID elise = who("Patentante", "Elise");
        UUID karl = who("Taufkind", "Karl");
        UUID vater = who("Taufkind", "Vater");

        String direct = relation(elise, karl);
        assertThat(json(direct, "$.kind")).isEqualTo("GODPARENT");
        assertThat((String) json(direct, "$.summary")).contains("nicht als verwandt erfasst");
        assertThat(jsonList(direct, "$.godparent[*].text")).containsExactly("Elise Patentante war Patin bei der Taufe von Karl Taufkind (7 NOV 1915).");

        String viaGodchild = relation(elise, vater);
        assertThat(json(viaGodchild, "$.kind")).isEqualTo("GODPARENT");
        assertThat(jsonList(viaGodchild, "$.godparent[*].text")).containsExactly(
                "Elise Patentante war Patin bei der Taufe von Karl Taufkind (7 NOV 1915).", "Karl Taufkind ist Sohn von Vater Taufkind.");
        assertThat(jsonList(viaGodchild, "$.lines[*]")).isEmpty();
    }

    @Test
    void realKinshipStaysKinshipAndMentionsTheGodparenthoodAdditionally() throws Exception {
        String r = relation(who("Taufkind", "Onkel"), who("Taufkind", "Karl"));
        assertThat(json(r, "$.kind")).isEqualTo("BLOOD");
        assertThat(json(r, "$.summary")).isEqualTo("Onkel Taufkind ist Onkel von Karl Taufkind.");
        assertThat(jsonList(r, "$.godparent[*].text").toString()).contains("war Pate bei der Taufe von Karl Taufkind");
    }

    @Test
    void twoGodparentsAreConnectedThroughTheirGodchildrenAndLonersAreExplained() throws Exception {
        String r = relation(who("Patentante", "Elise"), who("Gevatter", "Kuno"));
        assertThat(json(r, "$.kind")).isEqualTo("GODPARENT");
        assertThat(jsonList(r, "$.godparent[*].text")).hasSize(3);
        assertThat(jsonList(r, "$.godparent[*].text").toString()).contains("Kuno Gevatter war Pate bei der Taufe von Onkel Taufkind (1880).");

        String none = relation(who("Allein", "Solo"), who("Taufkind", "Karl"));
        assertThat(json(none, "$.kind")).isEqualTo("NONE");
        assertThat(jsonList(none, "$.notes[*]").toString()).contains("Solo Allein ist in keiner Familie als Kind oder Partner erfasst.")
                .doesNotContain("Karl Taufkind ist in keiner Familie");
    }

    @Test
    void personsRecordedOnlyAsGodparentsDoNotCountAsSurnamesUnlessWanted() throws Exception {
        String standard = getJson("/api/trees/" + tree + "/surnames");
        assertThat(jsonList(standard, "$.groups[*].name")).containsExactlyInAnyOrder("Taufkind", "Allein");
        assertThat(json(standard, "$.godparentOnly")).isEqualTo(2);
        assertThat(json(standard, "$.includeGodparents")).isEqualTo(false);
        String all = getJson("/api/trees/" + tree + "/surnames?includeGodparents=true");
        assertThat(jsonList(all, "$.groups[*].name")).containsExactlyInAnyOrder("Taufkind", "Allein", "Patentante", "Gevatter");
    }

    @Test
    void exportKeepsGodparentsSurvivesReimportAndNeverPointsToDeletedPersons() throws Exception {
        String exported = new String(exportGedcom(tree), StandardCharsets.UTF_8);
        assertThat(exported).contains("_SHAR @I3@").contains("_SHAR @I4@").contains("_SHAR @I6@").contains("ROLE Godparent");

        UUID copy = importInto(newTree("Paten Kopie " + UUID.randomUUID()), exported.getBytes(StandardCharsets.UTF_8));
        assertThat(jsonList(getJson("/api/persons/" + byName(copy, "Patentante", "Elise") + "/associations"), "$.participations[*].roleLabel"))
                .containsExactly("Patin");

        UUID elise = who("Patentante", "Elise");
        UUID karl = who("Taufkind", "Karl");
        deleteOk("/api/persons/" + elise);
        assertThat(jsonList(getJson("/api/persons/" + karl + "/associations"), "$.onOwnEvents[0].participants[*].name"))
                .containsExactly("Onkel Taufkind");
        String after = new String(exportGedcom(tree), StandardCharsets.UTF_8);
        assertThat(after).doesNotContain("@I3@").contains("_SHAR @I4@");
    }
}
