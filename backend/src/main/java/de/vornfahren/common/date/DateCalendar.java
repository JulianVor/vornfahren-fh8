package de.vornfahren.common.date;

public enum DateCalendar {
    GREGORIAN(true),
    JULIAN(true),
    HEBREW(false),
    FRENCH_R(false),
    ROMAN(false),
    UNKNOWN(false);

    private final boolean convertible;

    DateCalendar(boolean convertible) {
        this.convertible = convertible;
    }

    /** Kann das Datum in ein gregorianisches Intervall umgerechnet werden? */
    public boolean convertible() {
        return convertible;
    }

    public static DateCalendar fromGedcom(String name) {
        return switch (name.trim()) {
            case "GREGORIAN" -> GREGORIAN;
            case "JULIAN" -> JULIAN;
            case "HEBREW" -> HEBREW;
            case "FRENCH R" -> FRENCH_R;
            case "ROMAN" -> ROMAN;
            default -> UNKNOWN;
        };
    }
}
