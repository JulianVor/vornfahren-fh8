package de.vornfahren.gedcom.parser;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.Normalizer;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Zeichensatzerkennung (BOM, HEAD.CHAR, UTF-8-Probe) und ANSEL-Dekodierung (Best-Effort). */
final class CharsetSupport {

    /** Ergebnis: Java-Charset oder ANSEL (dann Latin-1-Bytes + AnselDecoder). */
    record Detected(String name, Charset charset, boolean ansel, boolean bom, String declared) {
    }

    private static final Pattern CHAR_LINE = Pattern.compile("(?m)^\\s*1\\s+CHAR\\s+([^\\r\\n]+)");

    private CharsetSupport() {
    }

    static Detected detect(Path file) throws IOException {
        byte[] head;
        try (InputStream in = Files.newInputStream(file)) {
            head = in.readNBytes(64 * 1024);
        }
        if (head.length >= 3 && (head[0] & 0xFF) == 0xEF && (head[1] & 0xFF) == 0xBB && (head[2] & 0xFF) == 0xBF) {
            return new Detected("UTF-8", StandardCharsets.UTF_8, false, true, declared(head, StandardCharsets.UTF_8));
        }
        if (head.length >= 2 && (head[0] & 0xFF) == 0xFF && (head[1] & 0xFF) == 0xFE) {
            return new Detected("UTF-16LE", StandardCharsets.UTF_16LE, false, true, declared(head, StandardCharsets.UTF_16LE));
        }
        if (head.length >= 2 && (head[0] & 0xFF) == 0xFE && (head[1] & 0xFF) == 0xFF) {
            return new Detected("UTF-16BE", StandardCharsets.UTF_16BE, false, true, declared(head, StandardCharsets.UTF_16BE));
        }
        if (head.length >= 2 && head[0] == 0 && head[1] != 0) {
            return new Detected("UTF-16BE", StandardCharsets.UTF_16BE, false, false, declared(head, StandardCharsets.UTF_16BE));
        }
        if (head.length >= 2 && head[0] != 0 && head[1] == 0) {
            return new Detected("UTF-16LE", StandardCharsets.UTF_16LE, false, false, declared(head, StandardCharsets.UTF_16LE));
        }
        String declared = declared(head, StandardCharsets.ISO_8859_1);
        String d = declared == null ? "" : declared.strip().toUpperCase();
        switch (d) {
            case "UTF-8", "UTF8" -> {
                return new Detected("UTF-8", StandardCharsets.UTF_8, false, false, declared);
            }
            case "ANSEL" -> {
                // Viele Programme schreiben "ANSEL", liefern aber UTF-8: Probe, sonst echtes ANSEL.
                return looksLikeUtf8(file)
                        ? new Detected("UTF-8", StandardCharsets.UTF_8, false, false, declared)
                        : new Detected("ANSEL", StandardCharsets.ISO_8859_1, true, false, declared);
            }
            case "ANSI", "WINDOWS-1252", "CP1252", "WINDOWS", "IBM WINDOWS" -> {
                return new Detected("windows-1252", Charset.forName("windows-1252"), false, false, declared);
            }
            case "IBMPC", "IBM", "CP850", "MSDOS" -> {
                return new Detected("IBM850", Charset.forName("IBM850"), false, false, declared);
            }
            case "UNICODE" -> {
                return new Detected("UTF-16LE", StandardCharsets.UTF_16LE, false, false, declared);
            }
            default -> {
                // ASCII oder unbekannt: UTF-8 wenn gueltig, sonst windows-1252
                return looksLikeUtf8(file)
                        ? new Detected("UTF-8", StandardCharsets.UTF_8, false, false, declared)
                        : new Detected("windows-1252", Charset.forName("windows-1252"), false, false, declared);
            }
        }
    }

    private static String declared(byte[] head, Charset cs) {
        String text = new String(head, cs);
        Matcher m = CHAR_LINE.matcher(text);
        return m.find() ? m.group(1).strip() : null;
    }

    private static boolean looksLikeUtf8(Path file) throws IOException {
        try (InputStream in = Files.newInputStream(file)) {
            byte[] sample = in.readNBytes(1024 * 1024);
            int len = sample.length;
            // eine am Ende abgeschnittene Mehrbytefolge nicht als Fehler werten
            while (len > 0 && (sample[len - 1] & 0xC0) == 0x80) {
                len--;
            }
            if (len > 0 && (sample[len - 1] & 0x80) != 0) {
                len--;
            }
            try {
                StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                        .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(sample, 0, len));
                return true;
            } catch (CharacterCodingException e) {
                return false;
            }
        }
    }

    // ------------------------------------------------------------------ ANSEL

    private static final Map<Integer, Character> ANSEL_SPECIAL = Map.ofEntries(
            Map.entry(0xA1, 'Ł'), Map.entry(0xA2, 'Ø'), Map.entry(0xA3, 'Đ'), Map.entry(0xA4, 'Þ'), Map.entry(0xA5, 'Æ'),
            Map.entry(0xA6, 'Œ'), Map.entry(0xA7, 'ʹ'), Map.entry(0xA8, '·'), Map.entry(0xA9, '♭'), Map.entry(0xAA, '®'),
            Map.entry(0xAB, '±'), Map.entry(0xAC, 'Ơ'), Map.entry(0xAD, 'Ư'), Map.entry(0xAE, 'ʼ'), Map.entry(0xB0, 'ʻ'),
            Map.entry(0xB1, 'ł'), Map.entry(0xB2, 'ø'), Map.entry(0xB3, 'đ'), Map.entry(0xB4, 'þ'), Map.entry(0xB5, 'æ'),
            Map.entry(0xB6, 'œ'), Map.entry(0xB7, 'ʺ'), Map.entry(0xB8, 'ı'), Map.entry(0xB9, '£'), Map.entry(0xBA, 'ð'),
            Map.entry(0xBC, 'ơ'), Map.entry(0xBD, 'ư'), Map.entry(0xC0, '°'), Map.entry(0xC1, 'ℓ'), Map.entry(0xC2, '℗'),
            Map.entry(0xC3, '©'), Map.entry(0xC4, '♯'), Map.entry(0xC5, '¿'), Map.entry(0xC6, '¡'), Map.entry(0xCF, 'ß'));

    private static final Map<Integer, Character> ANSEL_COMBINING = Map.ofEntries(
            Map.entry(0xE0, '̉'), Map.entry(0xE1, '̀'), Map.entry(0xE2, '́'), Map.entry(0xE3, '̂'),
            Map.entry(0xE4, '̃'), Map.entry(0xE5, '̄'), Map.entry(0xE6, '̆'), Map.entry(0xE7, '̇'),
            Map.entry(0xE8, '̈'), Map.entry(0xE9, '̌'), Map.entry(0xEA, '̊'), Map.entry(0xEB, '︠'),
            Map.entry(0xEC, '︡'), Map.entry(0xED, '̕'), Map.entry(0xEE, '̋'), Map.entry(0xEF, '̐'),
            Map.entry(0xF0, '̧'), Map.entry(0xF1, '̨'), Map.entry(0xF2, '̣'), Map.entry(0xF3, '̤'),
            Map.entry(0xF4, '̥'), Map.entry(0xF5, '̳'), Map.entry(0xF6, '̲'), Map.entry(0xF7, '̦'),
            Map.entry(0xF8, '̜'), Map.entry(0xF9, '̮'), Map.entry(0xFA, '︢'), Map.entry(0xFB, '︣'),
            Map.entry(0xFE, '̓'));

    /**
     * Wandelt eine als ISO-8859-1 gelesene ANSEL-Zeile in Unicode um. In ANSEL steht das Kombinationszeichen
     * VOR dem Basiszeichen; Unicode verlangt es dahinter. Ergebnis wird NFC-normalisiert.
     */
    static String decodeAnsel(String latin1) {
        StringBuilder out = new StringBuilder(latin1.length());
        StringBuilder pending = new StringBuilder();
        for (int i = 0; i < latin1.length(); i++) {
            int c = latin1.charAt(i) & 0xFF;
            if (c < 0x80) {
                out.append((char) c).append(pending);
                pending.setLength(0);
            } else if (ANSEL_COMBINING.containsKey(c)) {
                pending.append(ANSEL_COMBINING.get(c));
            } else if (ANSEL_SPECIAL.containsKey(c)) {
                out.append(ANSEL_SPECIAL.get(c)).append(pending);
                pending.setLength(0);
            } else {
                out.append((char) c).append(pending);
                pending.setLength(0);
            }
        }
        out.append(pending);
        return Normalizer.normalize(out, Normalizer.Form.NFC);
    }
}
