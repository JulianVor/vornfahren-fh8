package de.vornfahren.place;

/** Aufzaehlungen der historischen Ortsverwaltung. */
public final class PlaceEnums {
    private PlaceEnums() {
    }

    /** Herkunft eines Datensatzes - wichtig, um Importiertes von Belegtem zu unterscheiden. */
    public enum Origin { MANUAL, GOV, GEDCOM_IMPORT, SAMPLE }

    /** Verlaesslichkeit einer Angabe. UNVERIFIED = z. B. aus GEDCOM-Text uebernommen, nicht geprueft. */
    public enum Confidence { CERTAIN, PROBABLE, DISPUTED, UNVERIFIED }

    /**
     * DATED: der Zeitraum ist als Angabe gemeint (leere Grenzen = offen).
     * UNDATED: es ist keine Zeitangabe bekannt - die Angabe gilt nicht als historisch belegt.
     */
    public enum Validity { DATED, UNDATED }

    public enum AffiliationKind {
        ADMINISTRATIVE("Verwaltungszugehörigkeit"),
        POLITICAL("Politische Zugehörigkeit"),
        ECCLESIASTICAL("Kirchliche Zugehörigkeit"),
        JUDICIAL("Gerichtszugehörigkeit");

        private final String label;

        AffiliationKind(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    public enum PlaceNameType { OFFICIAL, HISTORIC, ALTERNATIVE, COLLOQUIAL }

    public enum HistoryEventType {
        FIRST_MENTION("Ersterwähnung"),
        FOUNDED("Gründung"),
        RENAMED("Umbenennung"),
        INCORPORATED("Eingemeindung"),
        MERGED("Zusammenschluss"),
        SPLIT("Teilung"),
        TRANSFERRED("Gebietsübergang"),
        DISSOLVED("Auflösung"),
        OTHER("Sonstiges");

        private final String label;

        HistoryEventType(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    public enum SourceTarget { PLACE, NAME, AFFILIATION, HISTORY }
}
