package de.vornfahren.gov.http;

import java.util.HashMap;
import java.util.Map;

/**
 * Abbildung der GOV-Objekttypen (numerische Kennung, Liste: https://gov.genealogy.net/type/list, abgerufen am
 * 24.11.2026, 284 Typen) auf die lokalen Ortstypen. Nicht aufgefuehrte Typen (Gebaeude, Gerichte, Kirchenorganisation,
 * Flurnamen, veraltete Eintraege ...) werden zu OTHER - es wird nichts geraten.
 */
final class GovTypeMapping {

    private static final Map<Integer, String> MAP = new HashMap<>();

    static {
        put("COUNTRY", 50, 56, 58, 71, 72, 130, 160, 265);                     // Staat, Republik, Staatenbund, Bundesstaat, ...
        put("KINGDOM", 31, 33, 61, 214);                                       // Koenigreich, Kurfuerstentum, Grossherzogtum, Kaiserreich
        put("STATE", 7, 16, 20, 22, 23, 34, 60, 62, 128);                      // Bundesland, Freistaat, Grafschaft, Herzogtum, Land, Fuerstentum, ...
        put("PROVINCE", 10, 38, 45, 59, 86, 133, 137, 168);                    // Provinz, Departement, Oblast, Wojewodschaft, Region
        put("GOVERNMENT_REGION", 5, 46, 73, 138, 201, 270);                    // Regierungsbezirk, Landdrostei, Bezirk
        put("DISTRICT", 1, 2, 25, 32, 36, 37, 53, 57, 78, 99, 100, 110, 134, 135, 146, 175, 207, 222, 266);   // Amt, Kreis, Landkreis, Kanton, ...
        put("MUNICIPALITY", 18, 48, 85, 94, 97, 122, 127, 136, 140, 143, 145, 163, 169, 180, 257, 275);       // Gemeinde, Samtgemeinde, Markt, ...
        put("TOWN", 14, 51, 83, 93, 95, 150, 218, 233, 258, 271, 272, 273);    // Stadt, Reichsstadt, kreisfreie Stadt, Flecken
        put("VILLAGE", 4, 55, 65, 66, 69, 144);                                // Dorf, Pfarrdorf, Kirchdorf, Weiler, Bauerschaft, Ortschaft
        put("LOCALITY", 24, 39, 40, 52, 54, 64, 120, 121, 129, 158, 247, 262, 280);   // Ort, Ortsteil, Stadtteil, Wohnplatz, Siedlung, Hof, ...
        put("PARISH", 29, 41, 42, 43, 44, 92, 12);                             // Kirchspiel, Pfarrei, Kirchengemeinde
        // Typgruppen "Kirche" bzw. "Gericht" der GOV-Typenliste: kein lokaler Ortstyp, aber fuer die Einordnung von Beziehungen noetig
        put("CHURCH", 6, 9, 11, 13, 26, 27, 28, 30, 35, 49, 91, 96, 124, 153, 155, 206, 210, 219, 243, 244, 245, 249, 250, 253, 260, 263, 279, 282);
        put("COURT", 3, 19, 70, 105, 114, 151, 154, 198, 202, 228);
    }

    private GovTypeMapping() {
    }

    private static void put(String code, int... ids) {
        for (int id : ids) {
            MAP.put(id, code);
        }
    }

    /** GOV-Typnummern zu den genannten lokalen Codes, kommagetrennt (Format der GOV-Abfragen). */
    static String govIds(String... codes) {
        var wanted = java.util.Set.of(codes);
        return MAP.entrySet().stream().filter(e -> wanted.contains(e.getValue())).map(Map.Entry::getKey).sorted()
                .map(String::valueOf).collect(java.util.stream.Collectors.joining(","));
    }

    /** @return lokaler Ortstyp-Code, OTHER bei unbekannter oder nicht abbildbarer Kennung */
    static String toLocal(String govTypeValue) {
        try {
            return MAP.getOrDefault(Integer.parseInt(govTypeValue.strip()), "OTHER");
        } catch (NumberFormatException e) {
            return "OTHER";
        }
    }
}
