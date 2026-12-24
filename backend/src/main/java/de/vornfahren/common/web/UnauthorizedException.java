package de.vornfahren.common.web;

/** Nicht oder falsch angemeldet (HTTP 401). */
public class UnauthorizedException extends RuntimeException {
    public UnauthorizedException(String message) {
        super(message);
    }
}
