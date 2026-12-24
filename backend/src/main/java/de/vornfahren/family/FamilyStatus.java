package de.vornfahren.family;

public enum FamilyStatus {
    UNKNOWN("Unbekannt"),
    ACTIVE("Bestehend"),
    SEPARATED("Getrennt"),
    DIVORCED("Geschieden"),
    WIDOWED("Verwitwet");

    private final String label;

    FamilyStatus(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
