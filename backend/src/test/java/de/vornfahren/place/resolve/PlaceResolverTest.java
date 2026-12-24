package de.vornfahren.place.resolve;

import static org.assertj.core.api.Assertions.assertThat;

import de.vornfahren.common.date.FuzzyPeriod;
import de.vornfahren.place.PlaceEnums.AffiliationKind;
import de.vornfahren.place.PlaceEnums.Confidence;
import de.vornfahren.place.PlaceEnums.PlaceNameType;
import de.vornfahren.place.PlaceEnums.Validity;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Rangfolge gleichzeitig gueltiger Zugehoerigkeiten. Aufbau wie bei Grüntal im GOV, Kennungen frei gewaehlt. */
class PlaceResolverTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 11, 29);

    private static final class Graph implements PlaceGraph {
        private final Map<String, String> types = new HashMap<>();
        private final Map<String, List<AffiliationEntry>> parents = new HashMap<>();

        Graph place(String id, String type) {
            types.put(id, type);
            return this;
        }

        Graph partOf(String id, String parent, String since) {
            return partOf(id, parent, since, Confidence.CERTAIN);
        }

        Graph partOf(String id, String parent, String since, Confidence confidence) {
            parents.computeIfAbsent(id, k -> new ArrayList<>()).add(new AffiliationEntry(id + ">" + parent, parent,
                    AffiliationKind.ADMINISTRATIVE, since == null ? Validity.UNDATED : Validity.DATED,
                    since == null ? new FuzzyPeriod() : FuzzyPeriod.of(since, null), confidence));
            return this;
        }

        @Override
        public List<NameEntry> names(String nodeId) {
            return List.of(new NameEntry(nodeId, nodeId, "de", PlaceNameType.OFFICIAL, Validity.UNDATED, new FuzzyPeriod(), Confidence.CERTAIN));
        }

        @Override
        public List<AffiliationEntry> affiliations(String nodeId) {
            return parents.getOrDefault(nodeId, List.of());
        }

        @Override
        public String typeCode(String nodeId) {
            return types.get(nodeId);
        }
    }

    private static PlaceContext today(Graph g, String id) {
        return PlaceResolver.resolve(g, id, TODAY, TODAY, TODAY);
    }

    @Test
    void olderRegistryDistrictDoesNotDisplaceTodaysMunicipality() {
        Graph g = new Graph().place("Dorf", "LOCALITY").place("Standesamt", "OTHER").place("Gemeinde", "MUNICIPALITY")
                .place("Altstaat", "STATE").place("Kreis", "DISTRICT")
                .partOf("Dorf", "Standesamt", "1876").partOf("Dorf", "Gemeinde", "2014-05-25")
                .partOf("Standesamt", "Altstaat", "1876").partOf("Gemeinde", "Kreis", "2014");
        PlaceContext c = today(g, "Dorf");
        assertThat(c.modernLabel()).isEqualTo("Dorf, Gemeinde, Kreis");
        assertThat(c.historicalLabel()).isEqualTo("Dorf, Gemeinde, Kreis");
        assertThat(c.conflicts()).isEmpty();
    }

    @Test
    void miscellaneousParentStillCountsWhenItIsTheOnlyOne() {
        Graph g = new Graph().place("Hof", "LOCALITY").place("Gutsbezirk", "OTHER").partOf("Hof", "Gutsbezirk", "1876");
        assertThat(today(g, "Hof").modernLabel()).isEqualTo("Hof, Gutsbezirk");
        // und solange nur er fuer den Zeitpunkt belegt ist, auch neben einer undatierten Angabe
        g.place("Gemeinde", "MUNICIPALITY").partOf("Hof", "Gemeinde", null);
        assertThat(today(g, "Hof").modernLabel()).isEqualTo("Hof, Gutsbezirk");
    }

    @Test
    void parentOfUnknownTypeIsNotDemotedAndTwoRealLevelsRemainAConflict() {
        Graph g = new Graph().place("Dorf", "VILLAGE").place("Zweiter", "MUNICIPALITY")
                .partOf("Dorf", "Ohnetyp", "1900").partOf("Dorf", "Zweiter", "1950");
        PlaceContext c = today(g, "Dorf");
        assertThat(c.modernLabel()).startsWith("Dorf, Ohnetyp");   // wie bisher: die aeltere Angabe
        assertThat(c.conflicts()).hasSize(1);
    }

    @Test
    void whatTheUserMarkedAsSurerStillComesFirst() {
        Graph g = new Graph().place("Dorf", "VILLAGE").place("Bezirk", "OTHER").place("Gemeinde", "MUNICIPALITY")
                .partOf("Dorf", "Bezirk", "1900", Confidence.CERTAIN).partOf("Dorf", "Gemeinde", "1950", Confidence.UNVERIFIED);
        assertThat(today(g, "Dorf").modernLabel()).isEqualTo("Dorf, Bezirk");
    }
}
