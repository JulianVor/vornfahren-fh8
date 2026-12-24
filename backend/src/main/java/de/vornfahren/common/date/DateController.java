package de.vornfahren.common.date;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.time.LocalDate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Live-Pruefung von Datumsangaben fuer die Eingabemasken (ohne Speichern). */
@RestController
@RequestMapping("/api/dates")
@Tag(name = "Datum")
public class DateController {

    /**
     * status: EMPTY (leer), OK (verstanden), PHRASE (wird als Text gespeichert), INVALID (ungueltige Werte).
     */
    public record DateCheck(String status, String message, String original, DateQualifier qualifier, String gedcom,
                            LocalDate earliest, LocalDate latest) {
    }

    @GetMapping("/parse")
    @Operation(summary = "Datumsangabe prüfen (z. B. 12.03.1854, um 1854, vor 1854, nach 1854, zwischen 1850 und 1860)")
    public DateCheck parse(@RequestParam(defaultValue = "") String text) {
        try {
            GenealogicalDate d = GenealogicalDate.parse(text);
            if (d == null) {
                return new DateCheck("EMPTY", null, null, null, null, null, null);
            }
            if (!d.parsed()) {
                return new DateCheck("PHRASE", "Datum nicht erkannt – es wird als Text gespeichert und nicht für Sortierung und Suche verwendet.",
                        d.original(), d.qualifier(), d.toGedcom(), null, null);
            }
            return new DateCheck("OK", null, d.original(), d.qualifier(), d.toGedcom(), d.earliest(), d.latest());
        } catch (InvalidDateException e) {
            return new DateCheck("INVALID", e.getMessage(), text, null, null, null, null);
        }
    }
}
