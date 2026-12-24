package de.vornfahren.place.resolve;

import de.vornfahren.common.date.FuzzyPeriod;
import de.vornfahren.place.PlaceEnums;
import java.util.List;

/**
 * Lesesicht auf einen Ortsgraphen (Namen + Zugehoerigkeiten je Ort). Wird vom {@link PlaceResolver}
 * benutzt und hat zwei Implementierungen: lokale Datenbank und GOV-Cache (Kandidaten ohne Import).
 * Knoten-IDs sind Strings (UUID bzw. GOV-ID).
 */
public interface PlaceGraph {

    List<NameEntry> names(String nodeId);

    List<AffiliationEntry> affiliations(String nodeId);

    String typeCode(String nodeId);

    record NameEntry(String id, String name, String language, PlaceEnums.PlaceNameType type,
                     PlaceEnums.Validity validity, FuzzyPeriod period, PlaceEnums.Confidence confidence) {
    }

    record AffiliationEntry(String id, String parentId, PlaceEnums.AffiliationKind kind,
                            PlaceEnums.Validity validity, FuzzyPeriod period, PlaceEnums.Confidence confidence) {
    }
}
