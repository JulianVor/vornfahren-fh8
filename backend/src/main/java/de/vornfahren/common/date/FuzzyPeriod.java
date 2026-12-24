package de.vornfahren.common.date;

import jakarta.persistence.Embeddable;
import java.time.LocalDate;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * Unscharfer Gueltigkeitszeitraum. Beginn und Ende sind jeweils ein Intervall [earliest, latest],
 * damit "1866" oder "um 1800" keine exakte Kalendergrenze vortaeuschen. Ein leerer Text bedeutet
 * "offen" (unbegrenzt). Der Originaltext bleibt erhalten.
 */
@Embeddable
@Getter
@NoArgsConstructor
public class FuzzyPeriod {

    private String startText;
    private LocalDate startEarliest;
    private LocalDate startLatest;
    private String endText;
    private LocalDate endEarliest;
    private LocalDate endLatest;

    public static FuzzyPeriod of(String start, String end) {
        FuzzyPeriod p = new FuzzyPeriod();
        p.applyStart(start);
        p.applyEnd(end);
        return p;
    }

    public void applyStart(String text) {
        GenealogicalDate d = parseStrict(text, "Beginn");
        startText = d == null ? null : d.original();
        startEarliest = d == null ? null : d.earliest();
        startLatest = d == null ? null : d.latest();
    }

    public void applyEnd(String text) {
        GenealogicalDate d = parseStrict(text, "Ende");
        endText = d == null ? null : d.original();
        endEarliest = d == null ? null : d.earliest();
        endLatest = d == null ? null : d.latest();
    }

    private static GenealogicalDate parseStrict(String text, String what) {
        GenealogicalDate d = GenealogicalDate.parse(text);
        if (d != null && !d.parsed()) {
            throw new InvalidDateException(what + " des Zeitraums nicht verständlich: „" + text
                    + "“. Bitte z. B. „1814“ oder „1937-04-01“ verwenden.");
        }
        if (d != null && d.earliest() == null && d.latest() == null) {
            throw new InvalidDateException(what + " des Zeitraums kann nicht in ein Datum umgerechnet werden: „" + text + "“.");
        }
        return d;
    }

    /** Gilt der Zeitraum fuer ein Anfragedatum, das selbst ein Intervall [qe, ql] sein kann? */
    public PeriodStatus statusAt(LocalDate qe, LocalDate ql) {
        boolean startCertain = startText == null || (startLatest != null && !startLatest.isAfter(qe));
        boolean startPossible = startText == null || startEarliest == null || !startEarliest.isAfter(ql);
        boolean endCertain = endText == null || (endEarliest != null && !ql.isAfter(endEarliest));
        boolean endPossible = endText == null || endLatest == null || !qe.isAfter(endLatest);
        if (startCertain && endCertain) {
            return PeriodStatus.CERTAIN;
        }
        if (startPossible && endPossible) {
            return PeriodStatus.POSSIBLE;
        }
        return PeriodStatus.NONE;
    }

    public boolean isOpenEnded() {
        return endText == null;
    }
}
