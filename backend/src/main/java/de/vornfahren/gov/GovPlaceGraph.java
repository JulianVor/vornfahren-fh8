package de.vornfahren.gov;

import de.vornfahren.common.date.FuzzyPeriod;
import de.vornfahren.common.date.InvalidDateException;
import de.vornfahren.gov.GovGateway.GovObject;
import de.vornfahren.place.PlaceEnums;
import de.vornfahren.place.resolve.PlaceGraph;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * PlaceGraph auf GOV-Daten (Cache/Gateway) - fuer Ortsvorschlaege, bevor ein Ort lokal uebernommen wurde.
 * Unverstaendliche GOV-Zeitangaben werden als undatiert behandelt, nie geraten.
 */
public class GovPlaceGraph implements PlaceGraph {

    private final GovService gov;

    public GovPlaceGraph(GovService gov) {
        this.gov = gov;
    }

    private Optional<GovObject> object(String id) {
        return gov.getObject(id);
    }

    @Override
    public List<NameEntry> names(String nodeId) {
        List<NameEntry> out = new ArrayList<>();
        int i = 0;
        for (var n : object(nodeId).map(GovObject::names).orElse(List.of())) {
            FuzzyPeriod period = safePeriod(n.begin(), n.end());
            boolean dated = period != null && (period.getStartText() != null || period.getEndText() != null);
            out.add(new NameEntry(nodeId + "#n" + i++, n.name(), n.language(), PlaceEnums.PlaceNameType.OFFICIAL,
                    dated ? PlaceEnums.Validity.DATED : PlaceEnums.Validity.UNDATED,
                    period == null ? new FuzzyPeriod() : period, PlaceEnums.Confidence.CERTAIN));
        }
        return out;
    }

    @Override
    public List<AffiliationEntry> affiliations(String nodeId) {
        List<AffiliationEntry> out = new ArrayList<>();
        int i = 0;
        for (var r : object(nodeId).map(GovObject::relations).orElse(List.of())) {
            FuzzyPeriod period = safePeriod(r.begin(), r.end());
            boolean dated = period != null && (period.getStartText() != null || period.getEndText() != null);
            out.add(new AffiliationEntry(nodeId + "#r" + i++, r.parentGovId(), gov.kindOf(r),
                    dated ? PlaceEnums.Validity.DATED : PlaceEnums.Validity.UNDATED,
                    period == null ? new FuzzyPeriod() : period, PlaceEnums.Confidence.CERTAIN));
        }
        return out;
    }

    @Override
    public String typeCode(String nodeId) {
        return object(nodeId).flatMap(o -> o.types().stream().findFirst()).map(GovGateway.GovType::typeCode).orElse(null);
    }

    static FuzzyPeriod safePeriod(String begin, String end) {
        try {
            return FuzzyPeriod.of(blank(begin), blank(end));
        } catch (InvalidDateException e) {
            return null;
        }
    }

    private static String blank(String s) {
        return s == null || s.isBlank() ? null : s;
    }
}
