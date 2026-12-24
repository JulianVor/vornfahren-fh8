package de.vornfahren.gedcom.parser;

import java.util.ArrayList;
import java.util.List;

/**
 * Ein GEDCOM-Knoten (Zeile samt Unterstruktur). CONC/CONT-Zeilen sind bereits in den Wert des
 * Elternknotens eingearbeitet. {@code consumed} markiert Knoten, die vom Mapper ausgewertet wurden -
 * alles Uebrige wird als Rohtext erhalten (keine stillschweigenden Datenverluste).
 */
public final class GedcomNode {

    private final int level;
    private final String xref;
    private final String tag;
    private final int lineNo;
    private StringBuilder value = new StringBuilder();
    private final List<GedcomNode> children = new ArrayList<>();
    private boolean consumed;

    public GedcomNode(int level, String xref, String tag, String value, int lineNo) {
        this.level = level;
        this.xref = xref;
        this.tag = tag;
        this.lineNo = lineNo;
        if (value != null) {
            this.value.append(value);
        }
    }

    public int level() {
        return level;
    }

    /** Kennung wie "I12" (ohne @) oder null. */
    public String xref() {
        return xref;
    }

    public String tag() {
        return tag;
    }

    public int lineNo() {
        return lineNo;
    }

    public String value() {
        return value.toString();
    }

    /** Wert oder null, wenn leer. */
    public String valueOrNull() {
        return value.isEmpty() ? null : value.toString();
    }

    public List<GedcomNode> children() {
        return children;
    }

    void appendConc(String text) {
        value.append(text);
    }

    void appendCont(String text) {
        value.append('\n').append(text);
    }

    public boolean consumed() {
        return consumed;
    }

    /** Markiert diesen Knoten als verarbeitet und gibt ihn zurueck. */
    public GedcomNode consume() {
        consumed = true;
        return this;
    }

    public GedcomNode first(String tagName) {
        for (GedcomNode c : children) {
            if (c.tag.equals(tagName)) {
                return c;
            }
        }
        return null;
    }

    /** Erstes Kind mit dem Tag, als verarbeitet markiert (oder null). */
    public GedcomNode take(String tagName) {
        GedcomNode c = first(tagName);
        return c == null ? null : c.consume();
    }

    /** Wert des ersten Kindes mit dem Tag (als verarbeitet markiert) oder null. */
    public String takeValue(String tagName) {
        GedcomNode c = take(tagName);
        return c == null ? null : c.valueOrNull();
    }

    public List<GedcomNode> takeAll(String tagName) {
        List<GedcomNode> out = new ArrayList<>();
        for (GedcomNode c : children) {
            if (c.tag.equals(tagName)) {
                out.add(c.consume());
            }
        }
        return out;
    }

    /** Ist der Wert ein Verweis @X@? Dann die Kennung ohne @, sonst null. */
    public String pointer() {
        String v = value.toString().strip();
        if (v.length() > 2 && v.startsWith("@") && v.endsWith("@") && !v.startsWith("@@")) {
            return v.substring(1, v.length() - 1);
        }
        return null;
    }

    @Override
    public String toString() {
        return level + " " + (xref != null ? "@" + xref + "@ " : "") + tag + " " + value;
    }
}
