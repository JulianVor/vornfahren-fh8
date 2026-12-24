package de.vornfahren.gov.http;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.util.List;

/**
 * Antwortformat des GOV-Webservices (https://gov.genealogy.net/api, OpenAPI-Spezifikation "GovObject").
 * Nur die verwendeten Felder; alles andere wird ignoriert.
 */
final class GovApi {
    private GovApi() {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Obj(String id, Position position, List<Property> name, List<Property> type, List<Relation> partOf) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Position(Double lat, Double lon) {
    }

    /** Name oder Typ mit optionalem Zeitraum. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    record Property(String value, String lang, Integer beginYear, Integer endYear, Integer year, Timespan timespan) {
    }

    /** Beziehung zu einem anderen Objekt (hier: "part-of", also uebergeordnetes Objekt) mit optionalem Zeitraum. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    record Relation(String ref, Integer beginYear, Integer endYear, Integer year, Timespan timespan) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Timespan(Time begin, Time end) {
    }

    /** jd = Julianische Tageszahl; precision laut Spezifikation nicht beschrieben (beobachtet: 0 = Jahr, 2 = Tag). */
    @JsonIgnoreProperties(ignoreUnknown = true)
    record Time(Integer jd, Integer precision) {
    }
}
