package de.vornfahren.gedcom;

import static org.assertj.core.api.Assertions.assertThat;

import de.vornfahren.support.AbstractIT;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpStatus;

class GedcomImportExportIT extends AbstractIT {

    private byte[] sample() throws IOException {
        return new ClassPathResource("gedcom/musterfeld.ged").getContentAsByteArray();
    }

    private List<Object> warningCodes(String importBody) throws Exception {
        UUID id = uuid(importBody, "$.id");
        return jsonList(getJson("/api/gedcom/imports/" + id + "/warnings?size=500"), "$.content[*].code");
    }

    /** Export ohne Kopfbereich (Datum/Zeit/Dateiname) fuer Vergleiche. */
    private static String body(byte[] export) {
        String text = new String(export, StandardCharsets.UTF_8);
        return text.substring(text.indexOf("\r\n0 @", 0) + 2);
    }

    @Test
    void previewDoesNotWriteAnyDataAndReportsEverythingNoticeable() throws Exception {
        UUID tree = newTree("GEDCOM Vorschau");
        String imp = uploadGedcom(tree, "musterfeld.ged", sample());

        assertThat(json(imp, "$.status")).isEqualTo("PREVIEW_READY");
        assertThat(json(imp, "$.charset")).isEqualTo("UTF-8");
        assertThat(json(imp, "$.gedcomVersion")).isEqualTo("5.5.1");
        assertThat(json(imp, "$.sourceSystem")).isEqualTo("Testprogramm 1.2");
        assertThat(json(imp, "$.counts.persons")).isEqualTo(6);
        assertThat(json(imp, "$.counts.families")).isEqualTo(2);
        assertThat(json(imp, "$.counts.sources")).isEqualTo(1);
        assertThat(json(imp, "$.counts.media")).isEqualTo(1);
        assertThat((Integer) json(imp, "$.counts.unknownTags")).isGreaterThan(5);

        // noch nichts uebernommen
        assertThat(json(getJson("/api/persons?treeId=" + tree), "$.totalElements")).isEqualTo(0);

        List<Object> codes = warningCodes(imp);
        assertThat(codes).contains("UNRESOLVED_REFERENCE", "INVALID_DATE", "DATE_PHRASE");

        String preview = getJson("/api/gedcom/imports/" + uuid(imp, "$.id") + "/preview");
        assertThat(jsonList(preview, "$.samplePersons[*].name")).contains("Heinrich Musterfeld", "Marie Beispiel", "Unbekannt".replace("Unbekannt", "Kopf"));
    }

    @Test
    void confirmImportsPersonsFamiliesEventsPlacesSourcesNotesAndMedia() throws Exception {
        UUID tree = newTree("GEDCOM Import");
        String imp = uploadGedcom(tree, "musterfeld.ged", sample());
        String confirmed = confirmImport(uuid(imp, "$.id"), false, HttpStatus.OK);
        assertThat(json(confirmed, "$.status")).isEqualTo("CONFIRMED");
        assertThat(json(confirmed, "$.counts.persons")).isEqualTo(6);

        String list = getJson("/api/persons?treeId=" + tree + "&q=Heinrich");
        assertThat(json(list, "$.totalElements")).isEqualTo(1);
        UUID heinrich = uuid(list, "$.content[0].id");
        String detail = getJson("/api/persons/" + heinrich);

        // mehrere Namen / Namensvarianten
        assertThat(jsonList(detail, "$.names[*].type")).containsExactly("BIRTH", "AKA");
        assertThat(json(detail, "$.names[0].nickname")).isEqualTo("Heini");
        assertThat(getJson("/api/persons?treeId=" + tree + "&q=Musterfeldt")).contains("Heinrich Musterfeld");

        // Ereignisse mit Originaldatum und Originalort
        assertThat(json(detail, "$.summary.birthDate")).isEqualTo("12 MAR 1820");
        assertThat(json(detail, "$.summary.deathDate")).isEqualTo("BET 1880 AND 1885");
        assertThat(jsonList(detail, "$.events[?(@.type=='BIRT')].place.original")).containsExactly("Neugraben, Harburg, Hannover, Deutschland");
        assertThat(jsonList(detail, "$.events[?(@.type=='OCCU')].description")).containsExactly("Schmied");
        assertThat(jsonList(detail, "$.events[?(@.type=='FACT')].customType")).containsExactly("Ancestor Count");

        // ungueltiges Datum: Originaltext bleibt, nicht geparst
        assertThat(jsonList(detail, "$.events[?(@.type=='EVEN')].date.original")).containsExactly("31 FEB 1850");
        assertThat(jsonList(detail, "$.events[?(@.type=='EVEN')].date.parsed")).containsExactly(false);

        // Notizen: inline (CONT/CONC) und aus NOTE-Datensatz
        String notes = json(detail, "$.notes").toString();
        assertThat(notes).contains("Hinweis zum Beruf: Hufschmied.\nZweite Zeile der Notiz. und ein sehr langer Anhang");
        assertThat(notes).contains("Gemeinsame Notiz aus einem NOTE-Datensatz\nmit zweiter Zeile");

        // Quelle + Zitat am Geburtsereignis
        assertThat(jsonList(detail, "$.citations[*].sourceTitle")).contains("Kirchenbuch Neugraben");
        assertThat(jsonList(detail, "$.citations[*].page")).contains("Seite 12");

        // Familien: zwei Ehen, Scheidung, Adoption
        String rel = getJson("/api/persons/" + heinrich + "/relatives");
        assertThat(json(rel, "$.partnerFamilies.length()")).isEqualTo(2);
        assertThat(jsonList(rel, "$.partnerFamilies[*].partner.displayName")).containsExactlyInAnyOrder("Marie Beispiel", "Elise Zweitfrau");
        assertThat(jsonList(rel, "$.partnerFamilies[?(@.partner.displayName=='Marie Beispiel')].divorce.date.original")).containsExactly("1860");
        assertThat(jsonList(rel, "$.partnerFamilies[?(@.partner.displayName=='Marie Beispiel')].status")).containsExactly("DIVORCED");
        assertThat(jsonList(rel, "$.partnerFamilies[?(@.partner.displayName=='Elise Zweitfrau')].children[*].relation")).containsExactly("ADOPTED");
        // inkonsistenter Verweis (Kopf -> F1, nicht in CHIL): wird als Kind uebernommen
        assertThat(jsonList(rel, "$.partnerFamilies[?(@.partner.displayName=='Marie Beispiel')].children[*].person.displayName"))
                .containsExactlyInAnyOrder("Karl Musterfeld", "Kopf");

        // Medium als Eintrag ohne Datei
        UUID anna = uuid(getJson("/api/persons?treeId=" + tree + "&q=Fremd"), "$.content[0].id");
        String media = getJson("/api/persons/" + anna + "/media");
        assertThat(jsonList(media, "$[*].originalFileRef")).containsExactly("bilder/anna.jpg");
        assertThat(jsonList(media, "$[*].hasFile")).containsExactly(false);
    }

    @Test
    void importedPlaceHierarchyIsNeverTreatedAsHistoricalAffiliation() throws Exception {
        UUID tree = newTree("GEDCOM Orte");
        String imp = uploadGedcom(tree, "musterfeld.ged", sample());
        confirmImport(uuid(imp, "$.id"), false, HttpStatus.OK);
        UUID heinrich = uuid(getJson("/api/persons?treeId=" + tree + "&q=Heinrich"), "$.content[0].id");
        String detail = getJson("/api/persons/" + heinrich);

        UUID placeId = uuid(detail, "$.events[?(@.type=='BIRT')].place.placeId");
        // moderne Sicht = der Text laut GEDCOM, historische Sicht = nur der Ortsname, keine erfundene Zugehoerigkeit
        assertThat(jsonList(detail, "$.events[?(@.type=='BIRT')].place.modernLabel")).containsExactly("Neugraben, Harburg, Hannover, Deutschland");
        assertThat(jsonList(detail, "$.events[?(@.type=='BIRT')].place.historicalLabel")).containsExactly("Neugraben");
        assertThat(jsonList(detail, "$.events[?(@.type=='BIRT')].place.hasHistoricalData")).containsExactly(false);
        assertThat(jsonList(detail, "$.events[?(@.type=='BIRT')].place.certainty")).containsExactly("UNKNOWN");

        String place = getJson("/api/places/" + placeId);
        assertThat(json(place, "$.origin")).isEqualTo("GEDCOM_IMPORT");
        assertThat(jsonList(place, "$.affiliations[*].validity")).containsOnly("UNDATED");
        assertThat(jsonList(place, "$.affiliations[*].confidence")).containsOnly("UNVERIFIED");
        assertThat(json(place, "$.latitude")).isEqualTo(53.4731);
        // gleicher Ortstext in mehreren Ereignissen -> ein Ort
        UUID marie = uuid(getJson("/api/persons?treeId=" + tree + "&q=Marie"), "$.content[0].id");
        UUID mariePlace = uuid(getJson("/api/persons/" + marie), "$.events[?(@.type=='BIRT')].place.placeId");
        assertThat(mariePlace).isEqualTo(placeId);
    }

    @Test
    void unknownTagsAndOriginalDataSurviveImportAndExport() throws Exception {
        UUID tree = newTree("GEDCOM Export");
        confirmImport(uuid(uploadGedcom(tree, "musterfeld.ged", sample()), "$.id"), false, HttpStatus.OK);
        String out = new String(exportGedcom(tree), StandardCharsets.UTF_8);

        assertThat(out).startsWith("﻿0 HEAD");
        assertThat(out).contains("2 VERS 5.5.1").contains("1 CHAR UTF-8").contains("1 SUBM @SUBM1@").contains("0 @SUBM1@ SUBM");
        // urspruengliche Kennungen
        assertThat(out).contains("0 @I1@ INDI").contains("0 @F2@ FAM").contains("0 @S1@ SOUR").contains("0 @O1@ OBJE");
        // unbekannte Tags an Person, Ereignis, Ort, Zitat, Familie, Quelle
        assertThat(out).contains("1 _CUSTOMTAG Eigener Wert").contains("2 _SUB Unterwert");
        assertThat(out).contains("2 _VERIFIED ja").contains("2 AGE 0").contains("3 _LOC1 unbekannter Unterknoten am Ort");
        assertThat(out).contains("3 _FREM zusätzliche Zitat-Angabe");
        assertThat(out).contains("1 _FAMTAG Familienwert").contains("1 _SQUELLE intern");
        assertThat(out).contains("1 REFN 4711").contains("1 CHAN").contains("3 TIME 08:39:48");
        // Daten in GEDCOM-Schreibweise, Originalort, Beziehungen
        assertThat(out).contains("2 DATE 12 MAR 1820").contains("2 DATE BET 1880 AND 1885").contains("2 DATE FROM 1845 TO 1880");
        assertThat(out).contains("2 PLAC Neugraben, Harburg, Hannover, Deutschland");
        assertThat(out).contains("4 LATI N53.4731").contains("4 LONG E9.8464");
        assertThat(out).contains("2 PEDI adopted").contains("1 HUSB @I1@").contains("1 WIFE @I2@").contains("1 CHIL @I3@");
        assertThat(out).contains("2 DATE (31 FEB 1850)");
        // Notizen mit CONT, Fakt mit Typ, Repository
        assertThat(out).contains("1 NOTE Hinweis zum Beruf: Hufschmied.").contains("2 CONT Zweite Zeile der Notiz. und ein sehr langer Anhang");
        assertThat(out).contains("1 FACT 633").contains("2 TYPE Ancestor Count");
        assertThat(out).contains("1 REPO @R1@").contains("0 @R1@ REPO").contains("1 NAME Beispielarchiv Hamburg, Signatur KB-1820");
        assertThat(out).contains("1 FILE bilder/anna.jpg");
        // nicht aufloesbarer Verweis bleibt als Rohtext erhalten
        assertThat(out).contains("1 CHIL @I999@");
        assertThat(out).endsWith("0 TRLR\r\n");
    }

    @Test
    void submitterUsesAFreeXrefAndKeepsOriginalReferences() throws Exception {
        String ged = """
                0 HEAD
                1 GEDC
                2 VERS 5.5.1
                1 CHAR UTF-8
                0 @SUBM1@ INDI
                1 NAME Anna /Muster/
                1 SOUR @SUBM2@
                0 @SUBM2@ SOUR
                1 TITL Kirchenbuch
                0 TRLR
                """;
        UUID tree = newTree("Kollision bei Einreicherkennung");
        confirmImport(uuid(uploadGedcom(tree, "kennung.ged", ged.getBytes(StandardCharsets.UTF_8)), "$.id"), false, HttpStatus.OK);
        String out = new String(exportGedcom(tree), StandardCharsets.UTF_8);
        assertThat(out).contains("0 @SUBM1@ INDI", "0 @SUBM2@ SOUR", "1 SOUR @SUBM2@", "1 SUBM @SUBM3@", "0 @SUBM3@ SUBM");
        assertThat(out.lines().filter(line -> line.startsWith("0 @")).map(line -> line.split(" ")[1]).toList())
                .doesNotHaveDuplicates();
    }

    @Test
    void roundTripIsStableAcrossGenerations() throws Exception {
        UUID tree1 = newTree("Roundtrip 1");
        confirmImport(uuid(uploadGedcom(tree1, "musterfeld.ged", sample()), "$.id"), false, HttpStatus.OK);
        byte[] gen1 = exportGedcom(tree1);

        UUID tree2 = newTree("Roundtrip 2");
        String imp2 = uploadGedcom(tree2, "gen1.ged", gen1);
        assertThat(json(imp2, "$.counts.persons")).isEqualTo(6);
        assertThat(json(imp2, "$.counts.families")).isEqualTo(2);
        confirmImport(uuid(imp2, "$.id"), false, HttpStatus.OK);
        byte[] gen2 = exportGedcom(tree2);

        assertThat(body(gen2)).isEqualTo(body(gen1));
        // und noch eine Generation
        UUID tree3 = newTree("Roundtrip 3");
        confirmImport(uuid(uploadGedcom(tree3, "gen2.ged", gen2), "$.id"), false, HttpStatus.OK);
        assertThat(body(exportGedcom(tree3))).isEqualTo(body(gen1));
    }

    @Test
    void repeatedImportOfSameFileRequiresExplicitAcknowledgement() throws Exception {
        UUID tree = newTree("Wiederholter Import");
        confirmImport(uuid(uploadGedcom(tree, "musterfeld.ged", sample()), "$.id"), false, HttpStatus.OK);

        String again = uploadGedcom(tree, "musterfeld.ged", sample());
        assertThat(json(again, "$.needsAcknowledgement")).isEqualTo(true);
        assertThat(json(again, "$.duplicateOfImportId")).isNotNull();
        assertThat(warningCodes(again)).contains("DUPLICATE_FILE");

        String refused = confirmImport(uuid(again, "$.id"), false, HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(json(refused, "$.detail").toString()).contains("bereits");
        assertThat(json(getJson("/api/persons?treeId=" + tree), "$.totalElements")).isEqualTo(6);

        // verworfen -> nichts passiert
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete("/api/gedcom/imports/" + uuid(again, "$.id")))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk());
        assertThat(json(getJson("/api/gedcom/imports/" + uuid(again, "$.id")), "$.status")).isEqualTo("CANCELLED");
    }

    @Test
    void modifiedFileWithSamePeopleIsReportedAsProbableDuplicatesAndNeverMerged() throws Exception {
        UUID tree = newTree("Duplikate");
        confirmImport(uuid(uploadGedcom(tree, "a.ged", sample()), "$.id"), false, HttpStatus.OK);

        String changed = new String(sample(), StandardCharsets.UTF_8).replace("0 TRLR", "0 @N9@ NOTE andere Datei\n0 TRLR");
        String again = uploadGedcom(tree, "b.ged", changed.getBytes(StandardCharsets.UTF_8));
        assertThat(json(again, "$.duplicateOfImportId")).isNull();
        assertThat((Integer) json(again, "$.probableDuplicates")).isGreaterThanOrEqualTo(4);
        assertThat(warningCodes(again)).contains("PROBABLE_DUPLICATE");
        confirmImport(uuid(again, "$.id"), false, HttpStatus.UNPROCESSABLE_ENTITY);

        confirmImport(uuid(again, "$.id"), true, HttpStatus.OK);
        // bewusst doppelt, nichts automatisch zusammengefuehrt
        assertThat(json(getJson("/api/persons?treeId=" + tree + "&q=Heinrich"), "$.totalElements")).isEqualTo(2);
        // Orte werden aber wiederverwendet (kein Ortsduplikat durch zweiten Import)
        assertThat(((List<?>) jsonList(getJson("/api/places?treeId=" + tree + "&q=Neugraben"), "$[*].id")).size()).isEqualTo(2);
    }

    @Test
    void importIntoNewTreeIsSeparateFromExistingData() throws Exception {
        UUID tree = newTree("Basis");
        confirmImport(uuid(uploadGedcom(tree, "musterfeld.ged", sample()), "$.id"), false, HttpStatus.OK);

        String imp = uploadGedcom(null, "musterfeld.ged", sample());
        assertThat(json(imp, "$.needsAcknowledgement")).isEqualTo(false);
        UUID newTree = uuid(imp, "$.treeId");
        assertThat(newTree).isNotEqualTo(tree);
        confirmImport(uuid(imp, "$.id"), false, HttpStatus.OK);
        assertThat(json(getJson("/api/persons?treeId=" + newTree), "$.totalElements")).isEqualTo(6);
        assertThat(json(getJson("/api/persons?treeId=" + tree), "$.totalElements")).isEqualTo(6);
    }

    @Test
    void invalidFilesAreReportedWithoutImportingAnything() throws Exception {
        UUID tree = newTree("Fehlerfaelle");
        String notGedcom = uploadGedcom(tree, "brief.txt", "Dies ist ein Brief, kein GEDCOM.\nZweite Zeile".getBytes(StandardCharsets.UTF_8));
        assertThat(json(notGedcom, "$.status")).isEqualTo("FAILED");
        assertThat(json(notGedcom, "$.errorMessage").toString()).contains("HEAD");
        String refused = confirmImport(uuid(notGedcom, "$.id"), true, HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(json(refused, "$.detail").toString()).contains("nicht mehr bestätigt");

        // leere Datei
        var req = org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart("/api/gedcom/imports")
                .file(new org.springframework.mock.web.MockMultipartFile("file", "leer.ged", "text/plain", new byte[0]))
                .param("treeId", tree.toString());
        var res = mvc.perform(req).andReturn().getResponse();
        assertThat(res.getStatus()).isEqualTo(422);

        assertThat(json(getJson("/api/persons?treeId=" + tree), "$.totalElements")).isEqualTo(0);
    }

    @Test
    void truncatedFileIsImportedWithWarning() throws Exception {
        UUID tree = newTree("Abgeschnitten");
        String truncated = new String(sample(), StandardCharsets.UTF_8).replace("0 TRLR\n", "").replace("0 TRLR\r\n", "");
        String imp = uploadGedcom(tree, "abgeschnitten.ged", truncated.getBytes(StandardCharsets.UTF_8));
        assertThat(warningCodes(imp)).contains("MISSING_TRLR");
        assertThat(json(imp, "$.status")).isEqualTo("PREVIEW_READY");
    }

    @Test
    void gedcom7IsReadWithClearNotice() throws Exception {
        UUID tree = newTree("GEDCOM 7");
        String ged = "0 HEAD\n1 GEDC\n2 VERS 7.0\n0 @I1@ INDI\n1 NAME Zoë /Sieben/\n1 BIRT\n2 DATE 1 JAN 1900\n0 TRLR\n";
        String imp = uploadGedcom(tree, "sieben.ged", ged.getBytes(StandardCharsets.UTF_8));
        assertThat(warningCodes(imp)).contains("GEDCOM7_PARTIAL");
        assertThat(json(imp, "$.counts.persons")).isEqualTo(1);
    }

    @Test
    void windows1252FileWithUmlautsImportsCorrectly() throws Exception {
        UUID tree = newTree("Zeichensatz");
        String ged = "0 HEAD\n1 GEDC\n2 VERS 5.5.1\n1 CHAR ANSI\n0 @I1@ INDI\n1 NAME Jürgen /Müller-Lüdenscheidt/\n0 TRLR\n";
        String imp = uploadGedcom(tree, "ansi.ged", ged.getBytes(java.nio.charset.Charset.forName("windows-1252")));
        assertThat(json(imp, "$.charset")).isEqualTo("windows-1252");
        confirmImport(uuid(imp, "$.id"), false, HttpStatus.OK);
        assertThat(getJson("/api/persons?treeId=" + tree)).contains("Jürgen Müller-Lüdenscheidt");
    }
}
