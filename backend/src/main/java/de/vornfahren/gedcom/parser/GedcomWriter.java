package de.vornfahren.gedcom.parser;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.io.Writer;

/**
 * Schreibt GEDCOM-Zeilen: Zeilenumbrueche im Wert werden zu CONT, zu lange Zeilen zu CONC, @ wird zu @@
 * (ausser bei Verweisen). Zeilenende ist CRLF.
 */
public final class GedcomWriter {

    private static final int MAX_VALUE = 200;
    private final Writer out;

    public GedcomWriter(Writer out) {
        this.out = out;
    }

    /** Zeile mit Kennung (Ebene 0): "0 @I1@ INDI". */
    public void record(String xref, String tag) {
        raw("0 " + (xref == null ? "" : "@" + xref + "@ ") + tag);
    }

    public void line(int level, String tag, String value) {
        write(level, tag, value, false);
    }

    /** Verweiszeile, z. B. "1 FAMC @F1@". */
    public void pointer(int level, String tag, String xref) {
        raw(level + " " + tag + " @" + xref + "@");
    }

    /** Schreibt einen Wert (mehrzeilig/lang) mit CONT/CONC. value == null -> Zeile ohne Wert. */
    private void write(int level, String tag, String value, boolean pointer) {
        if (value == null || value.isEmpty()) {
            raw(level + " " + tag);
            return;
        }
        String[] lines = value.split("\\R", -1);
        for (int i = 0; i < lines.length; i++) {
            String text = pointer ? lines[i] : lines[i].replace("@", "@@");
            String currentTag = i == 0 ? tag : "CONT";
            int currentLevel = i == 0 ? level : level + 1;
            writeChunked(currentLevel, currentTag, text, level + 1);
        }
    }

    private void writeChunked(int level, String tag, String text, int concLevel) {
        int pos = 0;
        boolean first = true;
        do {
            int end = Math.min(text.length(), pos + MAX_VALUE);
            if (end < text.length() && Character.isHighSurrogate(text.charAt(end - 1))) {
                end--;
            }
            String chunk = text.substring(pos, end);
            if (first) {
                raw(level + " " + tag + (chunk.isEmpty() ? "" : " " + chunk));
            } else {
                raw(concLevel + " CONC " + chunk);
            }
            first = false;
            pos = end;
        } while (pos < text.length());
    }

    /** Schreibt einen Knoten samt Unterstruktur ab einer Basisebene (fuer erhaltene Rohdaten). */
    public void node(GedcomNode n, int baseLevel) {
        String v = n.value();
        boolean isPointer = n.pointer() != null;
        if (n.xref() != null) {
            raw(baseLevel + " @" + n.xref() + "@ " + n.tag());
        } else {
            write(baseLevel, n.tag(), v, isPointer);
        }
        for (GedcomNode c : n.children()) {
            node(c, baseLevel + 1);
        }
    }

    public void raw(String line) {
        try {
            out.write(line);
            out.write("\r\n");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Rohtext-Block (bereits mit relativen Ebenen) ab Basisebene ausgeben. */
    public void rawBlock(String block, int baseLevel) {
        for (String line : block.split("\\R")) {
            if (line.isBlank()) {
                continue;
            }
            int sp = line.indexOf(' ');
            int rel = Integer.parseInt(sp < 0 ? line : line.substring(0, sp));
            raw((rel + baseLevel) + (sp < 0 ? "" : line.substring(sp)));
        }
    }

    /** Serialisiert einen Knoten als Rohtext mit relativen Ebenen ab 0 (zum Speichern unbekannter Tags). */
    public static String serialize(GedcomNode n) {
        java.io.StringWriter sw = new java.io.StringWriter();
        new GedcomWriter(sw).node(n, 0);
        return sw.toString();
    }
}
