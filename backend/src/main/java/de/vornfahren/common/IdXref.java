package de.vornfahren.common;

import java.util.UUID;

/** Projektion: interne ID + urspruengliche GEDCOM-Kennung (kann null sein). */
public record IdXref(UUID id, String xref) {
}
