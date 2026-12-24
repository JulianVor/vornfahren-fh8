package de.vornfahren.common.web;

/** Fachlicher Fehler mit verstaendlicher deutscher Meldung (HTTP 422). */
public class BusinessRuleException extends RuntimeException {
    public BusinessRuleException(String message) {
        super(message);
    }
}
