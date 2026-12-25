package de.vornfahren.common.web;

import de.vornfahren.common.date.InvalidDateException;
import de.vornfahren.gov.GovUnavailableException;
import java.util.LinkedHashMap;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

/** Einheitliche, deutschsprachige Fehlerantworten (RFC 9457 Problem Details). */
@RestControllerAdvice
public class ApiExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    @ExceptionHandler(NotFoundException.class)
    ProblemDetail notFound(NotFoundException e) {
        return problem(HttpStatus.NOT_FOUND, "Nicht gefunden", e.getMessage());
    }

    /** Unbekannte Adresse, z. B. wenn ein fremdes Programm den Port abfragt: 404 statt "Unerwarteter Fehler". */
    @ExceptionHandler(NoResourceFoundException.class)
    ProblemDetail unknownAddress(NoResourceFoundException e) {
        return problem(HttpStatus.NOT_FOUND, "Nicht gefunden", "Diese Adresse gibt es nicht.");
    }

    /** Zum Beispiel ein Schreibzugriff auf Daten, die nur Family Historian ändert. */
    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    ProblemDetail methodNotAllowed(HttpRequestMethodNotSupportedException e) {
        return problem(HttpStatus.METHOD_NOT_ALLOWED, "Nicht erlaubt", "Diese Aktion gibt es hier nicht.");
    }

    @ExceptionHandler(UnauthorizedException.class)
    ProblemDetail unauthorized(UnauthorizedException e) {
        return problem(HttpStatus.UNAUTHORIZED, "Nicht angemeldet", e.getMessage());
    }

    @ExceptionHandler(ForbiddenException.class)
    ProblemDetail forbidden(ForbiddenException e) {
        return problem(HttpStatus.FORBIDDEN, "Nicht erlaubt", e.getMessage());
    }

    @ExceptionHandler(TooManyAttemptsException.class)
    ProblemDetail tooManyAttempts(TooManyAttemptsException e) {
        return problem(HttpStatus.TOO_MANY_REQUESTS, "Bitte warten", e.getMessage());
    }

    @ExceptionHandler(InvalidDateException.class)
    ProblemDetail invalidDate(InvalidDateException e) {
        return problem(HttpStatus.BAD_REQUEST, "Ungültiges Datum", e.getMessage());
    }

    @ExceptionHandler(BusinessRuleException.class)
    ProblemDetail businessRule(BusinessRuleException e) {
        return problem(HttpStatus.UNPROCESSABLE_ENTITY, "Regel verletzt", e.getMessage());
    }

    @ExceptionHandler(IllegalArgumentException.class)
    ProblemDetail illegalArgument(IllegalArgumentException e) {
        return problem(HttpStatus.BAD_REQUEST, "Ungültige Anfrage", e.getMessage());
    }

    @ExceptionHandler(GovUnavailableException.class)
    ProblemDetail govUnavailable(GovUnavailableException e) {
        return problem(HttpStatus.SERVICE_UNAVAILABLE, "GOV nicht erreichbar",
                "Das Geschichtliche Ortsverzeichnis (GOV) ist derzeit nicht verfügbar: " + e.getMessage()
                        + " Die Anwendung arbeitet mit lokalen Daten weiter.");
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    ProblemDetail validation(MethodArgumentNotValidException e) {
        Map<String, String> errors = new LinkedHashMap<>();
        e.getBindingResult().getFieldErrors().forEach(fe -> errors.putIfAbsent(fe.getField(), fe.getDefaultMessage()));
        ProblemDetail pd = problem(HttpStatus.BAD_REQUEST, "Eingabe prüfen", "Bitte korrigieren Sie die markierten Felder.");
        pd.setProperty("fieldErrors", errors);
        return pd;
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    ProblemDetail unreadable(HttpMessageNotReadableException e) {
        return problem(HttpStatus.BAD_REQUEST, "Ungültige Anfrage",
                "Die Anfrage konnte nicht gelesen werden (ungültiges JSON oder ungültiger Wert).");
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    ProblemDetail tooLarge(MaxUploadSizeExceededException e) {
        return problem(HttpStatus.CONTENT_TOO_LARGE, "Datei zu groß", "Die hochgeladene Datei überschreitet die erlaubte Größe.");
    }

    @ExceptionHandler(org.springframework.dao.OptimisticLockingFailureException.class)
    ProblemDetail optimisticLock(org.springframework.dao.OptimisticLockingFailureException e) {
        return problem(HttpStatus.CONFLICT, "Zwischenzeitlich geändert",
                "Die Daten wurden zwischenzeitlich geändert. Bitte laden Sie die Seite neu und wiederholen Sie die Änderung.");
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    ProblemDetail integrity(DataIntegrityViolationException e) {
        log.warn("Datenintegritaet verletzt", e);
        return problem(HttpStatus.CONFLICT, "Konflikt", "Der Vorgang verletzt die Datenintegrität (z. B. noch verknüpfte Daten).");
    }

    /** Die Gegenseite hat die Verbindung getrennt, etwa beim Abbrechen im Plugin: keine Störung, niemand wartet auf Antwort. */
    @ExceptionHandler(org.apache.catalina.connector.ClientAbortException.class)
    void disconnected() {
        log.info("Die Verbindung wurde während der Anfrage getrennt");
    }

    @ExceptionHandler(Exception.class)
    ProblemDetail unexpected(Exception e) {
        log.error("Unerwarteter Fehler", e);
        return problem(HttpStatus.INTERNAL_SERVER_ERROR, "Interner Fehler", "Ein unerwarteter Fehler ist aufgetreten.");
    }

    private static ProblemDetail problem(HttpStatus status, String title, String detail) {
        ProblemDetail pd = ProblemDetail.forStatusAndDetail(status, detail);
        pd.setTitle(title);
        return pd;
    }
}
