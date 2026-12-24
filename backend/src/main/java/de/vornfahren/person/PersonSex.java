package de.vornfahren.person;

import java.util.UUID;

/** Projektion: Person-ID und Geschlecht (fuer den GEDCOM-Export). */
public record PersonSex(UUID id, Sex sex) {
}
