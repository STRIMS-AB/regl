package dev.regl;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoField;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The ISO date-time form reads a fraction of a second; every other pattern reads exactly its
 * tokens. The verdicts themselves are shared fixtures ({@code conformance/cases.json}, which
 * regl-ts runs too); this covers what a fixture cannot: the message, the value read, and the
 * transform. regl-ts mirrors it in {@code test/temporal.ts}.
 */
class TemporalFormatsTest {

    private static final String ISO = TemporalFormats.ISO_DATETIME_FORM;

    @Test
    @DisplayName("the ISO date-time form takes a fraction of one to nine digits after its seconds")
    void isoDateTimeFormTakesAFraction() {
        assertEquals("YYYY-MM-DDTHH:mm:ssZ", ISO);
        for (String at : new String[]{"2026-11-30T09:15:00Z", "2026-11-30T09:15:00.000Z", "2026-11-30T09:15:00.2Z",
                "2026-11-30T09:15:00.123456Z", "2026-11-30T09:15:00.123456789Z"}) {
            assertTrue(TemporalFormats.matchesPattern(ISO, at), at);
            assertTrue(new Rule(RuleType.DATE_FORMAT, ISO).validate("at", at).isValid(), at);
        }
        for (String other : new String[]{"2026-11-30T09:15:00.Z", "2026-11-30T09:15:00.1234567890Z",
                "2026-11-30T09:15:00.250+01:00", "2026-11-30T09:15:00.250", "2026-11-30T09:15.250Z",
                "2026-13-40T09:15:00.250Z", "2026-11-30T25:15:00.250Z", "2026-11-30T09:15:00+01:00",
                "2026-11-30 09:15:00.250Z"}) {
            assertFalse(TemporalFormats.matchesPattern(ISO, other), other);
        }
    }

    @Test
    @DisplayName("a refusal quotes the value as it was sent and the pattern as it was declared")
    void theMessageIsUnchanged() {
        ValidationResult result = new Rule(RuleType.DATE_FORMAT, ISO).validate("at", "2026-11-30T09:15:00.250+01:00");
        assertEquals(1, result.errors().size());
        assertEquals("Value '2026-11-30T09:15:00.250+01:00' does not match date format 'YYYY-MM-DDTHH:mm:ssZ'.",
                result.errors().get(0).message());

        ValidationResult time = new Rule(RuleType.DATE_FORMAT, "HH:mm:ss").validate("opens", "09:15:00.250");
        assertEquals("Value '09:15:00.250' does not match date format 'HH:mm:ss'.", time.errors().get(0).message());
    }

    @Test
    @DisplayName("a time and a date take no fraction")
    void noFractionElsewhere() {
        assertTrue(TemporalFormats.matchesPattern("HH:mm:ss", "09:15:00"));
        assertFalse(TemporalFormats.matchesPattern("HH:mm:ss", "09:15:00.250"));
        assertTrue(TemporalFormats.matchesPattern("YYYY-MM-DD", "2026-11-30"));
        assertFalse(TemporalFormats.matchesPattern("YYYY-MM-DD", "2026-11-30.250"));
        assertFalse(TemporalFormats.matchesPattern("YYYY-MM-DD", "2026-11-30T09:15:00.250Z"));
        // Only the ISO form: the same tokens in another pattern read to the second
        assertTrue(TemporalFormats.matchesPattern("YYYY-MM-DD HH:mm:ss", "2026-11-30 09:15:00"));
        assertFalse(TemporalFormats.matchesPattern("YYYY-MM-DD HH:mm:ss", "2026-11-30 09:15:00.250"));
        assertFalse(TemporalFormats.matchesPattern("YYYY-MM-DDTHH:mm:ss", "2026-11-30T09:15:00.250"));
    }

    @Test
    @DisplayName("parse reads the fraction, and a blank pattern is the ISO date-time form")
    void parseReadsTheFraction() {
        LocalDateTime read = LocalDateTime.from(TemporalFormats.parse(ISO, "2026-11-30T09:15:00.250Z"));
        assertEquals(LocalDateTime.of(2026, 11, 30, 9, 15, 0, 250_000_000), read);
        assertEquals(123_456_789, TemporalFormats.parse("", "2026-11-30T09:15:00.123456789Z").get(ChronoField.NANO_OF_SECOND));
        assertEquals(LocalDateTime.of(2026, 11, 30, 9, 15), LocalDateTime.from(TemporalFormats.parse(null, "2026-11-30T09:15:00Z")));
        assertThrows(DateTimeParseException.class, () -> TemporalFormats.parse(ISO, "2026-11-30T09:15:00.Z"));
        assertThrows(DateTimeParseException.class, () -> TemporalFormats.parse("HH:mm:ss", "09:15:00.250"));
    }

    @Test
    @DisplayName("the form is written to the second")
    void writtenToTheSecond() {
        assertEquals("uuuu-MM-dd'T'HH:mm:ss'Z'", TemporalFormats.tokenToJavaPattern(ISO));
        assertEquals("2026-11-30T09:15:00Z",
                TemporalFormats.formatterFor(ISO).format(LocalDateTime.of(2026, 11, 30, 9, 15, 0, 250_000_000)));
    }

    @Test
    @DisplayName("formatDate reads a value with a fraction and writes it to the second")
    void formatDateReadsAFraction() {
        Transform fromIso = new Transform(TransformType.FORMAT_DATE, "");
        assertEquals("2026-11-30T09:15:00Z", Transforms.apply("2026-11-30T09:15:00.250Z", fromIso));
        assertEquals("2026-11-30", Transforms.apply("2026-11-30T09:15:00.250Z", fromIso, null, "YYYY-MM-DD"));
        assertEquals("30/11/2026 09:15:00", Transforms.apply("2026-11-30T09:15:00.123456789Z", fromIso, null, "DD/MM/YYYY HH:mm:ss"));
        assertEquals("2026-11-30", Transforms.apply("2026-11-30T09:15:00Z", fromIso, null, "YYYY-MM-DD"));
        // What is not in the form is left as it came
        assertEquals("2026-11-30T09:15:00.Z", Transforms.apply("2026-11-30T09:15:00.Z", fromIso, null, "YYYY-MM-DD"));
        assertEquals("30/11/2026", Transforms.apply("2026-11-30", new Transform(TransformType.FORMAT_DATE, "YYYY-MM-DD"), null, "DD/MM/YYYY"));
        assertEquals("1.2.2026", Transforms.apply("1.2.2026", new Transform(TransformType.FORMAT_DATE, "DD.MM.YYYY"), null, "YYYY-MM-DD"));
    }

    @Test
    @DisplayName("a format has at most 100 characters, and only the ones used last are kept")
    void formatsAreShortAndFew() {
        String longest = "YYYY" + "-".repeat(TemporalFormats.MAX_LENGTH - 4);
        assertTrue(TemporalFormats.matchesPattern(longest, longest.replace("YYYY", "2026")));
        assertFalse(TemporalFormats.matchesPattern(longest + "-", longest.replace("YYYY", "2026") + "-"));
        assertEquals("The date format is longer than 100 characters", assertThrows(IllegalArgumentException.class,
                () -> TemporalFormats.formatterFor(longest + "-")).getMessage());
        String value = "2026" + "-".repeat(TemporalFormats.MAX_LENGTH - 3);
        assertEquals(value, Transforms.apply(value, new Transform(TransformType.FORMAT_DATE, longest + "-"), null, "YYYY"));

        for (int i = 0; i < 1_000; i++) TemporalFormats.matchesPattern("YYYY " + i, "2026 " + i);
        assertEquals(TemporalFormats.CACHE_SIZE, TemporalFormats.CACHE.size());
    }
}
