package de.vornfahren.family;

/** Art der Beziehung eines Kindes zu den Partnern der Familie. */
public enum ChildRelation {
    BIRTH("Leiblich"),
    ADOPTED("Adoptiert"),
    STEP("Stiefkind"),
    FOSTER("Pflegekind"),
    SEALING("Siegelung"),
    UNKNOWN("Unbekannt");

    private final String label;

    ChildRelation(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    public static ChildRelation fromGedcom(String pedi) {
        if (pedi == null) {
            return BIRTH;
        }
        return switch (pedi.strip().toLowerCase()) {
            case "birth" -> BIRTH;
            case "adopted" -> ADOPTED;
            case "foster" -> FOSTER;
            case "sealing" -> SEALING;
            case "step" -> STEP;
            default -> UNKNOWN;
        };
    }

    public String toGedcomPedi() {
        return switch (this) {
            case BIRTH -> "birth";
            case ADOPTED -> "adopted";
            case FOSTER -> "foster";
            case SEALING -> "sealing";
            case STEP -> "step";
            case UNKNOWN -> null;
        };
    }
}
