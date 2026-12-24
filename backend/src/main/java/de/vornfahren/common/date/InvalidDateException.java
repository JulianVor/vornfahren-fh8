package de.vornfahren.common.date;

/** Datumsangabe wurde erkannt, enthaelt aber ungueltige Werte (z. B. 31.02.1854). */
public class InvalidDateException extends RuntimeException {
    public InvalidDateException(String message) {
        super(message);
    }
}
