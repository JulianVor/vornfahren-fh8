package de.vornfahren.gov;

import de.vornfahren.place.PlaceEnums.AffiliationKind;
import java.util.List;
import java.util.Optional;

/**
 * Port zum Geschichtlichen Ortsverzeichnis (GOV, https://gov.genealogy.net/). Die Anwendung kennt nur
 * dieses Interface und die eigenen Modellklassen; konkrete Adapter uebersetzen das Format des
 * Webservices. Jeder Adapter wirft {@link GovUnavailableException}, wenn der Dienst nicht erreichbar ist.
 */
public interface GovGateway {

    /** false, wenn GOV in der Konfiguration abgeschaltet ist (rein lokaler Betrieb). */
    boolean isEnabled();

    /** Namenssuche; liefert Treffer mit GOV-Kennung und Anzeigename. */
    List<GovSearchHit> search(String name, int limit);

    /** Detailabruf einschliesslich Namen, Typen und Beziehungen zu uebergeordneten Objekten. */
    Optional<GovObject> fetch(String govId);

    /** Namenssuche nur unter Objekten bestimmter Art (lokale Ortstyp-Codes). */
    default List<GovSearchHit> searchTyped(String name, List<String> typeCodes) {
        return List.of();
    }

    /** Objekte mit diesem Namen, die zu einem Objekt namens superName gehoeren (auch mittelbar). */
    default List<GovSearchHit> searchRelated(String superName, String name) {
        return List.of();
    }

    /** Alle Objekte in einem Kartenausschnitt. */
    default List<GovSearchHit> searchArea(double lat0, double lat1, double lon0, double lon1) {
        return List.of();
    }

    /** Lagen {Breite, Laenge} aller Siedlungen und Gemeinden, die laut GOV (irgendwann) zu dem Objekt gehoeren. */
    default List<double[]> memberPositions(String govId) {
        return List.of();
    }

    /** Vom GOV berechnete Lage {Breite, Laenge} auch fuer Objekte ohne eigene Koordinaten. */
    default Optional<double[]> position(String govId) {
        return Optional.empty();
    }

    record GovSearchHit(String govId, String name) {
    }

    /** begin/end sind Datumstexte ("1814", "1937-04-01") oder null (offen/unbekannt). */
    record GovName(String name, String language, String begin, String end) {
    }

    /** typeCode entspricht den lokalen PlaceType-Codes (Zuordnung im Adapter, sonst OTHER). */
    record GovType(String typeCode, String begin, String end) {
    }

    record GovRelation(String parentGovId, AffiliationKind kind, String begin, String end) {
    }

    record GovObject(String govId, List<GovName> names, List<GovType> types, List<GovRelation> relations,
                     Double latitude, Double longitude) {
        public String primaryName() {
            return names.isEmpty() ? govId : names.get(0).name();
        }
    }
}
