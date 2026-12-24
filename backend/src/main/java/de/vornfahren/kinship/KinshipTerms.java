package de.vornfahren.kinship;

import de.vornfahren.person.Sex;

/** Deutsche Verwandtschaftsbezeichnungen; "A ist ... von B". Ist das Geschlecht unbekannt, wird die neutrale Form verwendet. */
public final class KinshipTerms {

    private KinshipTerms() {
    }

    /** Bezeichnung eines direkten Vorfahren; generations 1 = Elternteil, 2 = Grosselternteil ... */
    public static String ancestor(int generations, Sex sex) {
        return blood(0, generations, sex, false);
    }

    static String pick(Sex sex, String male, String female, String neutral) {
        return sex == Sex.MALE ? male : sex == Sex.FEMALE ? female : neutral;
    }

    /**
     * Blutsverwandtschaft von A zu B.
     *
     * @param a    Generationen von A bis zum gemeinsamen Vorfahren (0 = A ist selbst dieser Vorfahr)
     * @param b    Generationen von B bis zum gemeinsamen Vorfahren
     * @param half nur ein gemeinsamer Elternteil an der Verzweigung (nur fuer Seitenlinien)
     */
    static String blood(int a, int b, Sex sexOfA, boolean half) {
        if (a == 0 && b == 0) {
            return "dieselbe Person";
        }
        if (a == 0) {
            return b == 1 ? pick(sexOfA, "Vater", "Mutter", "Elternteil")
                    : ur(b - 2, pick(sexOfA, "Großvater", "Großmutter", "Großelternteil"));
        }
        if (b == 0) {
            return a == 1 ? pick(sexOfA, "Sohn", "Tochter", "Kind")
                    : a == 2 ? pick(sexOfA, "Enkel", "Enkelin", "Enkelkind") : ur(a - 2, pick(sexOfA, "Enkel", "Enkelin", "Enkelkind"));
        }
        if (a == 1 && b == 1) {
            return half(half, pick(sexOfA, "Bruder", "Schwester", "Geschwister"));
        }
        if (a == 1) {
            return half(half, uncle(b - 1, sexOfA));
        }
        if (b == 1) {
            return half(half, nephew(a - 1, sexOfA));
        }
        int degree = Math.min(a, b) - 1;
        int removed = Math.abs(a - b);
        if (removed == 0) {
            return half(half, pick(sexOfA, "Cousin", "Cousine", "Cousin bzw. Cousine")) + " " + degree + ". Grades";
        }
        // versetzte Generationen: der Cousin eines Elternteils ist "Onkel 2. Grades"
        String base = a < b ? uncle(removed, sexOfA) : nephew(removed, sexOfA);
        return half(half, base) + " " + (degree + 1) + ". Grades";
    }

    /** distance 1 = Onkel, 2 = Grossonkel, 3 = Urgrossonkel ... */
    private static String uncle(int distance, Sex sex) {
        if (distance == 1) {
            return pick(sex, "Onkel", "Tante", "Onkel bzw. Tante");
        }
        return ur(distance - 2, pick(sex, "Großonkel", "Großtante", "Großonkel bzw. Großtante"));
    }

    private static String nephew(int distance, Sex sex) {
        if (distance == 1) {
            return pick(sex, "Neffe", "Nichte", "Neffe bzw. Nichte");
        }
        return ur(distance - 2, pick(sex, "Großneffe", "Großnichte", "Großneffe bzw. Großnichte"));
    }

    /** count 0 = unveraendert, 1 = "Ur...", 2 = "Urur..."; ab vier wird gezaehlt: "Urgrossvater (5× Ur)". */
    private static String ur(int count, String base) {
        if (count <= 0) {
            return base;
        }
        String lower = Character.toLowerCase(base.charAt(0)) + base.substring(1);
        if (count > 3) {
            return "Ur" + lower + " (" + count + "× Ur)";
        }
        return "Ur" + "ur".repeat(count - 1) + lower;
    }

    private static String half(boolean half, String term) {
        return half ? "Halb" + Character.toLowerCase(term.charAt(0)) + term.substring(1) : term;
    }

    static String partner(Sex sex, boolean married, boolean former) {
        String word = married ? pick(sex, "Ehemann", "Ehefrau", "Ehepartner") : pick(sex, "Partner", "Partnerin", "Partner bzw. Partnerin");
        if (!former) {
            return word;
        }
        return pick(sex, "früherer ", "frühere ", "früherer ") + word;
    }
}
