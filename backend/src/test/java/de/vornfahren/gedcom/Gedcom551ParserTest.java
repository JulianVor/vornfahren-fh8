package de.vornfahren.gedcom;

import static org.assertj.core.api.Assertions.assertThat;

import de.vornfahren.gedcom.parser.Gedcom551Parser;
import de.vornfahren.gedcom.parser.GedcomNode;
import de.vornfahren.gedcom.parser.GedcomParser;
import de.vornfahren.gedcom.parser.GedcomWriter;
import java.io.IOException;
import java.io.StringWriter;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class Gedcom551ParserTest {

    private final Gedcom551Parser parser = new Gedcom551Parser();

    @TempDir
    Path dir;

    private record Parsed(List<GedcomNode> records, List<GedcomParser.ParseWarning> warnings) {
    }

    private Parsed parse(byte[] content) throws IOException {
        Path f = dir.resolve("t.ged");
        Files.write(f, content);
        List<GedcomNode> records = new ArrayList<>();
        List<GedcomParser.ParseWarning> warnings = new ArrayList<>();
        parser.parse(f, new GedcomParser.Handler() {
            @Override
            public void onRecord(GedcomNode record) {
                records.add(record);
            }

            @Override
            public void onWarning(GedcomParser.ParseWarning w) {
                warnings.add(w);
            }
        });
        return new Parsed(records, warnings);
    }

    private static byte[] utf8(String s) {
        return s.getBytes(StandardCharsets.UTF_8);
    }

    @Test
    void parsesRecordsHierarchyAndContinuations() throws IOException {
        var p = parse(utf8("""
                0 HEAD
                1 CHAR UTF-8
                0 @I1@ INDI
                1 NAME Anna /Test/
                1 NOTE Erste Zeile
                2 CONT zweite Zeile
                2 CONC  und weiter
                1 BIRT
                2 DATE 1 JAN 1900
                0 TRLR
                """));
        assertThat(p.warnings()).isEmpty();
        assertThat(p.records()).extracting(GedcomNode::tag).containsExactly("HEAD", "INDI", "TRLR");
        GedcomNode indi = p.records().get(1);
        assertThat(indi.xref()).isEqualTo("I1");
        assertThat(indi.first("NOTE").value()).isEqualTo("Erste Zeile\nzweite Zeile und weiter");
        assertThat(indi.first("BIRT").first("DATE").value()).isEqualTo("1 JAN 1900");
        assertThat(indi.first("NOTE").children()).isEmpty();   // CONC/CONT sind eingearbeitet
    }

    @Test
    void atSignEscapingIsResolvedAndWrittenBack() throws IOException {
        var p = parse(utf8("0 HEAD\n0 @I1@ INDI\n1 NOTE mail@@example.org\n0 TRLR\n"));
        assertThat(p.records().get(1).first("NOTE").value()).isEqualTo("mail@example.org");
        StringWriter sw = new StringWriter();
        new GedcomWriter(sw).node(p.records().get(1).first("NOTE"), 1);
        assertThat(sw.toString()).isEqualTo("1 NOTE mail@@example.org\r\n");
    }

    @Test
    void windows1252FileDeclaredAsAnsiIsDecoded() throws IOException {
        byte[] bytes = "0 HEAD\n1 CHAR ANSI\n0 @I1@ INDI\n1 NAME Jürgen /Müller-Lüdenscheidt/\n0 TRLR\n".getBytes(Charset.forName("windows-1252"));
        var p = parse(bytes);
        assertThat(p.records().get(1).first("NAME").value()).isEqualTo("Jürgen /Müller-Lüdenscheidt/");
        assertThat(parser.inspect(dir.resolve("t.ged")).charsetName()).isEqualTo("windows-1252");
    }

    @Test
    void utf8WithBomAndUtf16AreDetected() throws IOException {
        byte[] utf8 = ("﻿0 HEAD\n1 CHAR UTF-8\n0 @I1@ INDI\n1 NAME Zoë /Ünal/\n0 TRLR\n").getBytes(StandardCharsets.UTF_8);
        assertThat(parse(utf8).records().get(1).first("NAME").value()).isEqualTo("Zoë /Ünal/");

        byte[] u16 = ("﻿0 HEAD\r\n1 CHAR UNICODE\r\n0 @I1@ INDI\r\n1 NAME Zoë /Ünal/\r\n0 TRLR\r\n").getBytes(StandardCharsets.UTF_16LE);
        var p = parse(u16);
        assertThat(p.records().get(1).first("NAME").value()).isEqualTo("Zoë /Ünal/");
        assertThat(parser.inspect(dir.resolve("t.ged")).charsetName()).isEqualTo("UTF-16LE");
    }

    @Test
    void mislabeledAnselThatIsReallyUtf8IsReadAsUtf8() throws IOException {
        var p = parse(utf8("0 HEAD\n1 CHAR ANSEL\n0 @I1@ INDI\n1 NAME Zoë /Ünal/\n0 TRLR\n"));
        assertThat(p.records().get(1).first("NAME").value()).isEqualTo("Zoë /Ünal/");
    }

    @Test
    void realAnselCombiningCharactersAreConverted() throws IOException {
        // ANSEL: E8 = Trema (vor dem Buchstaben), A5 = Æ
        byte[] head = "0 HEAD\n1 CHAR ANSEL\n0 @I1@ INDI\n1 NAME J".getBytes(StandardCharsets.ISO_8859_1);
        byte[] tail = "rg /M".getBytes(StandardCharsets.ISO_8859_1);
        byte[] rest = "ller/\n0 TRLR\n".getBytes(StandardCharsets.ISO_8859_1);
        var out = new java.io.ByteArrayOutputStream();
        out.write(head);
        out.write(0xE8);
        out.write('u');
        out.write(tail);
        out.write(0xE8);
        out.write('u');
        out.write(rest);
        // ungueltiges UTF-8 (0xE8 'u') -> echtes ANSEL
        var p = parse(out.toByteArray());
        assertThat(p.records().get(1).first("NAME").value()).isEqualTo("Jürg /Müller/");
    }

    @Test
    void linesWithoutLevelBecomeContinuationWithWarning() throws IOException {
        var p = parse(utf8("0 HEAD\n0 @I1@ INDI\n1 NOTE Zeile eins\nZeile zwei ohne CONT\n0 TRLR\n"));
        assertThat(p.records().get(1).first("NOTE").value()).isEqualTo("Zeile eins\nZeile zwei ohne CONT");
        assertThat(p.warnings()).extracting(GedcomParser.ParseWarning::code).contains("MISSING_CONT");
    }

    @Test
    void levelJumpsAndMissingTrailerAreReported() throws IOException {
        var p = parse(utf8("0 HEAD\n0 @I1@ INDI\n1 BIRT\n3 DATE 1900\n"));
        assertThat(p.warnings()).extracting(GedcomParser.ParseWarning::code).contains("INVALID_LEVEL", "MISSING_TRLR");
        assertThat(p.records().get(1).first("BIRT").first("DATE")).isNotNull();   // trotzdem eingeordnet, nichts verloren
    }

    @Test
    void garbageBeforeFirstRecordIsReported() throws IOException {
        var p = parse(utf8("hallo welt\n0 HEAD\n0 TRLR\n"));
        assertThat(p.warnings()).extracting(GedcomParser.ParseWarning::code).contains("INVALID_LINE");
    }

    @Test
    void inspectDetectsVersionAndSourceSystem() throws IOException {
        Files.writeString(dir.resolve("t.ged"), "0 HEAD\n1 SOUR FAMILY_HISTORIAN\n2 NAME Family Historian\n2 VERS 8.0.6\n1 GEDC\n2 VERS 5.5.1\n2 FORM LINEAGE-LINKED\n1 CHAR UTF-8\n0 TRLR\n");
        var h = parser.inspect(dir.resolve("t.ged"));
        assertThat(h.hasHead()).isTrue();
        assertThat(h.version()).isEqualTo("5.5.1");
        assertThat(h.sourceSystem()).isEqualTo("Family Historian 8.0.6");
        assertThat(h.charsetName()).isEqualTo("UTF-8");
    }

    @Test
    void writerSplitsLongValuesAndMultilinesLosslessly() throws IOException {
        String longText = "x".repeat(700) + "\nzweite Zeile\n\ndritte nach Leerzeile";
        StringWriter sw = new StringWriter();
        GedcomWriter w = new GedcomWriter(sw);
        w.record("I1", "INDI");
        w.line(1, "NOTE", longText);
        w.raw("0 TRLR");
        for (String line : sw.toString().split("\r\n")) {
            assertThat(line.length()).isLessThanOrEqualTo(255);
        }
        var p = parse(sw.toString().getBytes(StandardCharsets.UTF_8));
        assertThat(p.records().get(0).first("NOTE").value()).isEqualTo(longText);
    }
}
