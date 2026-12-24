package de.vornfahren.event;

import java.time.LocalDate;
import java.util.UUID;

/** Projektion: fruehestes Heiratsdatum einer Familie (zum stabilen Sortieren mehrerer Ehen). */
public record FamilyDate(UUID familyId, LocalDate date) {
}
