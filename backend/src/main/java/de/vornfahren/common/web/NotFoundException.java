package de.vornfahren.common.web;

public class NotFoundException extends RuntimeException {
    public NotFoundException(String what, Object id) {
        super(what + " nicht gefunden: " + id);
    }

    public NotFoundException(String message) {
        super(message);
    }
}
