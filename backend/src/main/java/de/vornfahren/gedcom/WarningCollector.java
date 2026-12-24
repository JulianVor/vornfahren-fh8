package de.vornfahren.gedcom;

import de.vornfahren.gedcom.ImportWarning.Severity;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Sammelt Import-Meldungen (begrenzt, mit Zaehlung unterdrueckter Meldungen). */
public final class WarningCollector {

    private final UUID importId;
    private final int max;
    private final List<ImportWarning> warnings = new ArrayList<>();
    private int suppressed;
    private int total;

    public WarningCollector(UUID importId, int max) {
        this.importId = importId;
        this.max = max;
    }

    public void add(Severity severity, String code, String message, Integer lineNo, String xref) {
        total++;
        if (warnings.size() < max) {
            warnings.add(new ImportWarning(importId, severity, code, message, lineNo, xref, warnings.size()));
        } else {
            suppressed++;
        }
    }

    public void info(String code, String message, Integer lineNo, String xref) {
        add(Severity.INFO, code, message, lineNo, xref);
    }

    public void warn(String code, String message, Integer lineNo, String xref) {
        add(Severity.WARNING, code, message, lineNo, xref);
    }

    public void error(String code, String message, Integer lineNo, String xref) {
        add(Severity.ERROR, code, message, lineNo, xref);
    }

    /** Liste inklusive Hinweis auf unterdrueckte Meldungen. */
    public List<ImportWarning> toList() {
        List<ImportWarning> out = new ArrayList<>(warnings);
        if (suppressed > 0) {
            out.add(new ImportWarning(importId, Severity.INFO, "MORE_WARNINGS",
                    suppressed + " weitere Meldungen wurden nicht einzeln gespeichert (insgesamt " + total + ").", null, null,
                    out.size()));
        }
        return out;
    }

    public int total() {
        return total;
    }

    public boolean hasErrors() {
        return warnings.stream().anyMatch(w -> w.getSeverity() == Severity.ERROR);
    }
}
