package dev.regl;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.time.Duration;
import java.util.List;
import java.util.Random;
import java.util.function.BooleanSupplier;
import java.util.regex.Pattern;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What the shared fixtures cannot hold: that no pattern is slow, long texts, and a check against another engine. */
class RegexTest {

    /** Patterns that keep an engine busy that tries one way after another: for seconds, or for ever. */
    static Stream<Object[]> slowPatterns() {
        return Stream.of(
                new Object[]{"(.*a){12}x", "a".repeat(32), false},
                new Object[]{"^(a+)+$", "a".repeat(40) + "!", false},
                new Object[]{"^(a|b)*$", "ab".repeat(100), true},
                new Object[]{"(?:(?:){2000000000}){2000000000}x", "abc", false},
                new Object[]{"(?:|)".repeat(40) + "x", "abc", false});
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("slowPatterns")
    @DisplayName("a pattern made to be slow is answered within 50 ms, over 1,000 texts too")
    void noPatternIsSlow(String pattern, String text, boolean matches) {
        within50ms(() -> Regex.of(pattern).find(text) == matches);
        List<String> texts = IntStream.range(0, 1000).mapToObj(i -> text + i % 10).toList();
        within50ms(() -> texts.stream().filter(t -> Regex.of(pattern).find(t)).count() == 0);
    }

    @Test
    @DisplayName("a long text takes no deep stack")
    void longText() {
        within50ms(() -> Regex.of("^(a|b)*$").find("ab".repeat(32_768)));
        assertTrue(RuleEvaluators.test(RuleEvaluators.require("languageCode"), "en" + "-abcde".repeat(10_000), null));
    }

    @Test
    @DisplayName("a pattern of groups in groups takes no deep stack")
    void deepPattern() {
        within50ms(() -> Regex.of("(".repeat(500) + ")".repeat(500)).find("a"));
    }

    @Test
    @DisplayName("steps counts what a repeat writes out")
    void steps() {
        assertEquals(0, Regex.of("").steps());
        assertEquals(5, Regex.of("^[a-z]{3}$").steps());
        assertEquals(1024, Regex.of(".{1024}").steps());
        assertEquals(1, Regex.of("(?:(?:){2000000000}){2000000000}x").steps());
    }

    /** The best of five: the first runs before the JVM has compiled anything, any may meet a garbage collection. */
    private static void within50ms(BooleanSupplier right) {
        assertTimeoutPreemptively(Duration.ofSeconds(10), () -> {
            long best = Long.MAX_VALUE;
            for (int i = 0; i < 5; i++) {
                long start = System.nanoTime();
                assertTrue(right.getAsBoolean());
                best = Math.min(best, System.nanoTime() - start);
            }
            assertTrue(best < 50_000_000, "took " + best / 1_000_000 + " ms");
        });
    }

    @Test
    @DisplayName("random patterns answer as java.util.regex does")
    void agreesWithJava() {
        Random random = new Random(1);
        int found = 0;
        for (int i = 0; i < 20_000; i++) {
            String pattern = randomPattern(random, 3);
            // Java's $ also stops before a last line break, and until Java 18 its \b took é for a letter of a word
            Pattern java = Pattern.compile(pattern.replace("$", "\\z").replace("\\b", "(?:(?<=\\w)(?!\\w)|(?<!\\w)(?=\\w))"));
            Regex ours = assertDoesNotThrow(() -> Regex.of(pattern), pattern);
            for (int j = 0; j < 8; j++) {
                String text = randomOf(random, 6, "a", "b", "c", "A", "1", " ", "\n", "-", "_", "é", "😀");
                boolean theirs = java.matcher(text).find();
                assertEquals(theirs, ours.find(text), () -> pattern + " on " + text);
                if (theirs) found++;
            }
        }
        assertTrue(found > 40_000 && found < 120_000, "found " + found + " of 160000");
    }

    /**
     * Left out is where Java alone is odd: it stops a counted repeat at a round that reads nothing,
     * so none here has to do two, and it finds {@code \\B} between the two halves of an emoji.
     */
    private static String randomPattern(Random random, int depth) {
        StringBuilder pattern = new StringBuilder();
        for (int parts = 1 + random.nextInt(4); parts > 0; parts--) {
            pattern.append(depth > 0 && random.nextInt(3) == 0
                    ? randomOf(random, 1, "(", "(?:") + randomPattern(random, depth - 1) + ")"
                    : randomOf(random, 1, "a", "b", "é", "😀", ".", "\\d", "\\D", "\\w", "\\W", "\\s", "\\S", "\\p{L}",
                    "\\P{Lu}", "[ab]", "[^ab]", "[a-c_-]", "[^\\W\\d]", "[é-😀]", "\\b", "^", "$", "\\x61", "\\-"));
            pattern.append(randomOf(random, 1, "", "", "", "", "*", "+", "?", "{0}", "{1,3}", "{0,2}?", "{1,}", "|"));
        }
        return pattern.toString();
    }

    /** One of {@code from}, or with {@code most} above one, up to that many of them. */
    private static String randomOf(Random random, int most, String... from) {
        StringBuilder some = new StringBuilder();
        for (int n = most == 1 ? 1 : random.nextInt(most + 1); n > 0; n--) some.append(from[random.nextInt(from.length)]);
        return some.toString();
    }
}
