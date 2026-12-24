package de.vornfahren.gedcom;

import static org.assertj.core.api.Assertions.assertThat;

import de.vornfahren.support.AbstractIT;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.http.HttpStatus;

/**
 * Optionaler Test mit einer eigenen, echten GEDCOM-Datei. Wird nur ausgefuehrt, wenn die Systemeigenschaft gesetzt ist:
 * <pre>mvn test -Dtest=RealFileSmokeIT -Dvornfahren.realGedcom=C:\pfad\datei.ged</pre>
 * Es werden keine Personendaten ausgegeben; geprueft werden Importmenge, Roundtrip-Stabilitaet und Laufzeit.
 */
@EnabledIfSystemProperty(named = "vornfahren.realGedcom", matches = ".+")
class RealFileSmokeIT extends AbstractIT {

    @Test
    void importExportRoundTripWithRealFile() throws Exception {
        Path file = Path.of(System.getProperty("vornfahren.realGedcom"));
        byte[] bytes = Files.readAllBytes(file);
        UUID tree = newTree("Echte Datei");

        long t0 = System.nanoTime();
        String imp = uploadGedcom(tree, file.getFileName().toString(), bytes);
        long t1 = System.nanoTime();
        System.out.println("[REAL] Upload+Analyse: " + (t1 - t0) / 1_000_000 + " ms");
        System.out.println("[REAL] status=" + json(imp, "$.status") + " charset=" + json(imp, "$.charset") + " version=" + json(imp, "$.gedcomVersion")
                + " system=" + json(imp, "$.sourceSystem"));
        System.out.println("[REAL] counts: persons=" + json(imp, "$.counts.persons") + " families=" + json(imp, "$.counts.families")
                + " events=" + json(imp, "$.counts.events") + " sources=" + json(imp, "$.counts.sources") + " media=" + json(imp, "$.counts.media")
                + " notes=" + json(imp, "$.counts.notes") + " places=" + json(imp, "$.counts.places") + " unknownTags=" + json(imp, "$.counts.unknownTags"));
        System.out.println("[REAL] warnings: info=" + json(imp, "$.warningCounts.info") + " warning=" + json(imp, "$.warningCounts.warning")
                + " error=" + json(imp, "$.warningCounts.error"));
        String warnings = getJson("/api/gedcom/imports/" + uuid(imp, "$.id") + "/warnings?size=500");
        var codes = new java.util.TreeMap<String, Integer>();
        for (Object c : jsonList(warnings, "$.content[*].code")) {
            codes.merge(c.toString(), 1, Integer::sum);
        }
        System.out.println("[REAL] warning codes: " + codes);
        var messages = new java.util.TreeMap<String, Integer>();
        for (int page = 0; page < 10; page++) {
            String pageBody = getJson("/api/gedcom/imports/" + uuid(imp, "$.id") + "/warnings?size=500&page=" + page);
            for (Object m : jsonList(pageBody, "$.content[*].message")) {
                messages.merge(m.toString().replaceAll("@[A-Za-z0-9_]+@", "@x@").replaceAll("„[^“]{20,}“", "„…“"), 1, Integer::sum);
            }
        }
        messages.entrySet().stream().sorted((a, b) -> b.getValue() - a.getValue()).limit(12)
                .forEach(e -> System.out.println("[REAL] WARN x" + e.getValue() + ": " + e.getKey()));
        for (Object m : jsonList(getJson("/api/gedcom/imports/" + uuid(imp, "$.id") + "/warnings?severity=ERROR&size=20"), "$.content[*].message")) {
            System.out.println("[REAL] ERROR: " + m);
        }

        confirmImport(uuid(imp, "$.id"), false, HttpStatus.OK);
        long t2 = System.nanoTime();
        System.out.println("[REAL] Bestaetigung (Import in DB): " + (t2 - t1) / 1_000_000 + " ms");
        assertThat(json(getJson("/api/persons?treeId=" + tree + "&size=1"), "$.totalElements")).isEqualTo(json(imp, "$.counts.persons"));

        String mediaDir = System.getProperty("vornfahren.realMedia");
        if (mediaDir != null && !mediaDir.isBlank()) {
            long m0 = System.nanoTime();
            String r = postJson("/api/media/link-folder", "{\"treeId\":\"" + tree + "\",\"folder\":\"" + mediaDir.replace("\\", "\\\\") + "\"}", HttpStatus.OK);
            System.out.println("[REAL] Medien zugeordnet: ohne Datei=" + json(r, "$.withoutFile") + " zugeordnet=" + json(r, "$.linked") + " nicht gefunden=" + json(r, "$.notFound") + " Typ nicht unterstuetzt=" + json(r, "$.unsupportedType") + " mehrdeutig=" + json(r, "$.ambiguousNames") + " in " + (System.nanoTime() - m0) / 1_000_000 + " ms");
            String page = getJson("/api/persons?treeId=" + tree + "&size=200");
            int withDocs = 0;
            int docs = 0;
            int docsWithFile = 0;
            for (Object id : jsonList(page, "$.content[*].id")) {
                String d = getJson("/api/persons/" + id);
                java.util.List<Object> cit = jsonList(d, "$.citations[*].media[*].hasFile");
                docs += cit.size();
                docsWithFile += (int) cit.stream().filter(Boolean.TRUE::equals).count();
                if (!cit.isEmpty()) {
                    withDocs++;
                }
            }
            System.out.println("[REAL] erste 200 Personen: " + withDocs + " mit Dokumenten an Quellenangaben, " + docs + " Dokumente, davon " + docsWithFile + " mit Datei");
        }

        byte[] gen1 = exportGedcom(tree);
        long t3 = System.nanoTime();
        System.out.println("[REAL] Export: " + (t3 - t2) / 1_000_000 + " ms, " + gen1.length + " Bytes (Original " + bytes.length + ")");

        UUID tree2 = newTree("Echte Datei 2");
        String imp2 = uploadGedcom(tree2, "gen1.ged", gen1);
        System.out.println("[REAL] 2. Generation: persons=" + json(imp2, "$.counts.persons") + " families=" + json(imp2, "$.counts.families")
                + " errors=" + json(imp2, "$.warningCounts.error"));
        confirmImport(uuid(imp2, "$.id"), false, HttpStatus.OK);
        byte[] gen2 = exportGedcom(tree2);
        String a = strip(gen1);
        String b = strip(gen2);
        if (!a.equals(b)) {
            String[] la = a.split("\r\n");
            String[] lb = b.split("\r\n");
            for (int i = 0; i < Math.min(la.length, lb.length); i++) {
                if (!la[i].equals(lb[i])) {
                    System.out.println("[REAL] Erste Abweichung in Zeile " + i + ": '" + la[i] + "' <> '" + lb[i] + "'");
                    break;
                }
            }
        }
        assertThat(b).isEqualTo(a);
        assertThat(json(imp2, "$.counts.persons")).isEqualTo(json(imp, "$.counts.persons"));
        assertThat(json(imp2, "$.counts.families")).isEqualTo(json(imp, "$.counts.families"));
        System.out.println("[REAL] Roundtrip stabil. Gesamtdauer " + (System.nanoTime() - t0) / 1_000_000 + " ms");
    }

    private static String strip(byte[] export) {
        String text = new String(export, StandardCharsets.UTF_8);
        return text.substring(text.indexOf("\r\n0 @", 0) + 2);
    }
}
