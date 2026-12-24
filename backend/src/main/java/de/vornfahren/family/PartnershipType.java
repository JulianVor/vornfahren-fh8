package de.vornfahren.family;

public enum PartnershipType {
    MARRIAGE("Ehe"),
    PARTNERSHIP("Partnerschaft"),
    UNKNOWN("Unbekannt");

    private final String label;

    PartnershipType(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
