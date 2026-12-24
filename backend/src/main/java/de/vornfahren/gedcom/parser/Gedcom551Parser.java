package de.vornfahren.gedcom.parser;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.CodingErrorAction;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/**
 * Eigener, speicherschonender GEDCOM-Parser (5.5.1; strukturell auch fuer 7.0 lesbar).
 *
 * <p>Warum keine Bibliothek (z. B. gedcom4j)? gedcom4j liegt auf Maven Central zuletzt 2016 (Version 4.0.1),
 * ist auf Java 8 ausgelegt, unterstuetzt kein GEDCOM 7 und liest die ganze Datei in ein Objektmodell im
 * Speicher. Die Anforderungen dieses Projekts (Streaming, Erhalt unbekannter Tags, Originaltexte, Warnungen mit
 * Zeilennummern) lassen sich mit dem sehr einfachen zeilenbasierten GEDCOM-Format direkt erfuellen.
 * Die Anwendung kennt nur {@link GedcomParser}; ein anderer Parser laesst sich dahinter austauschen.
 *
 * <p>Verhalten: CONC/CONT werden in den Elternwert eingearbeitet; Zeilen ohne Ebene werden als Fortsetzung
 * des vorigen Werts behandelt (Warnung); fehlerhafte Ebenen werden gemeldet; @@ wird zu @.
 */
@Component
public class Gedcom551Parser implements GedcomParser {

    private static final Pattern LINE = Pattern.compile("^\\s*(\\d{1,2})\\s+(?:@([^@\\s]+)@\\s+)?([A-Za-z0-9_]+)(?: (.*))?$");

    @Override
    public GedcomHeaderInfo inspect(Path file) throws IOException {
        CharsetSupport.Detected cs = CharsetSupport.detect(file);
        boolean hasHead = false;
        String version = null;
        String form = null;
        String sourceName = null;
        String sourceVers = null;
        try (BufferedReader r = reader(file, cs)) {
            String line;
            int n = 0;
            String section = "";
            boolean first = true;
            while ((line = r.readLine()) != null && n++ < 400) {
                if (first) {
                    line = stripBom(line);
                    first = false;
                }
                Matcher m = LINE.matcher(cs.ansel() ? CharsetSupport.decodeAnsel(line) : line);
                if (!m.matches()) {
                    continue;
                }
                int level = Integer.parseInt(m.group(1));
                String tag = m.group(3);
                String val = m.group(4) == null ? "" : m.group(4).strip();
                if (level == 0) {
                    if ("HEAD".equals(tag)) {
                        hasHead = true;
                        section = "";
                        continue;
                    }
                    break; // Kopf zu Ende
                }
                if (level == 1) {
                    section = tag;
                    if ("SOUR".equals(tag)) {
                        sourceName = val;
                    }
                } else if (level == 2 && "GEDC".equals(section) && "VERS".equals(tag)) {
                    version = val;
                } else if (level == 2 && "GEDC".equals(section) && "FORM".equals(tag)) {
                    form = val;
                } else if (level == 2 && "SOUR".equals(section) && "NAME".equals(tag)) {
                    sourceName = val;
                } else if (level == 2 && "SOUR".equals(section) && "VERS".equals(tag)) {
                    sourceVers = val;
                }
            }
        }
        String system = sourceName == null ? null : (sourceName + (sourceVers == null ? "" : " " + sourceVers)).strip();
        return new GedcomHeaderInfo(cs.name(), cs.declared(), version, form, system, hasHead);
    }

    @Override
    public void parse(Path file, Handler handler) throws IOException {
        CharsetSupport.Detected cs = CharsetSupport.detect(file);
        GedcomNode current = null;
        List<GedcomNode> stack = new ArrayList<>();
        int lineNo = 0;
        boolean sawTrailer = false;
        try (BufferedReader r = reader(file, cs)) {
            String raw;
            while ((raw = r.readLine()) != null) {
                lineNo++;
                String line = lineNo == 1 ? stripBom(raw) : raw;
                if (cs.ansel()) {
                    line = CharsetSupport.decodeAnsel(line);
                }
                if (line.isBlank()) {
                    continue;
                }
                Matcher m = LINE.matcher(line);
                if (!m.matches()) {
                    // Zeile ohne gueltige Ebene: als Fortsetzung des letzten Werts erhalten (kein Datenverlust)
                    if (current != null && !stack.isEmpty()) {
                        GedcomNode last = stack.get(stack.size() - 1);
                        last.appendCont(unescape(line));
                        handler.onWarning(new ParseWarning("MISSING_CONT",
                                "Zeile " + lineNo + " hat keine gültige GEDCOM-Struktur und wurde als Fortsetzung des vorherigen Wertes übernommen: „"
                                        + abbreviate(line) + "“", lineNo));
                    } else {
                        handler.onWarning(new ParseWarning("INVALID_LINE",
                                "Zeile " + lineNo + " konnte nicht gelesen werden und wurde übersprungen: „" + abbreviate(line) + "“", lineNo));
                    }
                    continue;
                }
                int level = Integer.parseInt(m.group(1));
                String xref = m.group(2);
                String tag = m.group(3).toUpperCase();
                String value = m.group(4) == null ? "" : unescape(m.group(4));

                if (level == 0) {
                    if (current != null) {
                        handler.onRecord(current);
                    }
                    current = new GedcomNode(0, xref, tag, value, lineNo);
                    stack.clear();
                    stack.add(current);
                    if ("TRLR".equals(tag)) {
                        sawTrailer = true;
                    }
                    continue;
                }
                if (current == null) {
                    handler.onWarning(new ParseWarning("ORPHAN_LINE",
                            "Zeile " + lineNo + " steht vor dem ersten Datensatz und wurde übersprungen.", lineNo));
                    continue;
                }
                // passenden Elternknoten finden (Ebene level-1)
                if (level > stack.size()) {
                    handler.onWarning(new ParseWarning("INVALID_LEVEL",
                            "Zeile " + lineNo + ": Ebene " + level + " springt über die erwartete Ebene " + stack.size()
                                    + " hinaus – wird unter dem letzten Knoten eingeordnet.", lineNo));
                    level = stack.size();
                }
                while (stack.size() > level) {
                    stack.remove(stack.size() - 1);
                }
                GedcomNode parent = stack.get(stack.size() - 1);
                if ("CONC".equals(tag)) {
                    parent.appendConc(value);
                    continue;
                }
                if ("CONT".equals(tag)) {
                    parent.appendCont(value);
                    continue;
                }
                GedcomNode node = new GedcomNode(level, xref, tag, value, lineNo);
                parent.children().add(node);
                stack.add(node);
            }
        }
        if (current != null) {
            handler.onRecord(current);
        }
        if (!sawTrailer) {
            handler.onWarning(new ParseWarning("MISSING_TRLR",
                    "Die Datei endet ohne Abschlusszeile „0 TRLR“ – möglicherweise ist sie abgeschnitten.", lineNo));
        }
    }

    private static BufferedReader reader(Path file, CharsetSupport.Detected cs) throws IOException {
        var decoder = cs.charset().newDecoder().onMalformedInput(CodingErrorAction.REPLACE)
                .onUnmappableCharacter(CodingErrorAction.REPLACE);
        return new BufferedReader(new InputStreamReader(Files.newInputStream(file), decoder), 1 << 16);
    }

    private static String stripBom(String s) {
        return !s.isEmpty() && s.charAt(0) == '﻿' ? s.substring(1) : s;
    }

    /** "@@" steht fuer ein einzelnes @ (ausser in Verweisen @X@, die unveraendert bleiben). */
    private static String unescape(String value) {
        return value.startsWith("@@") ? "@" + value.substring(2).replace("@@", "@") : value.replace("@@", "@");
    }

    private static String abbreviate(String s) {
        return s.length() > 80 ? s.substring(0, 80) + "…" : s;
    }
}
