package de.vornfahren.fh;

import de.vornfahren.common.web.BusinessRuleException;
import de.vornfahren.common.web.ForbiddenException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;

/** Gemeinsames der Aufrufe, die das Family-Historian-Plugin macht. */
abstract class PluginEndpoints {

    /**
     * Die Meldung zusaetzlich im Kopf, nur aus ASCII-Zeichen: So kommen Umlaute in Family Historian richtig an,
     * gleichgueltig wie dort Antworttexte umgewandelt werden.
     */
    @ExceptionHandler({BusinessRuleException.class, ForbiddenException.class})
    public ResponseEntity<ProblemDetail> refused(RuntimeException e) {
        boolean forbidden = e instanceof ForbiddenException;
        HttpStatus status = forbidden ? HttpStatus.FORBIDDEN : HttpStatus.UNPROCESSABLE_ENTITY;
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, e.getMessage());
        problem.setTitle(forbidden ? "Nicht erlaubt" : "Regel verletzt");
        return ResponseEntity.status(status).header("X-Vornfahren-Message", ascii(e.getMessage())).body(problem);
    }

    /** Prozent-Kodierung: nur ASCII, auch Leerzeichen als %20. */
    static String ascii(String text) {
        return URLEncoder.encode(text, StandardCharsets.UTF_8).replace("+", "%20");
    }
}
