package de.vornfahren.gedcom;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Woran ein Ort aus einer GEDCOM-Datei wiedererkannt wird: an seiner Namenskette ("Neugraben, Harburg, Hamburg"). Dafuer
 * zaehlen nur die Namen und Uebergeordneten, die aus der Datei selbst stammen.
 */
public final class PlaceChains {

    private PlaceChains() {
    }

    /** @return Schluessel je Ort; Orte ohne vollstaendige Kette fehlen */
    public static Map<UUID, String> keys(Collection<UUID> places, Map<UUID, String> nameOf, Map<UUID, UUID> parentOf) {
        Map<UUID, String> keys = new LinkedHashMap<>();
        for (UUID id : places) {
            List<String> chain = new ArrayList<>();
            UUID cur = id;
            int guard = 0;
            while (cur != null && nameOf.containsKey(cur) && guard++ < 20) {
                chain.add(nameOf.get(cur));
                cur = parentOf.get(cur);
            }
            if (!chain.isEmpty() && cur == null) {
                keys.put(id, key(chain));
            }
        }
        return keys;
    }

    static String key(List<String> chain) {
        return String.join("|", chain.stream().map(s -> s.strip().toLowerCase(Locale.ROOT)).toList());
    }
}
