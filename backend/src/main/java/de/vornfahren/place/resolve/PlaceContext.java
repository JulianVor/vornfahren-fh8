package de.vornfahren.place.resolve;

import de.vornfahren.place.PlaceEnums;
import java.time.LocalDate;
import java.util.List;

/**
 * Ergebnis der datumsbezogenen Ortsaufloesung. historicalLabel ist nur gesetzt, wenn ein Zeitpunkt
 * bekannt ist; es enthaelt ausschliesslich belegte (datierte) Zugehoerigkeiten - nie Erfundenes.
 */
public record PlaceContext(
        String placeId,
        LocalDate dateEarliest,
        LocalDate dateLatest,
        String historicalName,
        String historicalNameLanguage,
        Evidence nameEvidence,
        List<Link> historicalChain,
        String historicalLabel,
        List<Link> modernChain,
        String modernName,
        String modernLabel,
        boolean hasHistoricalData,
        Certainty certainty,
        List<Conflict> conflicts,
        List<String> notes) {

    /** Belegtyp einer Angabe fuer den angefragten Zeitpunkt. */
    public enum Evidence {
        /** Sicher gueltig zum Zeitpunkt. */
        CERTAIN,
        /** Zeitpunkt liegt im Unsicherheitsbereich der Zeitraumgrenzen. */
        POSSIBLE,
        /** Es gibt nur Angaben ohne Zeitbezug. */
        UNDATED,
        /** Angabe existiert, ist fuer den Zeitpunkt aber nicht belegt (naechstliegender Wert). */
        NOT_ATTESTED
    }

    public enum Certainty { CERTAIN, POSSIBLE, UNKNOWN }

    /** Ein Glied der Zugehoerigkeitskette (uebergeordneter Ort). */
    public record Link(String placeId, String name, String language, String typeCode,
                       PlaceEnums.AffiliationKind kind, Evidence evidence, PlaceEnums.Confidence confidence) {
    }

    /** Widerspruechliche Angaben: mehrere sichere Zugehoerigkeiten derselben Art zum gleichen Zeitpunkt. */
    public record Conflict(String placeId, PlaceEnums.AffiliationKind kind, List<String> parentNames, String message) {
    }
}
