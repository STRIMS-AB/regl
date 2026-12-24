package dev.regl;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The regular expression of a {@code pattern} rule.
 *
 * <p>A schema may come from anyone, and so may its patterns. {@code java.util.regex} and
 * JavaScript's {@code RegExp} try one way through a pattern after another, and some patterns
 * have more ways than any computer can try. This matcher follows every way at the same time:
 * it reads each character of the text once, and takes each step of the pattern at most once
 * per character. A pattern has at most {@link #MAX_STEPS} steps, so none is slow.
 *
 * <p>A pattern matches when it matches anywhere in the text, as {@code RegExp.test} does.
 * {@code ^} is the start of the text and {@code $} its very end. The rest is what most
 * languages share: characters, {@code .}, classes, {@code \d \w \s \b \p{L}}, groups, {@code |}
 * and the repeats {@code * + ? {n,m}}. Looking ahead or behind, referring back to a group and
 * flags are refused, in words. The TypeScript engine holds the same matcher
 * ({@code regex.ts}), so both take the same patterns and give the same answers.
 */
public final class Regex {

    /** The longest pattern, in characters. */
    public static final int MAX_LENGTH = 1000;

    /**
     * The most steps in a pattern. A step is a character or a class to read, or a choice between
     * two ways on; a repeat is written out, so {@code [a-z]{3}} is three.
     */
    public static final int MAX_STEPS = 1024;

    private static final int CACHE_SIZE = 256;
    private static final Map<String, Regex> CACHE = Collections.synchronizedMap(
            new LinkedHashMap<>(16, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, Regex> eldest) {
                    return size() > CACHE_SIZE;
                }
            });

    private enum Kind {
        /** Reads one character of the step's set. */
        READ,
        /** Goes on both to the next step and {@code to} steps further. */
        FORK,
        /** Goes on {@code to} steps further. */
        JUMP,
        /** Goes on at the start of the text only. */
        START,
        /** Goes on at the end of the text only. */
        END,
        /** Goes on where a word begins or ends. */
        EDGE,
        /** Goes on where no word begins or ends. */
        NO_EDGE,
        /** The pattern matches. */
        FOUND
    }

    private record Step(Kind kind, int to, Characters set) {
        static Step of(Kind kind) {
            return new Step(kind, 0, null);
        }

        static Step fork(int to) {
            return new Step(Kind.FORK, to, null);
        }

        static Step jump(int to) {
            return new Step(Kind.JUMP, to, null);
        }

        static Step read(Characters set) {
            return new Step(Kind.READ, 0, set);
        }
    }

    private final Step[] steps;

    private Regex(String pattern) {
        steps = new Parser(pattern).parse();
    }

    /**
     * The pattern, ready to use. The last ones used are kept, so a rule over a long list parses
     * its pattern once.
     *
     * @throws IllegalArgumentException when the pattern cannot be used, saying why
     */
    public static Regex of(String pattern) {
        Regex regex = CACHE.get(pattern);
        if (regex == null) CACHE.put(pattern, regex = new Regex(pattern)); // nobody waits while it is parsed
        return regex;
    }

    /** How many steps the pattern has: the most that one character of a text takes. */
    public int steps() {
        return steps.length - 1;
    }

    /** Whether the pattern matches anywhere in {@code text}. */
    public boolean find(String text) {
        int[] todo = new int[steps.length + 1]; // the steps to take before the next character is read
        int[] taken = new int[steps.length];    // the place in the text each was last taken at, plus one
        int[] reading = new int[steps.length];  // the steps that wait for the next character
        boolean onlyAtStart = steps[0].kind == Kind.START;
        int left = 0;
        for (int at = 0; ; ) {
            if (at == 0 || !onlyAtStart) todo[left++] = 0;
            int waiting = 0;
            while (left > 0) {
                int i = todo[--left];
                if (taken[i] == at + 1) continue;
                taken[i] = at + 1;
                boolean on = false;
                switch (steps[i].kind) {
                    case READ -> reading[waiting++] = i;
                    case FORK -> {
                        todo[left++] = i + steps[i].to;
                        on = true;
                    }
                    case JUMP -> todo[left++] = i + steps[i].to;
                    case START -> on = at == 0;
                    case END -> on = at == text.length();
                    case EDGE -> on = edge(text, at);
                    case NO_EDGE -> on = !edge(text, at);
                    case FOUND -> {
                        return true;
                    }
                }
                if (on) todo[left++] = i + 1;
            }
            if (at == text.length() || waiting == 0 && onlyAtStart) return false;
            int c = text.codePointAt(at);
            at += Character.charCount(c);
            while (waiting > 0) {
                int i = reading[--waiting];
                if (steps[i].set.has(c)) todo[left++] = i + 1;
            }
        }
    }

    /** Whether a word begins or ends at {@code at}. */
    private static boolean edge(String text, int at) {
        return (at > 0 && Characters.WORD.has(text.charAt(at - 1)))
                != (at < text.length() && Characters.WORD.has(text.charAt(at)));
    }

    /** A set of characters: ranges of them and categories of Unicode, or all but those. */
    private static final class Characters {
        private static final int[] DIGITS = {'0', '9'};
        private static final int[] WORDS = {'0', '9', 'A', 'Z', '_', '_', 'a', 'z'};
        private static final int[] SPACES = {'\t', '\r', ' ', ' '};
        private static final int[] LINE_ENDS = {'\n', '\n', '\r', '\r', 0x85, 0x85, 0x2028, 0x2029};
        /** Unicode's general categories, each at the number {@link Character#getType(int)} gives it. */
        private static final String[] CATEGORIES = ("Cn Lu Ll Lt Lm Lo Mn Me Mc Nd Nl No Zs Zl Zp Cc Cf "
                + "- Co Cs Pd Ps Pe Pc Po Sm Sc Sk So Pi Pf").split(" ");

        static final Characters WORD = new Characters().add(WORDS).done(false);
        static final Characters NO_LINE_END = new Characters().add(LINE_ENDS).done(true);

        private List<int[]> ranges = new ArrayList<>();
        private int categories;
        private boolean allBut;
        /** Where the ranges begin and end, in order: a character past an odd number of these is in one. */
        private int[] turns;

        static Characters one(int c) {
            return new Characters().add(c, c).done(false);
        }

        /** Adds ranges, each its first and its last character. */
        Characters add(int... fromTo) {
            for (int i = 0; i < fromTo.length; i += 2) ranges.add(new int[]{fromTo[i], fromTo[i + 1]});
            return this;
        }

        /** Adds all but these ranges, which are in order. */
        void addAllBut(int... fromTo) {
            int from = 0;
            for (int i = 0; i < fromTo.length; i += 2) {
                add(from, fromTo[i] - 1);
                from = fromTo[i + 1] + 1;
            }
            add(from, Character.MAX_CODE_POINT);
        }

        /** Adds a category or all but it: {@code Lu}, or {@code L} for every kind of letter. False when there is none. */
        boolean addCategory(String name, boolean allButIt) {
            if (!name.matches("[A-Z][a-z]?")) return false;
            int found = 0;
            for (int i = 0; i < CATEGORIES.length; i++) {
                if (CATEGORIES[i].startsWith(name)) found |= 1 << i;
            }
            categories |= allButIt ? ~found : found;
            return found != 0;
        }

        boolean isEmpty() {
            return ranges.isEmpty() && categories == 0;
        }

        /** Closes the set: it holds what was added, or all but that. */
        Characters done(boolean allBut) {
            this.allBut = allBut;
            ranges.sort(Comparator.comparingInt(range -> range[0]));
            turns = new int[2 * ranges.size()];
            int n = 0;
            for (int[] range : ranges) {
                if (n > 0 && range[0] <= turns[n - 1]) {
                    turns[n - 1] = Math.max(turns[n - 1], range[1] + 1);
                } else {
                    turns[n++] = range[0];
                    turns[n++] = range[1] + 1;
                }
            }
            turns = Arrays.copyOf(turns, n);
            ranges = null;
            return this;
        }

        boolean has(int c) {
            int passed = 0;
            int end = turns.length;
            while (passed < end) {
                int middle = (passed + end) >>> 1;
                if (turns[middle] <= c) passed = middle + 1;
                else end = middle;
            }
            return ((passed & 1) == 1 || (categories >>> Character.getType(c) & 1) == 1) != allBut;
        }
    }

    /** A group being parsed: its branches, the parts between {@code |}, the last one still growing. */
    private static final class Group {
        final int start;
        final List<List<Step>> branches = new ArrayList<>();

        Group(int start) {
            this.start = start;
            branches.add(new ArrayList<>());
        }

        List<Step> branch() {
            return branches.get(branches.size() - 1);
        }

        /** The branches in one list: before each but the last a fork to the next one, after it a jump to the end. */
        List<Step> steps() {
            int end = -2;
            for (List<Step> branch : branches) end += branch.size() + 2;
            List<Step> all = new ArrayList<>();
            for (List<Step> branch : branches) {
                boolean last = all.size() + branch.size() == end;
                if (!last) all.add(Step.fork(branch.size() + 2));
                all.addAll(branch);
                if (!last) all.add(Step.jump(end - all.size()));
            }
            return all;
        }
    }

    /** Turns a pattern into its steps, or refuses it in words. */
    private static final class Parser {
        private static final Pattern GROUP = Pattern.compile(":|<[A-Za-z][A-Za-z0-9_]*>|(<?[=!])");
        private static final Pattern COUNT = Pattern.compile("\\{([0-9]+)(?:(,)([0-9]*))?}");
        private static final int ENDLESS = Integer.MAX_VALUE;

        private final String pattern;
        private int at;

        Parser(String pattern) {
            this.pattern = pattern;
        }

        /** The groups around the one being parsed are kept in a list, so a deep pattern takes no deep stack. */
        Step[] parse() {
            if (pattern.length() > MAX_LENGTH) {
                throw new IllegalArgumentException("The pattern is longer than " + MAX_LENGTH + " characters");
            }
            Deque<Group> around = new ArrayDeque<>();
            Group group = new Group(0);
            while (at < pattern.length()) {
                int start = at;
                int c = take();
                if (c == '(') {
                    groupHead(start);
                    around.push(group);
                    group = new Group(start);
                } else if (c == '|') {
                    group.branches.add(new ArrayList<>());
                } else {
                    List<Step> one;
                    if (c == ')') {
                        if (around.isEmpty()) throw refused("has a ) that closes nothing", start);
                        one = sized(group.steps());
                        group = around.pop();
                    } else {
                        one = List.of(single(c, start));
                    }
                    group.branch().addAll(repeated(one));
                    sized(group.branch());
                }
            }
            if (!around.isEmpty()) throw refused("has a ( that is never closed", group.start);
            List<Step> all = sized(group.steps());
            all.add(Step.of(Kind.FOUND));
            return all.toArray(Step[]::new);
        }

        /** Moves past what a group may start with after its {@code (}. */
        private void groupHead(int start) {
            if (!next('?')) return;
            Matcher head = GROUP.matcher(pattern).region(at, pattern.length());
            if (!head.lookingAt()) {
                if (at < pattern.length()) take();
                throw refused("can only group with ( ), (?: ) and (?<name> ), not with "
                        + pattern.substring(start, at), start);
            }
            if (head.group(1) != null) throw refused("cannot look ahead or behind", start);
            at = head.end();
        }

        /** The step for what starts with {@code c}, a group aside. */
        private Step single(int c, int start) {
            switch (c) {
                case '^':
                    return Step.of(Kind.START);
                case '$':
                    return Step.of(Kind.END);
                case '.':
                    return Step.read(Characters.NO_LINE_END);
                case '[':
                    return Step.read(set(start));
                case '*', '+', '?':
                    throw refused("has nothing to repeat before " + (char) c, start);
                case '{':
                    throw refused("has a { that counts nothing: write \\{ for the character", start);
                case '\\':
                    if (next('b')) return Step.of(Kind.EDGE);
                    if (next('B')) return Step.of(Kind.NO_EDGE);
                    Characters set = new Characters();
                    int escaped = escaped(set, start);
                    return Step.read(escaped < 0 ? set.done(false) : Characters.one(escaped));
                default:
                    return Step.read(Characters.one(c));
            }
        }

        /** Writes out the repeat that follows {@code one}, if there is one. */
        private List<Step> repeated(List<Step> one) {
            int start = at;
            int least = 0;
            int most = ENDLESS;
            Matcher count = COUNT.matcher(pattern).region(at, pattern.length());
            if (count.lookingAt()) {
                at = count.end();
                least = number(count.group(1));
                most = count.group(2) == null ? least : count.group(3).isEmpty() ? ENDLESS : number(count.group(3));
                if (most < least) throw refused("has a repeat that ends before it starts: " + count.group(), start);
            } else if (next('+')) {
                least = 1;
            } else if (next('?')) {
                most = 1;
            } else if (!next('*')) {
                return one;
            }
            next('?'); // "as few times as possible" makes no difference to whether there is a match
            if (at < pattern.length() && "*+?{".indexOf(pattern.charAt(at)) >= 0) {
                throw refused("repeats a repeat: put the first one in (?: )", at);
            }
            if (one.isEmpty()) return one; // nothing, however often
            List<Step> all = new ArrayList<>();
            if (most == ENDLESS) {
                if (least == 0) all.add(Step.fork(one.size() + 2));
                for (int i = 0; i < Math.max(least, 1); i++) sized(all).addAll(one);
                all.add(Step.fork(-one.size()));
            } else {
                for (int i = 0; i < most; i++) {
                    if (i >= least) all.add(Step.fork((most - i) * (one.size() + 1)));
                    sized(all).addAll(one);
                }
            }
            return all;
        }

        private static int number(String digits) {
            return digits.length() > 6 ? 1_000_000 : Integer.parseInt(digits);
        }

        /** Parses a class, from after its {@code [}. */
        private Characters set(int start) {
            Characters set = new Characters();
            boolean allBut = next('^');
            while (!next(']')) {
                int here = at;
                int from = member(set, start);
                if (from < 0) continue;
                int to = from;
                if (at + 1 < pattern.length() && pattern.charAt(at) == '-' && pattern.charAt(at + 1) != ']') {
                    at++;
                    to = member(set, start);
                    if (to < from) throw refused("has a range that does not go up: " + pattern.substring(here, at), here);
                }
                set.add(from, to);
            }
            if (set.isEmpty()) throw refused("has an empty [ ]: write \\] for the character", start);
            return set.done(allBut);
        }

        /** One character of a class, or -1 for several, added to {@code set}. */
        private int member(Characters set, int start) {
            if (at == pattern.length()) throw refused("has a [ that is never closed", start);
            int here = at;
            int c = take();
            if (c == '[') throw refused("has a [ inside [ ]: write \\[ for the character", here);
            if (c == '&' && next('&')) throw refused("has && inside [ ]: write one & for the character", here);
            return c == '\\' ? escaped(set, here) : c;
        }

        /** What a backslash and the next character stand for: a character, or -1 for several, added to {@code set}. */
        private int escaped(Characters set, int start) {
            if (at == pattern.length()) throw refused("ends with a lone \\", start);
            int c = take();
            switch (c) {
                case 'd' -> set.add(Characters.DIGITS);
                case 'D' -> set.addAllBut(Characters.DIGITS);
                case 'w' -> set.add(Characters.WORDS);
                case 'W' -> set.addAllBut(Characters.WORDS);
                case 's' -> set.add(Characters.SPACES);
                case 'S' -> set.addAllBut(Characters.SPACES);
                case 'p', 'P' -> {
                    int end = pattern.indexOf('}', at);
                    if (!next('{') || end < 0 || !set.addCategory(pattern.substring(at, end), c == 'P')) {
                        throw refused("names no category of Unicode after \\" + (char) c + ": use one like {L}, {Lu} or {Nd}", start);
                    }
                    at = end + 1;
                }
                case 't' -> {
                    return '\t';
                }
                case 'n' -> {
                    return '\n';
                }
                case 'r' -> {
                    return '\r';
                }
                case 'f' -> {
                    return '\f';
                }
                case 'x' -> {
                    return hexadecimal(2, start);
                }
                case 'u' -> {
                    return hexadecimal(4, start);
                }
                default -> {
                    if (c >= '1' && c <= '9' || c == 'k') throw refused("cannot refer back to a group", start);
                    if (c < 128 && Character.isLetterOrDigit(c)) throw refused("has an unknown \\" + (char) c, start);
                    return c;
                }
            }
            return -1;
        }

        private int hexadecimal(int digits, int start) {
            String code = pattern.substring(at, Math.min(at + digits, pattern.length()));
            if (!code.matches("[0-9A-Fa-f]{" + digits + "}")) {
                throw refused("needs " + digits + " hexadecimal digits after " + pattern.substring(start, at), start);
            }
            at += digits;
            int c = Integer.parseInt(code, 16);
            if (Character.isSurrogate((char) c)) throw refused("has half a character: write the character itself", start);
            return c;
        }

        /** The character that comes next, moving past it. */
        private int take() {
            int c = pattern.codePointAt(at);
            at += Character.charCount(c);
            return c;
        }

        /** Whether {@code c} comes next, moving past it when it does. */
        private boolean next(char c) {
            boolean comes = at < pattern.length() && pattern.charAt(at) == c;
            if (comes) at++;
            return comes;
        }

        private static List<Step> sized(List<Step> steps) {
            if (steps.size() <= MAX_STEPS) return steps;
            throw new IllegalArgumentException("The pattern is too large: with its repeats written out it has more than "
                    + MAX_STEPS + " steps");
        }

        private static IllegalArgumentException refused(String why, int place) {
            return new IllegalArgumentException("The pattern " + why + " (at character " + (place + 1) + ")");
        }
    }
}
