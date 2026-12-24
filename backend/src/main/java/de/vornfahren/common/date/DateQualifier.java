package de.vornfahren.common.date;

/** Art der Datumsangabe (Genauigkeit/Unsicherheit). */
public enum DateQualifier {
    EXACT,
    ABOUT,
    CALCULATED,
    ESTIMATED,
    BEFORE,
    AFTER,
    BETWEEN,
    FROM,
    TO,
    FROM_TO,
    /** Text, der nicht als Datum verstanden wurde; bleibt als Originaltext erhalten. */
    PHRASE
}
