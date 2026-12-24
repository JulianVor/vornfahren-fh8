package de.vornfahren.person;

public enum NameType {
    BIRTH("Geburtsname"),
    MARRIED("Ehename"),
    AKA("Auch bekannt als"),
    RELIGIOUS("Taufname / Ordensname"),
    IMMIGRANT("Name bei Einwanderung"),
    OTHER("Sonstiger Name");

    private final String label;

    NameType(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    public static NameType fromGedcom(String type) {
        if (type == null) {
            return BIRTH;
        }
        return switch (type.strip().toLowerCase()) {
            case "birth", "maiden", "geboren" -> BIRTH;
            case "married" -> MARRIED;
            case "aka" -> AKA;
            case "immigrant" -> IMMIGRANT;
            case "religious" -> RELIGIOUS;
            default -> OTHER;
        };
    }

    public String toGedcomType() {
        return switch (this) {
            case BIRTH -> "birth";
            case MARRIED -> "married";
            case AKA -> "aka";
            case IMMIGRANT -> "immigrant";
            case RELIGIOUS -> "religious";
            case OTHER -> null;
        };
    }
}
