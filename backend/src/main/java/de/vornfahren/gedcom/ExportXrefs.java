package de.vornfahren.gedcom;

import de.vornfahren.common.IdXref;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/** Ein gemeinsamer Namensraum für alle Datensätze einer GEDCOM-Datei. */
final class ExportXrefs {
    private static final Pattern VALID = Pattern.compile("[A-Za-z0-9_]{1,20}");
    private final Set<String> used = new HashSet<>();
    private final Map<String, Integer> counters = new HashMap<>();
    final Map<UUID, String> persons = new HashMap<>();
    final Map<UUID, String> families = new HashMap<>();
    final Map<UUID, String> sources = new HashMap<>();
    final Map<UUID, String> media = new HashMap<>();
    final String submitter;

    private record Group(List<IdXref> rows, Map<UUID, String> assigned, String prefix) {}

    ExportXrefs(List<IdXref> persons, List<IdXref> families, List<IdXref> sources, List<IdXref> media) {
        var groups = List.of(new Group(persons, this.persons, "I"), new Group(families, this.families, "F"),
                new Group(sources, this.sources, "S"), new Group(media, this.media, "O"));
        // Erst alle Originalkennungen sichern, auch wenn sie das Präfix einer anderen Satzart haben.
        for (Group group : groups) {
            for (IdXref row : group.rows()) {
                if (row.xref() != null && VALID.matcher(row.xref()).matches() && used.add(row.xref())) {
                    group.assigned().put(row.id(), row.xref());
                }
            }
        }
        for (Group group : groups) {
            for (IdXref row : group.rows()) {
                group.assigned().computeIfAbsent(row.id(), id -> next(group.prefix()));
            }
        }
        submitter = next("SUBM");
    }

    boolean contains(String xref) {
        return used.contains(xref);
    }

    String next(String prefix) {
        int n = counters.getOrDefault(prefix, 0);
        String xref;
        do {
            xref = prefix + (++n);
        } while (!used.add(xref));
        counters.put(prefix, n);
        return xref;
    }
}
