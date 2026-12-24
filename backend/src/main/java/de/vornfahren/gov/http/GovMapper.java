package de.vornfahren.gov.http;

import de.vornfahren.gov.GovGateway.GovName;
import de.vornfahren.gov.GovGateway.GovObject;
import de.vornfahren.gov.GovGateway.GovRelation;
import de.vornfahren.gov.GovGateway.GovType;
import de.vornfahren.place.PlaceEnums.AffiliationKind;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Uebersetzt GOV-Objekte in das eigene Modell.
 *
 * <p>Zeitangaben: Der GOV liefert Julianische Tageszahlen mit einer "precision". Die Spezifikation beschreibt deren
 * Bedeutung nicht; in den Daten steht 0 bei Jahresangaben (1. Januar / 31. Dezember) und 2 bei Tagesangaben. Um nie
 * eine genauere Angabe vorzutaeuschen, als der GOV liefert, wird bei precision 0 nur das Jahr, bei 1 Jahr+Monat und erst ab
 * 2 der Tag uebernommen; ohne precision gelten 1.1. (Beginn) bzw. 31.12. (Ende) als Jahresangabe. Eine einzelne
 * "year"-Angabe (ohne Beginn/Ende) bedeutet nicht sicher einen Zeitraum und wird deshalb nicht als Gueltigkeitszeitraum verwendet.
 */
final class GovMapper {

    /** Julianische Tageszahl des 1. Januar 1970. */
    private static final long JD_EPOCH = 2440588L;

    private GovMapper() {
    }

    static GovObject toModel(GovApi.Obj o) {
        List<GovName> names = new ArrayList<>();
        for (GovApi.Property p : nz(o.name())) {
            if (p.value() != null && !p.value().isBlank()) {
                names.add(new GovName(p.value().strip(), language(p.lang()), begin(p.timespan(), p.beginYear()), end(p.timespan(), p.endYear())));
            }
        }
        // deutscher, zeitlich unbegrenzter Name zuerst (dient als Anzeigename)
        names.sort(Comparator.comparing((GovName n) -> !"de".equals(n.language()))
                .thenComparing(n -> n.begin() != null || n.end() != null));

        List<GovType> types = new ArrayList<>();
        for (GovApi.Property p : nz(o.type())) {
            if (p.value() != null) {
                types.add(new GovType(GovTypeMapping.toLocal(p.value()), begin(p.timespan(), p.beginYear()), end(p.timespan(), p.endYear())));
            }
        }
        // aktuell gueltiger Typ zuerst, sonst der juengste
        types.sort(Comparator.comparing((GovType t) -> t.end() != null).thenComparing(GovType::begin, Comparator.nullsLast(Comparator.reverseOrder())));

        List<GovRelation> relations = new ArrayList<>();
        for (GovApi.Relation r : nz(o.partOf())) {
            if (r.ref() != null && !r.ref().isBlank()) {
                relations.add(new GovRelation(r.ref().strip(), AffiliationKind.ADMINISTRATIVE, begin(r.timespan(), r.beginYear()), end(r.timespan(), r.endYear())));
            }
        }
        Double lat = o.position() == null ? null : o.position().lat();
        Double lon = o.position() == null ? null : o.position().lon();
        return new GovObject(o.id(), names, types, relations, lat, lon);
    }

    private static String begin(GovApi.Timespan ts, Integer beginYear) {
        String t = ts == null ? null : timeText(ts.begin(), true);
        return t != null ? t : beginYear == null ? null : String.format("%04d", beginYear);
    }

    private static String end(GovApi.Timespan ts, Integer endYear) {
        String t = ts == null ? null : timeText(ts.end(), false);
        return t != null ? t : endYear == null ? null : String.format("%04d", endYear);
    }

    static String timeText(GovApi.Time t, boolean isBegin) {
        if (t == null || t.jd() == null) {
            return null;
        }
        LocalDate d = LocalDate.ofEpochDay(t.jd() - JD_EPOCH);
        if (d.getYear() < 1) {
            return null;
        }
        Integer precision = t.precision();
        boolean yearOnly;
        boolean monthOnly = false;
        if (precision == null) {
            yearOnly = isBegin ? d.getMonthValue() == 1 && d.getDayOfMonth() == 1 : d.getMonthValue() == 12 && d.getDayOfMonth() == 31;
        } else {
            yearOnly = precision <= 0;
            monthOnly = precision == 1;
        }
        if (yearOnly) {
            return String.format("%04d", d.getYear());
        }
        if (monthOnly) {
            return String.format("%04d-%02d", d.getYear(), d.getMonthValue());
        }
        return d.toString();
    }

    /** ISO-639-2 (z. B. "deu") -> kurze Kennung; Deutsch immer "de". */
    static String language(String lang) {
        if (lang == null || lang.isBlank()) {
            return null;
        }
        String l = lang.strip().toLowerCase(Locale.ROOT);
        return switch (l) {
            case "deu", "ger", "de" -> "de";
            case "eng", "en" -> "en";
            default -> l.length() > 10 ? l.substring(0, 10) : l;
        };
    }

    private static <T> List<T> nz(List<T> l) {
        return l == null ? List.of() : l;
    }
}
