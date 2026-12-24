package de.vornfahren.gov;

import de.vornfahren.place.PlaceEnums.AffiliationKind;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Test-Adapter mit Mock-Daten (KEINE echten GOV-Daten; die Kennungen beginnen mit "TEST_"). Bildet die in den
 * Tests benoetigte Struktur nach: Ort mit historischen Namen, Verwaltungszugehoerigkeiten mit Zeitraeumen.
 */
public class StubGovGateway implements GovGateway {

    public final AtomicInteger searchCalls = new AtomicInteger();
    public final AtomicInteger fetchCalls = new AtomicInteger();
    public volatile boolean down;
    public volatile boolean enabled = true;

    private final Map<String, GovObject> objects = Map.of(
            "TEST_NEUGRABEN", new GovObject("TEST_NEUGRABEN",
                    List.of(new GovName("Neugraben", "de", null, null), new GovName("Nygraven", "nds", "1700", "1866")),
                    List.of(new GovType("VILLAGE", null, null)),
                    List.of(new GovRelation("TEST_HANNOVER", AffiliationKind.POLITICAL, "1814", "1866"),
                            new GovRelation("TEST_HAMBURG", AffiliationKind.POLITICAL, "1937-04-01", null),
                            new GovRelation("TEST_UNBEKANNT", AffiliationKind.ADMINISTRATIVE, null, null)),
                    53.4731, 9.8464),
            "TEST_HANNOVER", new GovObject("TEST_HANNOVER", List.of(new GovName("Königreich Hannover", "de", "1814", "1866")),
                    List.of(new GovType("KINGDOM", "1814", "1866")), List.of(), null, null),
            "TEST_HAMBURG", new GovObject("TEST_HAMBURG", List.of(new GovName("Hamburg", "de", null, null)),
                    List.of(new GovType("STATE", null, null)), List.of(), null, null),
            "TEST_UNBEKANNT", new GovObject("TEST_UNBEKANNT", List.of(new GovName("Unbekannter Kreis", "de", "sometime", null)),
                    List.of(new GovType("DISTRICT", null, null)), List.of(), null, null));

    @Override
    public boolean isEnabled() {
        return enabled;
    }

    @Override
    public List<GovSearchHit> search(String name, int limit) {
        searchCalls.incrementAndGet();
        if (down) {
            throw new GovUnavailableException("Zeitüberschreitung (Test)");
        }
        return name.toLowerCase().contains("neugraben") ? List.of(new GovSearchHit("TEST_NEUGRABEN", "Neugraben")) : List.of();
    }

    @Override
    public Optional<GovObject> fetch(String govId) {
        fetchCalls.incrementAndGet();
        if (down) {
            throw new GovUnavailableException("Zeitüberschreitung (Test)");
        }
        return Optional.ofNullable(objects.get(govId));
    }
}
