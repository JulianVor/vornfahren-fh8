package de.vornfahren.common.date;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class GenealogicalDateTest {

    @Test
    void exactDayGerman() {
        var d = GenealogicalDate.parse("12.03.1854");
        assertThat(d.parsed()).isTrue();
        assertThat(d.qualifier()).isEqualTo(DateQualifier.EXACT);
        assertThat(d.earliest()).isEqualTo(LocalDate.of(1854, 3, 12));
        assertThat(d.latest()).isEqualTo(LocalDate.of(1854, 3, 12));
        assertThat(d.original()).isEqualTo("12.03.1854");
        assertThat(d.toGedcom()).isEqualTo("12 MAR 1854");
    }

    @Test
    void yearOnlyCoversWholeYear() {
        var d = GenealogicalDate.parse("1854");
        assertThat(d.earliest()).isEqualTo(LocalDate.of(1854, 1, 1));
        assertThat(d.latest()).isEqualTo(LocalDate.of(1854, 12, 31));
        assertThat(d.toGedcom()).isEqualTo("1854");
    }

    @ParameterizedTest
    @CsvSource({"um 1854,ABOUT,ABT 1854", "ca. 1854,ABOUT,ABT 1854", "ABT 1854,ABOUT,ABT 1854", "geschätzt 1854,ESTIMATED,EST 1854",
            "CAL 1854,CALCULATED,CAL 1854"})
    void aboutVariants(String text, DateQualifier q, String gedcom) {
        var d = GenealogicalDate.parse(text);
        assertThat(d.qualifier()).isEqualTo(q);
        assertThat(d.toGedcom()).isEqualTo(gedcom);
        assertThat(d.original()).isEqualTo(text);
        assertThat(d.earliest()).isEqualTo(LocalDate.of(1854, 1, 1));
    }

    @Test
    void beforeAndAfterAreOpenIntervals() {
        var before = GenealogicalDate.parse("vor 1854");
        assertThat(before.qualifier()).isEqualTo(DateQualifier.BEFORE);
        assertThat(before.earliest()).isNull();
        assertThat(before.latest()).isEqualTo(LocalDate.of(1853, 12, 31));
        assertThat(before.toGedcom()).isEqualTo("BEF 1854");

        var after = GenealogicalDate.parse("nach 1854");
        assertThat(after.qualifier()).isEqualTo(DateQualifier.AFTER);
        assertThat(after.earliest()).isEqualTo(LocalDate.of(1855, 1, 1));
        assertThat(after.latest()).isNull();
        assertThat(after.toGedcom()).isEqualTo("AFT 1854");
    }

    @Test
    void between() {
        var d = GenealogicalDate.parse("zwischen 1850 und 1860");
        assertThat(d.qualifier()).isEqualTo(DateQualifier.BETWEEN);
        assertThat(d.earliest()).isEqualTo(LocalDate.of(1850, 1, 1));
        assertThat(d.latest()).isEqualTo(LocalDate.of(1860, 12, 31));
        assertThat(d.toGedcom()).isEqualTo("BET 1850 AND 1860");
        assertThat(GenealogicalDate.parse("BET 1850 AND 1860").toGedcom()).isEqualTo("BET 1850 AND 1860");
    }

    @Test
    void periodsFromTo() {
        var d = GenealogicalDate.parse("FROM 1850 TO 1860");
        assertThat(d.qualifier()).isEqualTo(DateQualifier.FROM_TO);
        assertThat(d.toGedcom()).isEqualTo("FROM 1850 TO 1860");
        assertThat(GenealogicalDate.parse("von 1850 bis 1860").earliest()).isEqualTo(LocalDate.of(1850, 1, 1));
    }

    @Test
    void gedcomMonthYearAndGermanMonthNames() {
        assertThat(GenealogicalDate.parse("MAR 1854").latest()).isEqualTo(LocalDate.of(1854, 3, 31));
        assertThat(GenealogicalDate.parse("12. März 1854").earliest()).isEqualTo(LocalDate.of(1854, 3, 12));
        assertThat(GenealogicalDate.parse("03.1854").earliest()).isEqualTo(LocalDate.of(1854, 3, 1));
        assertThat(GenealogicalDate.parse("1854-06-12").earliest()).isEqualTo(LocalDate.of(1854, 6, 12));
    }

    @Test
    void unparseableTextIsKeptAsPhrase() {
        var d = GenealogicalDate.parse("Anfang des 18. Jahrhunderts");
        assertThat(d.parsed()).isFalse();
        assertThat(d.qualifier()).isEqualTo(DateQualifier.PHRASE);
        assertThat(d.original()).isEqualTo("Anfang des 18. Jahrhunderts");
        assertThat(d.earliest()).isNull();
        assertThat(d.toGedcom()).isEqualTo("(Anfang des 18. Jahrhunderts)");
    }

    @Test
    void invalidValuesAreRejectedWithGermanMessage() {
        assertThatThrownBy(() -> GenealogicalDate.parse("31.02.1854")).isInstanceOf(InvalidDateException.class)
                .hasMessageContaining("gibt es nicht");
        assertThatThrownBy(() -> GenealogicalDate.parse("12.13.1854")).isInstanceOf(InvalidDateException.class);
        assertThatThrownBy(() -> GenealogicalDate.parse("zwischen 1860 und 1850")).isInstanceOf(InvalidDateException.class)
                .hasMessageContaining("Zeitraum");
    }

    @Test
    void blankIsNull() {
        assertThat(GenealogicalDate.parse("  ")).isNull();
        assertThat(GenealogicalDate.parse(null)).isNull();
    }

    @Test
    void julianCalendarIsConvertedToGregorianInterval() {
        var d = GenealogicalDate.parse("@#DJULIAN@ 5 JAN 1700");
        assertThat(d.calendar()).isEqualTo(DateCalendar.JULIAN);
        // 1700: Julianischer Kalender liegt 10 Tage hinter dem gregorianischen
        assertThat(d.earliest()).isEqualTo(LocalDate.of(1700, 1, 15));
        assertThat(d.toGedcom()).isEqualTo("@#DJULIAN@ 5 JAN 1700");
    }

    @Test
    void julianLeapDay1700Exists() {
        var d = GenealogicalDate.parse("@#DJULIAN@ 29 FEB 1700");
        assertThat(d.earliest()).isEqualTo(LocalDate.of(1700, 3, 11));
    }

    @Test
    void dualDatingIsPreserved() {
        var d = GenealogicalDate.parse("1750/51");
        assertThat(d.parsed()).isTrue();
        assertThat(d.toGedcom()).isEqualTo("1750/51");
        assertThat(d.latest()).isEqualTo(LocalDate.of(1751, 12, 31));
    }

    @Test
    void roundTripOfCanonicalGedcom() {
        for (String s : new String[]{"25 MAY 1995", "ABT 1854", "BEF 1700", "AFT MAR 1700", "BET 1 JAN 1850 AND 31 DEC 1860", "1854"}) {
            assertThat(GenealogicalDate.parse(s).toGedcom()).isEqualTo(s);
        }
    }

    @Test
    void periodStatusUsesUncertaintyOfBoundaries() {
        // Koenigreich Hannover: Beginn 1814, Ende 1866 (nur Jahr bekannt)
        var p = FuzzyPeriod.of("1814", "1866");
        assertThat(p.statusAt(LocalDate.of(1854, 6, 12), LocalDate.of(1854, 6, 12))).isEqualTo(PeriodStatus.CERTAIN);
        assertThat(p.statusAt(LocalDate.of(1866, 6, 1), LocalDate.of(1866, 6, 1))).isEqualTo(PeriodStatus.POSSIBLE);
        assertThat(p.statusAt(LocalDate.of(1814, 6, 1), LocalDate.of(1814, 6, 1))).isEqualTo(PeriodStatus.POSSIBLE);
        assertThat(p.statusAt(LocalDate.of(1867, 1, 1), LocalDate.of(1867, 1, 1))).isEqualTo(PeriodStatus.NONE);
        assertThat(p.statusAt(LocalDate.of(1800, 1, 1), LocalDate.of(1800, 12, 31))).isEqualTo(PeriodStatus.NONE);
    }

    @Test
    void openEndedPeriodAndExactBoundary() {
        var hamburg = FuzzyPeriod.of("1937-04-01", null);
        assertThat(hamburg.statusAt(LocalDate.of(1937, 4, 1), LocalDate.of(1937, 4, 1))).isEqualTo(PeriodStatus.CERTAIN);
        assertThat(hamburg.statusAt(LocalDate.of(1937, 3, 31), LocalDate.of(1937, 3, 31))).isEqualTo(PeriodStatus.NONE);
        // Ein Anfragejahr, das den Stichtag ueberdeckt, ist nur moeglich
        assertThat(hamburg.statusAt(LocalDate.of(1937, 1, 1), LocalDate.of(1937, 12, 31))).isEqualTo(PeriodStatus.POSSIBLE);
        assertThat(FuzzyPeriod.of(null, null).statusAt(LocalDate.of(1500, 1, 1), LocalDate.of(1500, 1, 1))).isEqualTo(PeriodStatus.CERTAIN);
    }

    @Test
    void periodRejectsPhrases() {
        assertThatThrownBy(() -> FuzzyPeriod.of("irgendwann", null)).isInstanceOf(InvalidDateException.class);
    }
}
