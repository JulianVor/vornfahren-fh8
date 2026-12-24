package de.vornfahren.common.date;

import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Unscharfes genealogisches Datum. Der Originaltext bleibt immer erhalten; zusaetzlich werden
 * ein normalisiertes Intervall [earliest, latest] (in proleptisch-gregorianischen Daten) und die
 * Struktur (Qualifier, Teile) gespeichert. Unverstaendliche Texte werden als PHRASE gefuehrt (parsed=false),
 * ohne dass Information verloren geht.
 *
 * <p>Unterstuetzt deutsche und GEDCOM-Schreibweisen: "12.03.1854", "1854", "um 1854", "vor 1854",
 * "nach 1854", "zwischen 1850 und 1860", "ABT 1854", "BET 1850 AND 1860", "FROM 1850 TO 1860",
 * "12 MAR 1854", "@#DJULIAN@ 5 JAN 1700", "(Phrase)".
 */
public record GenealogicalDate(
        String original,
        DateQualifier qualifier,
        DateCalendar calendar,
        DatePart first,
        DatePart second,
        boolean parsed,
        LocalDate earliest,
        LocalDate latest) {

    /** Ein Datumsteil mit Genauigkeit (Jahr, Jahr+Monat oder vollstaendig). yearAlt = Doppeldatierung "1750/51". */
    public record DatePart(int year, Integer month, Integer day, Integer yearAlt) {
        public enum Precision { YEAR, MONTH, DAY }

        public Precision precision() {
            return day != null ? Precision.DAY : month != null ? Precision.MONTH : Precision.YEAR;
        }
    }

    private static final Map<String, Integer> MONTHS = Map.ofEntries(
            Map.entry("JAN", 1), Map.entry("JANUAR", 1), Map.entry("JANUARY", 1),
            Map.entry("FEB", 2), Map.entry("FEBRUAR", 2), Map.entry("FEBRUARY", 2),
            Map.entry("MAR", 3), Map.entry("MARCH", 3), Map.entry("MÄR", 3), Map.entry("MÄRZ", 3),
            Map.entry("MAERZ", 3), Map.entry("MRZ", 3), Map.entry("MARZ", 3),
            Map.entry("APR", 4), Map.entry("APRIL", 4),
            Map.entry("MAY", 5), Map.entry("MAI", 5),
            Map.entry("JUN", 6), Map.entry("JUNE", 6), Map.entry("JUNI", 6),
            Map.entry("JUL", 7), Map.entry("JULY", 7), Map.entry("JULI", 7),
            Map.entry("AUG", 8), Map.entry("AUGUST", 8),
            Map.entry("SEP", 9), Map.entry("SEPT", 9), Map.entry("SEPTEMBER", 9),
            Map.entry("OCT", 10), Map.entry("OKT", 10), Map.entry("OCTOBER", 10), Map.entry("OKTOBER", 10),
            Map.entry("NOV", 11), Map.entry("NOVEMBER", 11),
            Map.entry("DEC", 12), Map.entry("DEZ", 12), Map.entry("DECEMBER", 12), Map.entry("DEZEMBER", 12));
    private static final String[] GEDCOM_MONTHS =
            {"JAN", "FEB", "MAR", "APR", "MAY", "JUN", "JUL", "AUG", "SEP", "OCT", "NOV", "DEC"};

    private static final Pattern CALENDAR_ESCAPE = Pattern.compile("^@#D([A-Z ]+)@\\s*(.*)$");
    private static final Pattern BETWEEN = Pattern.compile("^(?:BET|BETWEEN|ZWISCHEN)\\s+(.+?)\\s+(?:AND|UND)\\s+(.+)$");
    private static final Pattern FROM_TO = Pattern.compile("^(?:FROM|VON)\\s+(.+?)\\s+(?:TO|BIS)\\s+(.+)$");
    private static final Pattern FROM = Pattern.compile("^(?:FROM|VON|SEIT)\\s+(.+)$");
    private static final Pattern TO = Pattern.compile("^(?:TO|BIS)\\s+(.+)$");
    private static final Pattern ABOUT = Pattern.compile("^(?:ABT|ABOUT|CA|CIRCA|UM|ETWA|UNGEFAEHR|UNGEFÄHR|UNGEF|~)\\.?\\s*(.+)$");
    private static final Pattern CALCULATED = Pattern.compile("^CAL\\.?\\s*(.+)$");
    private static final Pattern ESTIMATED = Pattern.compile("^(?:EST|GESCHÄTZT|GESCHAETZT|GESCH)\\.?\\s*(.+)$");
    private static final Pattern INTERPRETED = Pattern.compile("^INT\\s+(.+?)\\s*(?:\\(.*\\))?$");
    private static final Pattern BEFORE = Pattern.compile("^(?:BEF|BEFORE|VOR|<)\\.?\\s*(.+)$");
    private static final Pattern AFTER = Pattern.compile("^(?:AFT|AFTER|NACH|>)\\.?\\s*(.+)$");

    private static final Pattern DMY_DOT = Pattern.compile("^(\\d{1,2})\\.\\s*(\\d{1,2})\\.\\s*(\\d{3,4})$");
    private static final Pattern MY_DOT = Pattern.compile("^(\\d{1,2})\\.\\s*(\\d{3,4})$");
    private static final Pattern ISO_FULL = Pattern.compile("^(\\d{4})-(\\d{2})-(\\d{2})$");
    private static final Pattern ISO_MONTH = Pattern.compile("^(\\d{4})-(\\d{2})$");
    private static final Pattern D_MON_Y = Pattern.compile("^(\\d{1,2})\\.?\\s+([A-ZÄÖÜ]+)\\.?\\s+(\\d{3,4})$");
    private static final Pattern MON_Y = Pattern.compile("^([A-ZÄÖÜ]+)\\.?\\s+(\\d{3,4})$");
    private static final Pattern YEAR = Pattern.compile("^(\\d{3,4})$");
    private static final Pattern YEAR_DUAL = Pattern.compile("^(\\d{3,4})/(\\d{1,4})$");

    // ------------------------------------------------------------------ Parsing

    /**
     * Parst einen Datumstext. Gibt null bei leerem Text zurueck.
     *
     * @throws InvalidDateException wenn das Format erkannt wurde, die Werte aber ungueltig sind
     */
    public static GenealogicalDate parse(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        String original = text.strip().replaceAll("\\s+", " ");
        String work = original;
        DateCalendar calendar = DateCalendar.GREGORIAN;

        Matcher cal = CALENDAR_ESCAPE.matcher(work.toUpperCase(Locale.ROOT));
        if (cal.matches()) {
            calendar = DateCalendar.fromGedcom(cal.group(1).trim());
            work = work.substring(work.length() - cal.group(2).length()).strip();
            if (!calendar.convertible()) {
                return phrase(original, calendar);
            }
        }
        if (work.startsWith("(") && work.endsWith(")")) {
            return phrase(original, calendar);
        }
        String upper = work.toUpperCase(Locale.ROOT);
        Matcher m;

        if ((m = BETWEEN.matcher(upper)).matches()) {
            return range(original, DateQualifier.BETWEEN, calendar, m.group(1), m.group(2));
        }
        if ((m = FROM_TO.matcher(upper)).matches()) {
            return range(original, DateQualifier.FROM_TO, calendar, m.group(1), m.group(2));
        }
        if ((m = FROM.matcher(upper)).matches()) {
            return single(original, DateQualifier.FROM, calendar, m.group(1));
        }
        if ((m = TO.matcher(upper)).matches()) {
            return single(original, DateQualifier.TO, calendar, m.group(1));
        }
        if ((m = CALCULATED.matcher(upper)).matches()) {
            return single(original, DateQualifier.CALCULATED, calendar, m.group(1));
        }
        if ((m = ESTIMATED.matcher(upper)).matches()) {
            return single(original, DateQualifier.ESTIMATED, calendar, m.group(1));
        }
        if ((m = INTERPRETED.matcher(upper)).matches()) {
            return single(original, DateQualifier.ESTIMATED, calendar, m.group(1));
        }
        if ((m = ABOUT.matcher(upper)).matches()) {
            return single(original, DateQualifier.ABOUT, calendar, m.group(1));
        }
        if ((m = BEFORE.matcher(upper)).matches()) {
            return single(original, DateQualifier.BEFORE, calendar, m.group(1));
        }
        if ((m = AFTER.matcher(upper)).matches()) {
            return single(original, DateQualifier.AFTER, calendar, m.group(1));
        }
        return single(original, DateQualifier.EXACT, calendar, upper);
    }

    /** Unverstaendlicher oder ungueltiger Text, der unveraendert als Phrase erhalten bleibt. */
    public static GenealogicalDate phrase(String original) {
        return phrase(original == null ? null : original.strip(), DateCalendar.GREGORIAN);
    }

    private static GenealogicalDate phrase(String original, DateCalendar calendar) {
        return new GenealogicalDate(original, DateQualifier.PHRASE, calendar, null, null, false, null, null);
    }

    /** Kalender-Escape direkt vor dem Datum, z. B. "ABT @#DJULIAN@ 1430": liefert {Kalender, Rest}. */
    private static Object[] inlineCalendar(String dateText, DateCalendar fallback) {
        Matcher m = CALENDAR_ESCAPE.matcher(dateText.strip());
        if (m.matches()) {
            return new Object[]{DateCalendar.fromGedcom(m.group(1).trim()), m.group(2).strip()};
        }
        return new Object[]{fallback, dateText};
    }

    private static GenealogicalDate single(String original, DateQualifier q, DateCalendar calendar, String rawDateText) {
        Object[] ic = inlineCalendar(rawDateText, calendar);
        DateCalendar cal = (DateCalendar) ic[0];
        String dateText = (String) ic[1];
        if (!cal.convertible()) {
            return phrase(original, cal);
        }
        DatePart part = parsePart(dateText, cal);
        if (part == null) {
            return phrase(original, cal);
        }
        LocalDate[] b = bounds(part, cal);
        LocalDate earliest = b[0];
        LocalDate latest = b[1];
        switch (q) {
            case BEFORE -> {
                latest = earliest == null ? null : earliest.minusDays(1);
                earliest = null;
            }
            case AFTER -> {
                earliest = latest == null ? null : latest.plusDays(1);
                latest = null;
            }
            case FROM -> latest = null;
            case TO -> earliest = null;
            default -> { }
        }
        return new GenealogicalDate(original, q, cal, part, null, true, earliest, latest);
    }

    private static GenealogicalDate range(String original, DateQualifier q, DateCalendar calendar, String rawA, String rawB) {
        Object[] ica = inlineCalendar(rawA, calendar);
        DateCalendar cal = (DateCalendar) ica[0];
        String a = (String) ica[1];
        Object[] icb = inlineCalendar(rawB, cal);
        String b = (String) icb[1];
        if (!cal.convertible() || !((DateCalendar) icb[0]).convertible()) {
            return phrase(original, cal);
        }
        DatePart p1 = parsePart(a, cal);
        DatePart p2 = parsePart(b, cal);
        if (p1 == null || p2 == null) {
            return phrase(original, cal);
        }
        LocalDate[] b1 = bounds(p1, cal);
        LocalDate[] b2 = bounds(p2, cal);
        if (b1[0] != null && b2[1] != null && b1[0].isAfter(b2[1])) {
            throw new InvalidDateException("Der Zeitraum ist ungültig: das erste Datum liegt nach dem zweiten (" + original + ").");
        }
        return new GenealogicalDate(original, q, cal, p1, p2, true, b1[0], b2[1]);
    }

    /** @return DatePart, oder null wenn der Text kein Datum ist. */
    private static DatePart parsePart(String t, DateCalendar cal) {
        t = t.strip();
        Matcher m;
        if ((m = DMY_DOT.matcher(t)).matches()) {
            return validated(int3(m.group(3)), int2(m.group(2)), int2(m.group(1)), null, cal, t);
        }
        if ((m = ISO_FULL.matcher(t)).matches()) {
            return validated(int3(m.group(1)), int2(m.group(2)), int2(m.group(3)), null, cal, t);
        }
        if ((m = D_MON_Y.matcher(t)).matches()) {
            Integer mon = MONTHS.get(m.group(2));
            if (mon == null) {
                return null;
            }
            return validated(int3(m.group(3)), mon, int2(m.group(1)), null, cal, t);
        }
        if ((m = MY_DOT.matcher(t)).matches()) {
            return validated(int3(m.group(2)), int2(m.group(1)), null, null, cal, t);
        }
        if ((m = ISO_MONTH.matcher(t)).matches()) {
            return validated(int3(m.group(1)), int2(m.group(2)), null, null, cal, t);
        }
        if ((m = MON_Y.matcher(t)).matches()) {
            Integer mon = MONTHS.get(m.group(1));
            if (mon == null) {
                return null;
            }
            return validated(int3(m.group(2)), mon, null, null, cal, t);
        }
        if ((m = YEAR_DUAL.matcher(t)).matches()) {
            int y = int3(m.group(1));
            String alt = m.group(2);
            int altFull = alt.length() >= 3 ? Integer.parseInt(alt) : (y / 100) * 100 + Integer.parseInt(alt);
            if (alt.length() < 3 && altFull < y) {
                altFull += 100;
            }
            if (altFull != y + 1) {
                return null;
            }
            return new DatePart(y, null, null, altFull);
        }
        if ((m = YEAR.matcher(t)).matches()) {
            return new DatePart(int3(m.group(1)), null, null, null);
        }
        return null;
    }

    private static int int2(String s) {
        return Integer.parseInt(s);
    }

    private static int int3(String s) {
        return Integer.parseInt(s);
    }

    private static DatePart validated(int y, Integer mon, Integer day, Integer alt, DateCalendar cal, String text) {
        if (mon != null && (mon < 1 || mon > 12)) {
            throw new InvalidDateException("Ungültiger Monat in „" + text + "“.");
        }
        if (day != null) {
            try {
                toLocal(y, mon, day, cal);
            } catch (DateTimeException e) {
                throw new InvalidDateException("Ungültiges Datum „" + text + "“ – diesen Tag gibt es nicht.");
            }
        }
        return new DatePart(y, mon, day, alt);
    }

    private static LocalDate toLocal(int y, int m, int d, DateCalendar cal) {
        if (cal == DateCalendar.JULIAN) {
            return julianToLocal(y, m, d);
        }
        return LocalDate.of(y, m, d);
    }

    private static int julianLength(int y, int m) {
        return switch (m) {
            case 2 -> y % 4 == 0 ? 29 : 28;
            case 4, 6, 9, 11 -> 30;
            default -> 31;
        };
    }

    /** Julianisches Datum -> proleptisch gregorianisches LocalDate (ueber die Julianische Tageszaehlung). */
    private static LocalDate julianToLocal(int y, int m, int d) {
        if (m < 1 || m > 12 || d < 1 || d > julianLength(y, m)) {
            throw new DateTimeException("Ungueltiges julianisches Datum");
        }
        int a = (14 - m) / 12;
        int yy = y + 4800 - a;
        int mm = m + 12 * a - 3;
        long jdn = d + (153L * mm + 2) / 5 + 365L * yy + yy / 4 - 32083;
        return LocalDate.ofEpochDay(jdn - 2440588L);
    }

    private static LocalDate[] bounds(DatePart p, DateCalendar cal) {
        if (!cal.convertible()) {
            return new LocalDate[]{null, null};
        }
        try {
            if (p.day() != null) {
                LocalDate d = toLocal(p.year(), p.month(), p.day(), cal);
                return new LocalDate[]{d, d};
            }
            if (p.month() != null) {
                LocalDate first = toLocal(p.year(), p.month(), 1, cal);
                LocalDate last = cal == DateCalendar.JULIAN
                        ? julianToLocal(p.year(), p.month(), julianLength(p.year(), p.month()))
                        : first.with(TemporalAdjusters.lastDayOfMonth());
                return new LocalDate[]{first, last};
            }
            int endYear = p.yearAlt() != null ? p.yearAlt() : p.year();
            return new LocalDate[]{toLocal(p.year(), 1, 1, cal), toLocal(endYear, 12, 31, cal)};
        } catch (DateTimeException e) {
            throw new InvalidDateException("Ungültiges Datum im Jahr " + p.year() + ".");
        }
    }

    // ------------------------------------------------------------------ Ausgabe

    /** Kanonische GEDCOM-5.5.1-Darstellung (englische Monatskuerzel). Bei unverstandenen Daten als (Phrase). */
    public String toGedcom() {
        if (!parsed) {
            if (original != null && original.startsWith("@#")) {
                return original;
            }
            return original == null ? "" : "(" + original.replace("(", "").replace(")", "") + ")";
        }
        String prefix = calendar == DateCalendar.JULIAN ? "@#DJULIAN@ " : "";
        String a = partToGedcom(first);
        return switch (qualifier) {
            case EXACT -> prefix + a;
            case ABOUT -> "ABT " + prefix + a;
            case CALCULATED -> "CAL " + prefix + a;
            case ESTIMATED -> "EST " + prefix + a;
            case BEFORE -> "BEF " + prefix + a;
            case AFTER -> "AFT " + prefix + a;
            case FROM -> "FROM " + prefix + a;
            case TO -> "TO " + prefix + a;
            case BETWEEN -> "BET " + prefix + a + " AND " + partToGedcom(second);
            case FROM_TO -> "FROM " + prefix + a + " TO " + partToGedcom(second);
            case PHRASE -> "(" + original + ")";
        };
    }

    private static String partToGedcom(DatePart p) {
        StringBuilder sb = new StringBuilder();
        if (p.day() != null) {
            sb.append(p.day()).append(' ');
        }
        if (p.month() != null) {
            sb.append(GEDCOM_MONTHS[p.month() - 1]).append(' ');
        }
        sb.append(p.year());
        if (p.yearAlt() != null) {
            sb.append('/').append(String.format("%02d", p.yearAlt() % 100));
        }
        return sb.toString();
    }

    /** Das fruehestmoegliche Jahr (fuer Suche/Sortierung) oder null. */
    public Integer earliestYear() {
        return earliest == null ? null : earliest.getYear();
    }

    public Integer latestYear() {
        return latest == null ? null : latest.getYear();
    }

    /** Genaue Datumsangabe (ein einzelner Tag)? */
    public boolean isExactDay() {
        return parsed && qualifier == DateQualifier.EXACT && first.precision() == DatePart.Precision.DAY;
    }
}
