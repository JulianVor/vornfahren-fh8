package de.vornfahren.person;

public enum Sex {
    MALE, FEMALE, OTHER, UNKNOWN;

    public static Sex fromGedcom(String v) {
        if (v == null) {
            return UNKNOWN;
        }
        return switch (v.strip().toUpperCase()) {
            case "M" -> MALE;
            case "F" -> FEMALE;
            case "X" -> OTHER;
            default -> UNKNOWN;
        };
    }

    public String toGedcom() {
        return switch (this) {
            case MALE -> "M";
            case FEMALE -> "F";
            case OTHER -> "X";
            case UNKNOWN -> "U";
        };
    }
}
