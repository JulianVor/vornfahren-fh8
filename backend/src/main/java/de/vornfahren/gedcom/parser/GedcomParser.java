package de.vornfahren.gedcom.parser;

import java.io.IOException;
import java.nio.file.Path;

/**
 * Schnittstelle zum GEDCOM-Parser. Die Anwendung haengt nur von dieser Schnittstelle ab, damit der Parser
 * (derzeit eine eigene, speicherschonende Streaming-Implementierung fuer GEDCOM 5.5.1) ausgetauscht oder um
 * GEDCOM 7.0 erweitert werden kann.
 */
public interface GedcomParser {

    /** Liest nur Kopfzeile und Zeichensatz (schnell, ohne die ganze Datei zu parsen). */
    GedcomHeaderInfo inspect(Path file) throws IOException;

    /**
     * Parst die Datei als Strom von Datensaetzen der Ebene 0 (HEAD, INDI, FAM, ...). Der Handler erhaelt
     * jeden Datensatz sofort; es wird nie die ganze Datei im Speicher gehalten.
     */
    void parse(Path file, Handler handler) throws IOException;

    interface Handler {
        void onRecord(GedcomNode record);

        default void onWarning(ParseWarning warning) {
        }
    }

    record ParseWarning(String code, String message, int lineNo) {
    }

    /** Ergebnis von {@link #inspect(Path)}. */
    record GedcomHeaderInfo(String charsetName, String declaredCharset, String version, String form, String sourceSystem,
                            boolean hasHead) {
    }
}
