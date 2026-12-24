package de.vornfahren.media;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import de.vornfahren.support.AbstractIT;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpStatus;

/**
 * GEDCOM-Medien: Verweise mit Pfaden eines anderen Rechners werden als Eintraege ohne Datei importiert, auch wenn sie
 * an Quellenangaben von Ereignissen und Namen haengen; ein lokaler Ordner ordnet die Dateien ueber den Dateinamen zu.
 */
class MediaFolderIT extends AbstractIT {

    @TempDir
    Path folder;

    private UUID importSample() throws Exception {
        UUID tree = newTree("Medien");
        byte[] ged = new ClassPathResource("gedcom/musterfeld.ged").getContentAsByteArray();
        confirmImport(uuid(uploadGedcom(tree, "musterfeld.ged", ged), "$.id"), false, HttpStatus.OK);
        return tree;
    }

    private String detail(UUID tree, String q) throws Exception {
        UUID id = uuid(getJson("/api/persons?treeId=" + tree + "&q=" + q), "$.content[0].id");
        return getJson("/api/persons/" + id);
    }

    @Test
    void documentsAttachedToCitationsOfEventsAndNamesAreImportedAndVisible() throws Exception {
        UUID tree = importSample();
        String heinrich = detail(tree, "Heinrich");
        // Dokument an der Quellenangabe der Geburt
        assertThat(jsonList(heinrich, "$.citations[?(@.page=='Seite 12')].media[*].originalFileRef")).containsExactly("bilder/anna.jpg");
        assertThat(jsonList(heinrich, "$.citations[?(@.page=='Seite 12')].media[*].hasFile")).containsExactly(false);
        // Dokument an der Quellenangabe zu einem Namen
        String marie = detail(tree, "Marie");
        assertThat(jsonList(marie, "$.citations[?(@.page=='Namensbeleg')].media[*].title")).containsExactly("Anna als Kind");

        String out = new String(exportGedcom(tree), StandardCharsets.UTF_8);
        assertThat(out).contains("1 NAME Marie /Beispiel/").contains("2 SOUR @S1@").contains("3 PAGE Namensbeleg");
        assertThat(out.split("\r\n")).contains("3 OBJE @O1@");
    }

    @Test
    void folderLinkAssignsFilesByNameWithoutCopyingOrEverDeletingOriginals() throws Exception {
        UUID tree = importSample();
        Path sub = Files.createDirectories(folder.resolve("scans"));
        Path jpg = sub.resolve("ANNA.jpg");              // andere Gross-/Kleinschreibung, Unterordner
        Files.write(jpg, new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, 1, 2, 3});

        String r = postJson("/api/media/link-folder", "{\"treeId\":\"" + tree + "\",\"folder\":\"" + folder.toString().replace("\\", "\\\\") + "\"}", HttpStatus.OK);
        assertThat(json(r, "$.withoutFile")).isEqualTo(1);
        assertThat(json(r, "$.linked")).isEqualTo(1);
        assertThat(json(r, "$.notFound")).isEqualTo(0);

        String heinrich = detail(tree, "Heinrich");
        UUID mediaId = uuid(heinrich, "$.citations[?(@.page=='Seite 12')].media[0].id");
        assertThat(jsonList(heinrich, "$.citations[?(@.page=='Seite 12')].media[*].hasFile")).containsExactly(true);
        assertThat(jsonList(heinrich, "$.citations[?(@.page=='Seite 12')].media[*].image")).containsExactly(true);

        var res = mvc.perform(get("/api/media/" + mediaId + "/file")).andExpect(status().isOk()).andReturn().getResponse();
        assertThat(res.getContentType()).isEqualTo("image/jpeg");
        assertThat(res.getContentAsByteArray()).hasSize(6);

        // zweiter Lauf: nichts mehr zuzuordnen
        String again = postJson("/api/media/link-folder", "{\"treeId\":\"" + tree + "\",\"folder\":\"" + folder.toString().replace("\\", "\\\\") + "\"}", HttpStatus.OK);
        assertThat(json(again, "$.withoutFile")).isEqualTo(0);

        // Loeschen des Eintrags loescht niemals die Originaldatei
        deleteOk("/api/media/" + mediaId);
        assertThat(Files.exists(jpg)).isTrue();
    }

    @Test
    void copyModeStoresACopyInTheApplicationMediaFolder() throws Exception {
        UUID tree = importSample();
        Path jpg = folder.resolve("anna.jpg");
        Files.write(jpg, new byte[]{(byte) 0xFF, (byte) 0xD8, 9, 9});
        postJson("/api/media/link-folder", "{\"treeId\":\"" + tree + "\",\"folder\":\"" + folder.toString().replace("\\", "\\\\") + "\",\"copy\":true}", HttpStatus.OK);
        UUID mediaId = uuid(detail(tree, "Heinrich"), "$.citations[?(@.page=='Seite 12')].media[0].id");
        assertThat(mvc.perform(get("/api/media/" + mediaId + "/file")).andReturn().getResponse().getContentAsByteArray()).hasSize(4);
        Files.delete(jpg);   // Original weg - die Kopie bleibt abrufbar
        mvc.perform(get("/api/media/" + mediaId + "/file")).andExpect(status().isOk());
    }

    @Test
    void reportsMissingFilesAndRejectsUnknownFolders() throws Exception {
        UUID tree = importSample();
        String r = postJson("/api/media/link-folder", "{\"treeId\":\"" + tree + "\",\"folder\":\"" + folder.toString().replace("\\", "\\\\") + "\"}", HttpStatus.OK);
        assertThat(json(r, "$.linked")).isEqualTo(0);
        assertThat(json(r, "$.notFound")).isEqualTo(1);
        assertThat(jsonList(r, "$.notFoundExamples[*]")).containsExactly("anna.jpg");

        String err = postJson("/api/media/link-folder", "{\"treeId\":\"" + tree + "\",\"folder\":\"Z:\\\\gibt\\\\es\\\\nicht\"}", HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(json(err, "$.detail").toString()).contains("existiert nicht");
    }
}
