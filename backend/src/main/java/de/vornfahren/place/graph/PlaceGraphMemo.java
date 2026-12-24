package de.vornfahren.place.graph;

import de.vornfahren.place.resolve.PlaceGraph;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Merkt sich Abfragen eines PlaceGraph innerhalb einer Aufloesung (vermeidet wiederholte DB-Zugriffe). */
public final class PlaceGraphMemo implements PlaceGraph {

    private final PlaceGraph delegate;
    private final Map<String, List<NameEntry>> names = new HashMap<>();
    private final Map<String, List<AffiliationEntry>> affs = new HashMap<>();
    private final Map<String, String> types = new HashMap<>();

    public PlaceGraphMemo(PlaceGraph delegate) {
        this.delegate = delegate instanceof PlaceGraphMemo m ? m.delegate : delegate;
    }

    @Override
    public List<NameEntry> names(String nodeId) {
        return names.computeIfAbsent(nodeId, delegate::names);
    }

    @Override
    public List<AffiliationEntry> affiliations(String nodeId) {
        return affs.computeIfAbsent(nodeId, delegate::affiliations);
    }

    @Override
    public String typeCode(String nodeId) {
        if (!types.containsKey(nodeId)) {
            types.put(nodeId, delegate.typeCode(nodeId));
        }
        return types.get(nodeId);
    }
}
