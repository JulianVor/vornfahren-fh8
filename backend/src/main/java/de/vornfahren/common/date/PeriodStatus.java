package de.vornfahren.common.date;

/** Ergebnis der Pruefung, ob ein Zeitraum zu einem Zeitpunkt (oder Zeitraum) gilt. */
public enum PeriodStatus {
    /** Sicher gueltig (auch bei der Unschaerfe der Zeitraumsgrenzen). */
    CERTAIN,
    /** Moeglicherweise gueltig (Zeitraumgrenzen unscharf, Datum liegt im Unsicherheitsbereich). */
    POSSIBLE,
    NONE
}
