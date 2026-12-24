package de.vornfahren.surname;

import java.text.Normalizer;
import java.util.Locale;

/** Vergleich von Nachnamen-Schreibweisen (deutschsprachig). */
final class SurnameSimilarity {

    private SurnameSimilarity() {
    }

    /** Kleinschreibung ohne Adelspartikel und Satzzeichen; Umlaute ausgeschrieben. */
    static String fold(String name) {
        String s = name.strip().toLowerCase(Locale.ROOT).replaceAll("^(von der|von dem|von|van der|van den|van|de|zu|zur|vom)\\s+", "");
        s = s.replace("ä", "ae").replace("ö", "oe").replace("ü", "ue").replace("ß", "ss");
        s = Normalizer.normalize(s, Normalizer.Form.NFKD).replaceAll("\\p{M}", "");
        return s.replaceAll("[^a-z]", "");
    }

    /**
     * "Klangform": gleicht nur Schreibweisen an, die im Deutschen praktisch gleich gesprochen werden (Meyer/Maier/Meier,
     * Schmidt/Schmitt, Hofmann/Hoffmann, Kohlmann/Kolman). Unterschiedliche Laute bleiben unterschiedlich.
     */
    static String soundForm(String name) {
        String s = fold(name);
        s = s.replace("ph", "f").replace("ck", "k").replace("dt", "t").replace("th", "t").replace("tz", "z");
        s = s.replaceAll("(ey|ay|ai|y)", "ei").replace("eii", "ei");
        s = s.replaceAll("([aeiou])h(?![aeiou])", "$1");     // Dehnungs-h: Bohn -> Bon, Lehmann -> Leman
        s = s.replace("ie", "i");
        return s.replaceAll("(.)\\1+", "$1");                // Doppelbuchstaben
    }

    /** Anteil uebereinstimmender Buchstaben (1 = gleich), auf Basis des Editierabstands mit Buchstabendrehern. */
    static double similarity(String a, String b) {
        String x = fold(a);
        String y = fold(b);
        int longest = Math.max(x.length(), y.length());
        return longest == 0 ? 0 : 1.0 - (double) distance(x, y) / longest;
    }

    static int distance(String a, String b) {
        int[][] d = new int[a.length() + 1][b.length() + 1];
        for (int i = 0; i <= a.length(); i++) {
            d[i][0] = i;
        }
        for (int j = 0; j <= b.length(); j++) {
            d[0][j] = j;
        }
        for (int i = 1; i <= a.length(); i++) {
            for (int j = 1; j <= b.length(); j++) {
                int cost = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                d[i][j] = Math.min(Math.min(d[i - 1][j] + 1, d[i][j - 1] + 1), d[i - 1][j - 1] + cost);
                if (i > 1 && j > 1 && a.charAt(i - 1) == b.charAt(j - 2) && a.charAt(i - 2) == b.charAt(j - 1)) {
                    d[i][j] = Math.min(d[i][j], d[i - 2][j - 2] + 1);
                }
            }
        }
        return d[a.length()][b.length()];
    }
}
