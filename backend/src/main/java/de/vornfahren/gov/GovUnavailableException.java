package de.vornfahren.gov;

/** GOV ist deaktiviert oder nicht erreichbar. Die Anwendung arbeitet dann mit lokalen Daten weiter. */
public class GovUnavailableException extends RuntimeException {
    public GovUnavailableException(String message) {
        super(message);
    }

    public GovUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
