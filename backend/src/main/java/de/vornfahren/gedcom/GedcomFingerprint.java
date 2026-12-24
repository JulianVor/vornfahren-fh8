package de.vornfahren.gedcom;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.text.Normalizer;
import java.util.HexFormat;

/**
 * Fingerabdruck einer Person (Name + Geburts-/Sterbetext) zum Erkennen wiederholter Importe.
 * Er dient nur der Warnung - es werden niemals Personen automatisch zusammengefuehrt.
 */
public final class GedcomFingerprint {
    private GedcomFingerprint() {
    }

    public static String of(String given, String surname, String birth, String death) {
        String key = norm(given) + "|" + norm(surname) + "|" + norm(birth) + "|" + norm(death);
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-1").digest(key.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    static String norm(String s) {
        if (s == null) {
            return "";
        }
        String n = Normalizer.normalize(s, Normalizer.Form.NFKD).replaceAll("\\p{M}", "");
        return n.toLowerCase().replaceAll("[^\\p{L}\\p{N}]", "");
    }
}
