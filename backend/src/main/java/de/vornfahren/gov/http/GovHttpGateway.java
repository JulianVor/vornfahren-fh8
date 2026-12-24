package de.vornfahren.gov.http;

import de.vornfahren.gov.GovGateway;
import de.vornfahren.gov.GovUnavailableException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * Adapter zum GOV-Webservice (https://gov.genealogy.net/api; verwendet werden nur
 * {@code GET /api/searchByNameAndType?placename=} und {@code GET /api/getObject?itemId=} laut OpenAPI-Spezifikation).
 *
 * <p>Die Suche liefert bereits vollstaendige Objekte; sie werden kurz zwischengespeichert, damit der anschliessende
 * Detailabruf keinen zweiten Aufruf braucht (der dauerhafte Cache liegt in PostgreSQL, siehe GovCache).
 * Jeder Fehler (Zeitueberschreitung, Serverfehler, keine JSON-Antwort) wird zu {@link GovUnavailableException}.
 */
public class GovHttpGateway implements GovGateway {

    private static final Duration SEARCH_MEMO_TTL = Duration.ofMinutes(5);

    private record Memo(GovObject object, Instant at) {
    }

    private final RestClient client;
    /** fuer Abfragen ueber ganze Gebiete, die beim GOV deutlich laenger dauern als ein Einzelabruf */
    private final RestClient patientClient;
    private final Map<String, Memo> memo = new ConcurrentHashMap<>();

    public GovHttpGateway(RestClient client) {
        this(client, client);
    }

    public GovHttpGateway(RestClient client, RestClient patientClient) {
        this.client = client;
        this.patientClient = patientClient;
    }

    @Override
    public boolean isEnabled() {
        return true;
    }

    @Override
    public List<GovSearchHit> search(String name, int limit) {
        return hits(limit, () -> client.get().uri(u -> u.path("/api/searchByNameAndType").queryParam("placename", name).build())
                .retrieve().body(new ParameterizedTypeReference<List<GovApi.Obj>>() { }));
    }

    @Override
    public List<GovSearchHit> searchTyped(String name, List<String> typeCodes) {
        return hits(500, () -> client.get().uri(u -> u.path("/api/searchByNameAndType").queryParam("placename", name)
                        .queryParam("types", GovTypeMapping.govIds(typeCodes.toArray(String[]::new))).build())
                .retrieve().body(new ParameterizedTypeReference<List<GovApi.Obj>>() { }));
    }

    @Override
    public List<GovSearchHit> searchRelated(String superName, String name) {
        return hits(200, () -> client.get().uri(u -> u.path("/api/searchRelatedByName").queryParam("superordinateName", superName)
                        .queryParam("subordinateName", name).build())
                .retrieve().body(new ParameterizedTypeReference<List<GovApi.Obj>>() { }));
    }

    @Override
    public List<GovSearchHit> searchArea(double lat0, double lat1, double lon0, double lon1) {
        return hits(2000, () -> client.get().uri(u -> u.path("/api/searchByBoundingBox").queryParam("latitude0", lat0)
                        .queryParam("latitude1", lat1).queryParam("longitude0", lon0).queryParam("longitude1", lon1).build())
                .retrieve().body(new ParameterizedTypeReference<List<GovApi.Obj>>() { }));
    }

    @Override
    public List<double[]> memberPositions(String govId) {
        List<GovApi.Obj> found;
        try {
            found = patientClient.get().uri(u -> u.path("/api/searchDescendantsByType").queryParam("parentId", govId)
                            .queryParam("childTypes", GovTypeMapping.govIds("TOWN", "VILLAGE", "LOCALITY", "MUNICIPALITY")).build())
                    .retrieve().body(new ParameterizedTypeReference<List<GovApi.Obj>>() { });
        } catch (HttpClientErrorException.NotFound e) {
            return List.of();
        } catch (RestClientException e) {
            throw unavailable(e);
        }
        return (found == null ? List.<GovApi.Obj>of() : found).stream()
                .filter(o -> o != null && o.position() != null && o.position().lat() != null && o.position().lon() != null)
                .map(o -> new double[]{o.position().lat(), o.position().lon()})
                .toList();
    }

    /** Antwort des Dienstes: "Laenge,Breite". */
    @Override
    public Optional<double[]> position(String govId) {
        try {
            String body = client.get().uri(u -> u.path("/api/position/{id}").build(govId)).retrieve().body(String.class);
            if (body == null) {
                return Optional.empty();
            }
            String[] parts = body.replaceAll("[^0-9.,\\-]", "").split(",");
            if (parts.length != 2) {
                return Optional.empty();
            }
            double lon = Double.parseDouble(parts[0]);
            double lat = Double.parseDouble(parts[1]);
            return Math.abs(lat) <= 90 && Math.abs(lon) <= 180 && (lat != 0 || lon != 0) ? Optional.of(new double[]{lat, lon}) : Optional.empty();
        } catch (RestClientException e) {
            throw unavailable(e);
        } catch (NumberFormatException e) {
            return Optional.empty();
        }
    }

    private List<GovSearchHit> hits(int limit, java.util.function.Supplier<List<GovApi.Obj>> call) {
        List<GovApi.Obj> found;
        try {
            found = call.get();
        } catch (RestClientException e) {
            throw unavailable(e);
        }
        List<GovSearchHit> hits = new ArrayList<>();
        for (GovApi.Obj o : found == null ? List.<GovApi.Obj>of() : found) {
            if (o == null || o.id() == null || hits.size() >= limit) {
                continue;
            }
            GovObject model = GovMapper.toModel(o);
            if (memo.size() > 3000) {
                memo.clear();
            }
            memo.put(model.govId(), new Memo(model, Instant.now()));
            hits.add(new GovSearchHit(model.govId(), model.primaryName()));
        }
        return hits;
    }

    @Override
    public Optional<GovObject> fetch(String govId) {
        Memo m = memo.get(govId);
        if (m != null && Duration.between(m.at(), Instant.now()).compareTo(SEARCH_MEMO_TTL) < 0) {
            return Optional.of(m.object());
        }
        try {
            GovApi.Obj o = client.get().uri(b -> b.path("/api/getObject").queryParam("itemId", govId).build())
                    .retrieve().body(GovApi.Obj.class);
            if (o == null || o.id() == null) {
                return Optional.empty();
            }
            return Optional.of(GovMapper.toModel(o));
        } catch (HttpClientErrorException.NotFound e) {
            return Optional.empty();
        } catch (RestClientException e) {
            throw unavailable(e);
        }
    }

    private static GovUnavailableException unavailable(RestClientException e) {
        String detail = e.getMostSpecificCause().getMessage();
        return new GovUnavailableException("Keine verwertbare Antwort vom GOV-Webservice"
                + (detail == null ? "" : " (" + (detail.length() > 160 ? detail.substring(0, 160) + "…" : detail) + ")"), e);
    }
}
