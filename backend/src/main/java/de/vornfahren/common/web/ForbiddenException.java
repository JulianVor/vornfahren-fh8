package de.vornfahren.common.web;

/** Angemeldet, aber fuer diese Aktion nicht berechtigt (HTTP 403). */
public class ForbiddenException extends RuntimeException {
    public ForbiddenException(String message) {
        super(message);
    }
}
