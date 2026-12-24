package de.vornfahren.common.web;

/** Zu viele Fehlversuche beim Anmelden (HTTP 429). */
public class TooManyAttemptsException extends RuntimeException {
    public TooManyAttemptsException(String message) {
        super(message);
    }
}
