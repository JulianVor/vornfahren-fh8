package de.vornfahren.tree;

import java.util.UUID;

/** Ein Stammbaum wurde gelöscht; wer Dateien zu ihm abgelegt hat, räumt nach dem Abschluss auf. */
public record TreeDeleted(UUID treeId) {
}
