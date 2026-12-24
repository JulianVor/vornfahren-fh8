package de.vornfahren.gedcom;

import de.vornfahren.event.EventType;
import de.vornfahren.family.ChildRelation;
import de.vornfahren.person.NameType;
import de.vornfahren.person.Sex;
import java.util.List;

/** Zwischenmodell: aus GEDCOM-Knoten gelesene Daten, unabhaengig von der Datenbank. */
public final class GedcomModel {
    private GedcomModel() {
    }

    /** Nicht abgebildete Struktur: parentPath "" (direkt am Eigentuemer) oder z. B. "PLAC". */
    public record Raw(String parentPath, String text) {
    }

    public record Citation(String sourceXref, String inlineTitle, String page, Short quality, String dataText,
                           String note, List<String> mediaXrefs, List<Raw> raw) {
    }

    public record Name(NameType type, String given, String surname, String prefix, String suffix, String nickname,
                       String original, String note, List<Citation> citations, List<Raw> raw) {
    }

    public record Coordinates(Double lat, Double lon) {
    }

    public record Event(EventType type, String customType, String dateText, String placeText, Coordinates coordinates,
                        String description, String note, List<Citation> citations, List<String> mediaXrefs, List<Raw> raw) {
    }

    /** Verweis einer Person auf eine Familie, in der sie Kind ist (PEDI). */
    public record ChildLink(String familyXref, ChildRelation relation) {
    }

    public record Person(String xref, int lineNo, Sex sex, List<Name> names, List<Event> events, String notes,
                         List<Citation> citations, List<ChildLink> famc, List<String> fams, List<String> mediaXrefs,
                         List<Raw> raw) {
    }

    public record Family(String xref, int lineNo, String husband, String wife, List<String> children, List<Event> events,
                         String notes, List<Citation> citations, List<String> mediaXrefs, List<Raw> raw) {
    }

    public record Source(String xref, int lineNo, String title, String author, String publication, String repository,
                         String url, String notes, List<Raw> raw) {
    }

    public record Media(String xref, int lineNo, String fileRef, String form, String title, String notes, List<Raw> raw) {
    }
}
