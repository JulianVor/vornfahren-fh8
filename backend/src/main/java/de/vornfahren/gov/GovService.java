package de.vornfahren.gov;

import de.vornfahren.gov.GovGateway.GovObject;
import de.vornfahren.gov.GovGateway.GovSearchHit;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * GOV-Zugriff mit lokalem Cache. Ablauf: frischer Cache -> Gateway -> veralteter Cache als Rueckfall.
 * Ist GOV nicht erreichbar und nichts im Cache, wird {@link GovUnavailableException} geworfen; Aufrufer
 * (Ortssuche) behandeln das als "nur lokale Daten".
 */
@Service
public class GovService {

    private static final Logger log = LoggerFactory.getLogger(GovService.class);

    public record SearchResult(List<GovSearchHit> hits, boolean enabled, boolean available, String message, boolean fromStaleCache) {
    }

    private final GovGateway gateway;
    private final GovCache cache;
    private final GovProperties properties;

    public GovService(GovGateway gateway, GovCache cache, GovProperties properties) {
        this.gateway = gateway;
        this.cache = cache;
        this.properties = properties;
    }

    public boolean isEnabled() {
        return gateway.isEnabled();
    }

    public String attribution() {
        return properties.attribution() == null ? "" : properties.attribution().strip();
    }

    public SearchResult search(String query, int limit) {
        String key = query.strip().toLowerCase(Locale.ROOT) + "|" + limit;
        var cached = cache.findSearch(key);
        if (cached.isPresent() && fresh(cached.get().fetchedAt())) {
            return new SearchResult(cached.get().value(), true, true, null, false);
        }
        if (!gateway.isEnabled()) {
            return cached.map(c -> new SearchResult(c.value(), false, false, "GOV ist deaktiviert – zwischengespeicherte Treffer.", true))
                    .orElseGet(() -> new SearchResult(List.of(), false, false, "GOV ist nicht aktiviert.", false));
        }
        try {
            List<GovSearchHit> hits = gateway.search(query.strip(), limit);
            cache.saveSearch(key, hits);
            return new SearchResult(hits, true, true, null, false);
        } catch (GovUnavailableException e) {
            log.warn("GOV-Suche nicht moeglich: {}", e.getMessage());
            return cached.map(c -> new SearchResult(c.value(), true, false,
                            "GOV nicht erreichbar – zwischengespeicherte Treffer werden angezeigt.", true))
                    .orElseGet(() -> new SearchResult(List.of(), true, false, "GOV nicht erreichbar: " + e.getMessage(), false));
        }
    }

    /** Namenssuche nur unter bestimmten Arten, ebenfalls zwischengespeichert. */
    public List<GovSearchHit> searchTyped(String name, List<String> typeCodes) {
        return cachedHits("typ|" + name.strip().toLowerCase(Locale.ROOT) + "|" + String.join(",", typeCodes),
                () -> gateway.searchTyped(name.strip(), typeCodes));
    }

    /** Ergaenzende Suchen; Ergebnisse werden wie Namenssuchen zwischengespeichert. */
    public List<GovSearchHit> searchRelated(String superName, String name) {
        return cachedHits("rel|" + superName.strip().toLowerCase(Locale.ROOT) + "|" + name.strip().toLowerCase(Locale.ROOT),
                () -> gateway.searchRelated(superName.strip(), name.strip()));
    }

    /** Objekte im Ausschnitt, deren Hauptname die Bedingung erfuellt. */
    public List<GovSearchHit> searchArea(double lat0, double lat1, double lon0, double lon1, String cacheName,
                                         java.util.function.Predicate<String> wanted) {
        String key = String.format(Locale.ROOT, "box|%.3f|%.3f|%.3f|%.3f|%s", lat0, lat1, lon0, lon1, cacheName);
        return cachedHits(key, () -> gateway.searchArea(lat0, lat1, lon0, lon1).stream().filter(h -> wanted.test(h.name())).toList());
    }

    /** Lagen der zugehoerigen Orte; nicht dauerhaft zwischengespeichert (siehe GovExtentService). */
    public List<double[]> memberPositions(String govId) {
        if (!gateway.isEnabled()) {
            return List.of();
        }
        return gateway.memberPositions(govId);
    }

    /** Berechnete Lage eines Objekts; leer, wenn unbekannt oder der Dienst nicht erreichbar ist. */
    public Optional<double[]> position(String govId) {
        if (!gateway.isEnabled()) {
            return Optional.empty();
        }
        try {
            return gateway.position(govId);
        } catch (GovUnavailableException e) {
            log.warn("GOV-Lage fuer {} nicht abrufbar: {}", govId, e.getMessage());
            return Optional.empty();
        }
    }

    private List<GovSearchHit> cachedHits(String key, java.util.function.Supplier<List<GovSearchHit>> call) {
        String k = key.length() > 190 ? key.substring(0, 190) : key;
        var cached = cache.findSearch(k);
        if (cached.isPresent() && fresh(cached.get().fetchedAt())) {
            return cached.get().value();
        }
        if (!gateway.isEnabled()) {
            return cached.map(c -> c.value()).orElse(List.of());
        }
        List<GovSearchHit> hits = call.get();
        cache.saveSearch(k, hits);
        return hits;
    }

    /** Liefert ein GOV-Objekt (Cache zuerst). Optional.empty = in GOV nicht vorhanden. */
    public Optional<GovObject> getObject(String govId) {
        var cached = cache.findObject(govId);
        if (cached.isPresent() && fresh(cached.get().fetchedAt())) {
            return cached.get().value();
        }
        try {
            Optional<GovObject> fetched = gateway.fetch(govId);
            cache.saveObject(govId, fetched);
            return fetched;
        } catch (GovUnavailableException e) {
            if (cached.isPresent()) {
                log.warn("GOV nicht erreichbar, nutze veralteten Cache fuer {}", govId);
                return cached.get().value();
            }
            throw e;
        }
    }

    /**
     * Art einer part-of-Beziehung: Der GOV unterscheidet sie nicht; kirchliche bzw. gerichtliche uebergeordnete Objekte
     * (Pfarrei, Bistum, Amtsgericht ...) sind keine politische/administrative Zugehoerigkeit und stoeren sonst die Ortsanzeige.
     */
    public de.vornfahren.place.PlaceEnums.AffiliationKind kindOf(GovGateway.GovRelation r) {
        if (r.kind() != de.vornfahren.place.PlaceEnums.AffiliationKind.ADMINISTRATIVE) {
            return r.kind();
        }
        try {
            String code = getObject(r.parentGovId()).flatMap(o -> o.types().stream().findFirst()).map(GovGateway.GovType::typeCode).orElse("");
            return switch (code) {
                case "PARISH", "CHURCH" -> de.vornfahren.place.PlaceEnums.AffiliationKind.ECCLESIASTICAL;
                case "COURT" -> de.vornfahren.place.PlaceEnums.AffiliationKind.JUDICIAL;
                default -> r.kind();
            };
        } catch (GovUnavailableException e) {
            return r.kind();
        }
    }

    private boolean fresh(Instant fetchedAt) {
        return Duration.between(fetchedAt, Instant.now()).toDays() < properties.ttlDays();
    }
}
