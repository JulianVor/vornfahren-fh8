package de.vornfahren.gov;

import de.vornfahren.common.web.NotFoundException;
import de.vornfahren.gov.GovGateway.GovObject;
import de.vornfahren.gov.GovGateway.GovRelation;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Wo liegt ein GOV-Objekt, und wie weit reicht es? Nur fuer die Kartendarstellung; es wird nichts gespeichert oder
 * zugeordnet.
 *
 * <p>Ein Kreis, Bezirk oder eine Gemeinde ist eine Flaeche. Der GOV kennt keine Grenzen, wohl aber die zugehoerigen
 * Orte mit Koordinaten: Ihr Umriss ergibt die ungefaehre Ausdehnung. Weiss der GOV ueber die Lage eines Objekts nur,
 * wozu es gehoert, wird das uebergeordnete Gebiet geliefert und als solches gekennzeichnet ({@link Basis#PARENT}) -
 * nie ein scheinbar genauer Punkt.
 */
@Service
public class GovExtentService {

    private static final Logger log = LoggerFactory.getLogger(GovExtentService.class);

    public enum Basis { OWN, MEMBERS, PARENT, UNKNOWN }

    /**
     * @param latitude  Platz fuer die Markierung (eigene Koordinaten oder Mitte der Flaeche), null = nicht verortbar
     * @param outline   Eckpunkte {Breite, Laenge} der ungefaehren Flaeche; leer, wenn es keine gibt
     * @param places    Zahl der Orte, aus denen die Flaeche gebildet ist
     * @param areaName  bei PARENT: Name des uebergeordneten Objekts, dessen Lage gezeigt wird
     * @param areaType  bei PARENT: dessen Ortstyp - "Harburg" kann Stadt oder Kreis sein
     * @param complete  false, wenn der GOV zwischendurch nicht antwortete; dann spaeter erneut abfragen
     */
    public record Extent(String govId, Basis basis, Double latitude, Double longitude, List<double[]> outline, int places,
                         String areaName, String areaType, boolean complete) {
    }

    private record Area(List<double[]> outline, double[] center, int places) {
    }

    private record Memo(Extent extent, Instant at) {
    }

    private static final Set<String> AREA_TYPES = Set.of("MUNICIPALITY", "DISTRICT", "GOVERNMENT_REGION");
    private static final Set<String> NON_PLACE_TYPES = Set.of("PARISH", "CHURCH", "COURT");
    private static final Duration TTL = Duration.ofHours(12);
    private static final int MAX_PARENTS = 3;

    private final GovService gov;
    private final Map<String, Memo> memo = new ConcurrentHashMap<>();

    public GovExtentService(GovService gov) {
        this.gov = gov;
    }

    public Extent extent(String govId) {
        Memo m = memo.get(govId);
        if (m != null && Duration.between(m.at(), Instant.now()).compareTo(TTL) < 0) {
            return m.extent();
        }
        GovObject o = gov.getObject(govId).orElseThrow(() -> new NotFoundException("GOV-Objekt", govId));
        Extent e = determine(o);
        if (e.complete()) {
            if (memo.size() > 500) {
                memo.clear();
            }
            memo.put(govId, new Memo(e, Instant.now()));
        }
        return e;
    }

    private Extent determine(GovObject o) {
        boolean complete = true;
        Area own = null;
        if (o.types().stream().anyMatch(t -> AREA_TYPES.contains(t.typeCode()))) {
            try {
                own = area(o.govId()).orElse(null);
            } catch (GovUnavailableException e) {
                log.warn("Flaeche fuer {} nicht abrufbar: {}", o.govId(), e.getMessage());
                complete = false;
            }
        }
        boolean located = o.latitude() != null && o.longitude() != null;
        if (own != null) {
            return new Extent(o.govId(), Basis.MEMBERS, located ? o.latitude() : own.center()[0],
                    located ? o.longitude() : own.center()[1], own.outline(), own.places(), null, null, complete);
        }
        if (located) {
            return new Extent(o.govId(), Basis.OWN, o.latitude(), o.longitude(), List.of(), 0, null, null, complete);
        }
        // heute gueltige Zugehoerigkeiten zuerst, sonst die zuletzt beendete
        List<GovRelation> relations = o.relations().stream()
                .sorted(Comparator.comparing(GovRelation::end, Comparator.nullsFirst(Comparator.<String>reverseOrder())))
                .toList();
        int tried = 0;
        for (GovRelation r : relations) {
            if (tried >= MAX_PARENTS) {
                break;
            }
            try {
                GovObject parent = gov.getObject(r.parentGovId()).orElse(null);
                if (parent == null || parent.types().stream().anyMatch(t -> NON_PLACE_TYPES.contains(t.typeCode()))) {
                    continue;
                }
                tried++;
                // nur ueberschaubare Gebiete: aus den Orten eines ganzen Landes liesse sich keine ehrliche Flaeche bilden
                Area a = parent.types().stream().anyMatch(t -> AREA_TYPES.contains(t.typeCode()) || "TOWN".equals(t.typeCode()))
                        ? area(parent.govId()).orElse(null) : null;
                if (a != null) {
                    return new Extent(o.govId(), Basis.PARENT, a.center()[0], a.center()[1], a.outline(), a.places(),
                            parent.primaryName(), typeOf(parent), complete);
                }
                if (parent.latitude() != null && parent.longitude() != null) {
                    return new Extent(o.govId(), Basis.PARENT, parent.latitude(), parent.longitude(), List.of(), 0,
                            parent.primaryName(), typeOf(parent), complete);
                }
            } catch (GovUnavailableException e) {
                log.warn("Lage ueber {} nicht abrufbar: {}", r.parentGovId(), e.getMessage());
                complete = false;
            }
        }
        return new Extent(o.govId(), Basis.UNKNOWN, null, null, List.of(), 0, null, null, complete);
    }

    /** Der Gebietstyp, falls es einen gibt, sonst der erste (heute gueltige) Typ. */
    private static String typeOf(GovObject o) {
        return o.types().stream().map(GovGateway.GovType::typeCode).filter(AREA_TYPES::contains).findFirst()
                .orElseGet(() -> o.types().isEmpty() ? null : o.types().get(0).typeCode());
    }

    /** Flaeche aus den zugehoerigen Orten; leer, wenn es dafuer weniger als drei brauchbare Punkte gibt. */
    private Optional<Area> area(String govId) {
        List<double[]> points = withoutOutliers(gov.memberPositions(govId));
        List<double[]> hull = convexHull(points);
        return hull.size() < 3 ? Optional.empty() : Optional.of(new Area(hull, centroid(hull), points.size()));
    }

    /**
     * Einzelne weit abliegende Punkte (Exklaven, Fehler in den Daten) wuerden den Umriss ueber das halbe Land ziehen:
     * weggelassen wird, was mehr als dreimal so weit von der Mitte liegt wie neun Zehntel der Orte (mindestens 5 km).
     */
    static List<double[]> withoutOutliers(List<double[]> points) {
        if (points.size() < 4) {
            return points;
        }
        double lat = points.stream().mapToDouble(p -> p[0]).sorted().toArray()[points.size() / 2];
        double lon = points.stream().mapToDouble(p -> p[1]).sorted().toArray()[points.size() / 2];
        double[] distances = points.stream().mapToDouble(p -> km(lat, lon, p)).sorted().toArray();
        double limit = Math.max(5, 3 * distances[(int) (0.9 * (distances.length - 1))]);
        return points.stream().filter(p -> km(lat, lon, p) <= limit).toList();
    }

    private static double km(double lat, double lon, double[] p) {
        return Math.hypot((p[0] - lat) * 111.2, (p[1] - lon) * 111.2 * Math.cos(Math.toRadians(lat)));
    }

    /** Konvexe Huelle (Andrew's monotone chain) ueber {Breite, Laenge}. */
    static List<double[]> convexHull(List<double[]> points) {
        List<double[]> sorted = points.stream()
                .sorted(Comparator.<double[]>comparingDouble(p -> p[1]).thenComparingDouble(p -> p[0]))
                .toList();
        if (sorted.size() < 3) {
            return sorted;
        }
        List<double[]> hull = new ArrayList<>();
        for (int pass = 0; pass < 2; pass++) {
            int start = hull.size();
            for (int i = 0; i < sorted.size(); i++) {
                double[] p = sorted.get(pass == 0 ? i : sorted.size() - 1 - i);
                while (hull.size() >= start + 2 && cross(hull.get(hull.size() - 2), hull.get(hull.size() - 1), p) <= 0) {
                    hull.remove(hull.size() - 1);
                }
                hull.add(p);
            }
            hull.remove(hull.size() - 1);
        }
        return hull;
    }

    private static double cross(double[] o, double[] a, double[] b) {
        return (a[1] - o[1]) * (b[0] - o[0]) - (a[0] - o[0]) * (b[1] - o[1]);
    }

    /** Flaechenschwerpunkt; liegt bei einer konvexen Flaeche immer innerhalb. */
    static double[] centroid(List<double[]> polygon) {
        double[] origin = polygon.get(0);
        double area = 0;
        double lat = 0;
        double lon = 0;
        for (int i = 1; i + 1 < polygon.size(); i++) {
            double[] a = polygon.get(i);
            double[] b = polygon.get(i + 1);
            double part = cross(origin, a, b);
            area += part;
            lat += part * (origin[0] + a[0] + b[0]) / 3;
            lon += part * (origin[1] + a[1] + b[1]) / 3;
        }
        return area == 0 ? origin : new double[]{lat / area, lon / area};
    }
}
