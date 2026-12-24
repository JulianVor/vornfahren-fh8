package de.vornfahren.event;

import java.util.Arrays;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Ereignis- und Attributtypen, benannt nach den GEDCOM-5.5.1-Tags (verlustarmer Import/Export).
 * scope: P = Person, F = Familie, B = beides.
 */
public enum EventType {
    // Lebensereignisse
    BIRT("Geburt", 'P', false), CHR("Taufe (Kind)", 'P', false), BAPM("Taufe", 'P', false),
    DEAT("Tod", 'P', false), BURI("Bestattung", 'P', false), CREM("Einäscherung", 'P', false),
    ADOP("Adoption", 'P', false), BARM("Bar Mitzwa", 'P', false), BASM("Bat Mitzwa", 'P', false),
    BLES("Segnung", 'P', false), CHRA("Erwachsenentaufe", 'P', false), CONF("Konfirmation", 'P', false),
    FCOM("Erstkommunion", 'P', false), ORDN("Ordination", 'P', false), NATU("Einbürgerung", 'P', false),
    EMIG("Auswanderung", 'P', false), IMMI("Einwanderung", 'P', false), PROB("Testamentseröffnung", 'P', false),
    WILL("Testament", 'P', false), GRAD("Abschluss", 'P', false), RETI("Ruhestand", 'P', false),
    // Attribute
    CAST("Stand / Kaste", 'P', true), DSCR("Beschreibung", 'P', true), EDUC("Ausbildung", 'P', true),
    IDNO("Kennnummer", 'P', true), NATI("Nationalität", 'P', true), NCHI("Kinderzahl", 'B', true),
    NMR("Anzahl Ehen", 'P', true), OCCU("Beruf", 'P', true), PROP("Besitz", 'P', true),
    RELI("Religion", 'P', true), SSN("Sozialversicherungsnr.", 'P', true), TITL("Titel", 'P', true),
    FACT("Tatsache", 'P', true),
    // Familienereignisse
    ANUL("Annullierung", 'F', false), DIV("Scheidung", 'F', false), DIVF("Scheidungsklage", 'F', false),
    ENGA("Verlobung", 'F', false), MARB("Aufgebot", 'F', false), MARC("Ehevertrag", 'F', false),
    MARR("Heirat", 'F', false), MARL("Heiratslizenz", 'F', false), MARS("Ehevereinbarung", 'F', false),
    // beides
    CENS("Volkszählung", 'B', false), RESI("Wohnort", 'B', true), EVEN("Ereignis", 'B', false);

    private final String label;
    private final char scope;
    private final boolean attribute;

    EventType(String label, char scope, boolean attribute) {
        this.label = label;
        this.scope = scope;
        this.attribute = attribute;
    }

    public String label() {
        return label;
    }

    public boolean forPerson() {
        return scope == 'P' || scope == 'B';
    }

    public boolean forFamily() {
        return scope == 'F' || scope == 'B';
    }

    /** Attribute (z. B. Beruf) haben den Wert in der Beschreibung statt eines Ereignisses. */
    public boolean isAttribute() {
        return attribute;
    }

    private static final Map<String, EventType> BY_TAG =
            Arrays.stream(values()).collect(Collectors.toMap(Enum::name, Function.identity()));

    public static EventType fromTag(String tag) {
        return tag == null ? null : BY_TAG.get(tag.toUpperCase());
    }
}
