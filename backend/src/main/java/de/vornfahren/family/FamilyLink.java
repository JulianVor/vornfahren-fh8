package de.vornfahren.family;

import java.util.UUID;

/** Projektion einer Familienmitgliedschaft (fuer Export und Auswertungen ohne Entitaeten zu laden). */
public record FamilyLink(UUID familyId, UUID personId, MemberRole role, ChildRelation childRelation, int position) {
}
