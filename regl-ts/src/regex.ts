/**
 * The regular expression of a `pattern` rule.
 *
 * A schema may come from anyone, and so may its patterns. `RegExp`, like Java's
 * `java.util.regex`, tries one way through a pattern after another, and some patterns have more
 * ways than any computer can try. This matcher follows every way at the same time: it reads each
 * character of the text once, and takes each step of the pattern at most once per character. A
 * pattern has at most `Regex.MAX_STEPS` steps, so none is slow.
 *
 * It is regl-java's `Regex`, step for step, so both engines take the same patterns, refuse the
 * same ones in the same words, and give the same answers.
 */
export class Regex {
    /** The longest pattern, in characters. */
    static readonly MAX_LENGTH = 1000;

    /**
     * The most steps in a pattern. A step is a character or a class to read, or a choice between
     * two ways on; a repeat is written out, so `[a-z]{3}` is three.
     */
    static readonly MAX_STEPS = 1024;

    private static readonly CACHE_SIZE = 256;
    private static readonly cache = new Map<string, Regex>();

    private readonly program: Step[];

    private constructor(pattern: string) {
        this.program = new Parser(pattern).parse();
    }

    /**
     * The pattern, ready to use. The last ones used are kept, so a rule over a long list parses
     * its pattern once.
     *
     * @throws when the pattern cannot be used, saying why
     */
    static of(pattern: string): Regex {
        const regex = Regex.cache.get(pattern) ?? new Regex(pattern);
        Regex.cache.delete(pattern); // and in again, as the last one used
        if (Regex.cache.size >= Regex.CACHE_SIZE) {
            Regex.cache.delete(Regex.cache.keys().next().value as string);
        }
        Regex.cache.set(pattern, regex);
        return regex;
    }

    /** How many steps the pattern has: the most that one character of a text takes. */
    get steps(): number {
        return this.program.length - 1;
    }

    /** Whether the pattern matches anywhere in `text`. */
    find(text: string): boolean {
        const steps = this.program;
        const todo = new Int32Array(steps.length + 1); // the steps to take before the next character is read
        const taken = new Int32Array(steps.length);    // the place in the text each was last taken at, plus one
        const reading = new Int32Array(steps.length);  // the steps that wait for the next character
        const onlyAtStart = steps[0].kind === 'START';
        let left = 0;
        for (let at = 0; ; ) {
            if (at === 0 || !onlyAtStart) todo[left++] = 0;
            let waiting = 0;
            while (left > 0) {
                const i = todo[--left];
                if (taken[i] === at + 1) continue;
                taken[i] = at + 1;
                let on = false;
                switch (steps[i].kind) {
                    case 'READ': reading[waiting++] = i; break;
                    case 'FORK': todo[left++] = i + steps[i].to; on = true; break;
                    case 'JUMP': todo[left++] = i + steps[i].to; break;
                    case 'START': on = at === 0; break;
                    case 'END': on = at === text.length; break;
                    case 'EDGE': on = edge(text, at); break;
                    case 'NO_EDGE': on = !edge(text, at); break;
                    case 'FOUND': return true;
                }
                if (on) todo[left++] = i + 1;
            }
            if (at === text.length || (waiting === 0 && onlyAtStart)) return false;
            const c = text.codePointAt(at)!;
            at += c > 0xffff ? 2 : 1;
            while (waiting > 0) {
                const i = reading[--waiting];
                if (steps[i].set!.has(c)) todo[left++] = i + 1;
            }
        }
    }
}

/**
 * READ a character of the step's set; FORK, going on both to the next step and `to` steps
 * further; JUMP `to` steps further; go on only at the START or the END of the text, at the EDGE
 * of a word or where there is none (NO_EDGE); or the pattern is FOUND.
 */
type Kind = 'READ' | 'FORK' | 'JUMP' | 'START' | 'END' | 'EDGE' | 'NO_EDGE' | 'FOUND';

interface Step {
    readonly kind: Kind;
    readonly to: number;
    readonly set?: Characters;
}

const step = (kind: Kind, to = 0, set?: Characters): Step => ({ kind, to, set });
const read = (set: Characters): Step => step('READ', 0, set);

// Ranges of characters, each its first and its last one
const DIGITS = [48, 57];
const WORDS = [48, 57, 65, 90, 95, 95, 97, 122]; // 0-9 A-Z _ a-z
const SPACES = [9, 13, 32, 32];
const LINE_ENDS = [10, 10, 13, 13, 0x85, 0x85, 0x2028, 0x2029];
/** Unicode's general categories. */
const CATEGORIES = ('Cn Lu Ll Lt Lm Lo Mn Me Mc Nd Nl No Zs Zl Zp Cc Cf Co Cs '
    + 'Pd Ps Pe Pc Po Sm Sc Sk So Pi Pf').split(' ');

/** A set of characters: ranges of them and categories of Unicode, or all but those. */
class Characters {
    private readonly ranges: Array<[number, number]> = [];
    private categories = '';
    /** Tells whether one character is of the categories. */
    private ofCategories?: RegExp;
    private allBut = false;
    /** Where the ranges begin and end, in order: a character past an odd number of these is in one. */
    private readonly turns: number[] = [];

    static one(c: number): Characters {
        return new Characters().add([c, c]).done(false);
    }

    add(fromTo: number[]): Characters {
        for (let i = 0; i < fromTo.length; i += 2) this.ranges.push([fromTo[i], fromTo[i + 1]]);
        return this;
    }

    /** Adds all but these ranges, which are in order. */
    addAllBut(fromTo: number[]): void {
        let from = 0;
        for (let i = 0; i < fromTo.length; i += 2) {
            this.add([from, fromTo[i] - 1]);
            from = fromTo[i + 1] + 1;
        }
        this.add([from, 0x10ffff]);
    }

    /** Adds a category or all but it: `Lu`, or `L` for every kind of letter. False when there is none. */
    addCategory(name: string, allButIt: boolean): boolean {
        if (!/^[A-Z][a-z]?$/.test(name) || !CATEGORIES.some(category => category.startsWith(name))) return false;
        this.categories += `\\${allButIt ? 'P' : 'p'}{${name}}`;
        return true;
    }

    isEmpty(): boolean {
        return this.ranges.length === 0 && this.categories === '';
    }

    /** Closes the set: it holds what was added, or all but that. */
    done(allBut: boolean): Characters {
        this.allBut = allBut;
        if (this.categories !== '') this.ofCategories = new RegExp(`[${this.categories}]`, 'u');
        const turns = this.turns;
        for (const [from, to] of this.ranges.sort((a, b) => a[0] - b[0])) {
            if (turns.length > 0 && from <= turns[turns.length - 1]) {
                turns[turns.length - 1] = Math.max(turns[turns.length - 1], to + 1);
            } else {
                turns.push(from, to + 1);
            }
        }
        return this;
    }

    has(c: number): boolean {
        let passed = 0;
        let end = this.turns.length;
        while (passed < end) {
            const middle = (passed + end) >>> 1;
            if (this.turns[middle] <= c) passed = middle + 1;
            else end = middle;
        }
        const inside = passed % 2 === 1
            || (this.ofCategories !== undefined && this.ofCategories.test(String.fromCodePoint(c)));
        return inside !== this.allBut;
    }
}

const WORD = new Characters().add(WORDS).done(false);
const NO_LINE_END = new Characters().add(LINE_ENDS).done(true);

/** Whether a word begins or ends at `at`. */
function edge(text: string, at: number): boolean {
    return (at > 0 && WORD.has(text.charCodeAt(at - 1)))
        !== (at < text.length && WORD.has(text.charCodeAt(at)));
}

/** A group being parsed: its branches, the parts between `|`, the last one still growing. */
class Group {
    readonly branches: Step[][] = [[]];

    constructor(readonly start: number) {}

    branch(): Step[] {
        return this.branches[this.branches.length - 1];
    }

    /** The branches in one list: before each but the last a fork to the next one, after it a jump to the end. */
    steps(): Step[] {
        const end = this.branches.reduce((size, branch) => size + branch.length + 2, -2);
        const all: Step[] = [];
        for (const branch of this.branches) {
            const last = all.length + branch.length === end;
            if (!last) all.push(step('FORK', branch.length + 2));
            all.push(...branch);
            if (!last) all.push(step('JUMP', end - all.length));
        }
        return all;
    }
}

const GROUP = /:|<[A-Za-z][A-Za-z0-9_]*>|(<?[=!])/y;
const COUNT = /\{([0-9]+)(?:(,)([0-9]*))?\}/y;

/** Turns a pattern into its steps, or refuses it in words. */
class Parser {
    private at = 0;

    constructor(private readonly pattern: string) {}

    /** The groups around the one being parsed are kept in a list, so a deep pattern takes no deep stack. */
    parse(): Step[] {
        const pattern = this.pattern;
        if (pattern.length > Regex.MAX_LENGTH) {
            throw new Error(`The pattern is longer than ${Regex.MAX_LENGTH} characters`);
        }
        const around: Group[] = [];
        let group = new Group(0);
        while (this.at < pattern.length) {
            const start = this.at;
            const c = this.take();
            if (c === '(') {
                this.groupHead(start);
                around.push(group);
                group = new Group(start);
            } else if (c === '|') {
                group.branches.push([]);
            } else {
                let one: Step[];
                if (c === ')') {
                    if (around.length === 0) throw refused('has a ) that closes nothing', start);
                    one = sized(group.steps());
                    group = around.pop()!;
                } else {
                    one = [this.single(c, start)];
                }
                group.branch().push(...this.repeated(one));
                sized(group.branch());
            }
        }
        if (around.length > 0) throw refused('has a ( that is never closed', group.start);
        return [...sized(group.steps()), step('FOUND')];
    }

    /** Moves past what a group may start with after its `(`. */
    private groupHead(start: number): void {
        if (!this.next('?')) return;
        GROUP.lastIndex = this.at;
        const head = GROUP.exec(this.pattern);
        if (!head) {
            if (this.at < this.pattern.length) this.take();
            throw refused('can only group with ( ), (?: ) and (?<name> ), not with '
                + this.pattern.slice(start, this.at), start);
        }
        if (head[1] !== undefined) throw refused('cannot look ahead or behind', start);
        this.at += head[0].length;
    }

    /** The step for what starts with `c`, a group aside. */
    private single(c: string, start: number): Step {
        switch (c) {
            case '^': return step('START');
            case '$': return step('END');
            case '.': return read(NO_LINE_END);
            case '[': return read(this.set(start));
            case '*':
            case '+':
            case '?': throw refused(`has nothing to repeat before ${c}`, start);
            case '{': throw refused('has a { that counts nothing: write \\{ for the character', start);
            case '\\': {
                if (this.next('b')) return step('EDGE');
                if (this.next('B')) return step('NO_EDGE');
                const set = new Characters();
                const escaped = this.escaped(set, start);
                return read(escaped < 0 ? set.done(false) : Characters.one(escaped));
            }
            default: return read(Characters.one(c.codePointAt(0)!));
        }
    }

    /** Writes out the repeat that follows `one`, if there is one. */
    private repeated(one: Step[]): Step[] {
        const start = this.at;
        let least = 0;
        let most = Infinity;
        COUNT.lastIndex = this.at;
        const count = COUNT.exec(this.pattern);
        if (count) {
            this.at += count[0].length;
            least = number(count[1]);
            most = count[2] === undefined ? least : count[3] === '' ? Infinity : number(count[3]);
            if (most < least) throw refused(`has a repeat that ends before it starts: ${count[0]}`, start);
        } else if (this.next('+')) {
            least = 1;
        } else if (this.next('?')) {
            most = 1;
        } else if (!this.next('*')) {
            return one;
        }
        this.next('?'); // "as few times as possible" makes no difference to whether there is a match
        if (this.at < this.pattern.length && '*+?{'.includes(this.pattern[this.at])) {
            throw refused('repeats a repeat: put the first one in (?: )', this.at);
        }
        if (one.length === 0) return one; // nothing, however often
        const all: Step[] = [];
        if (most === Infinity) {
            if (least === 0) all.push(step('FORK', one.length + 2));
            for (let i = 0; i < Math.max(least, 1); i++) sized(all).push(...one);
            all.push(step('FORK', -one.length));
        } else {
            for (let i = 0; i < most; i++) {
                if (i >= least) all.push(step('FORK', (most - i) * (one.length + 1)));
                sized(all).push(...one);
            }
        }
        return all;
    }

    /** Parses a class, from after its `[`. */
    private set(start: number): Characters {
        const pattern = this.pattern;
        const set = new Characters();
        const allBut = this.next('^');
        while (!this.next(']')) {
            const here = this.at;
            const from = this.member(set, start);
            if (from < 0) continue;
            let to = from;
            if (this.at + 1 < pattern.length && pattern[this.at] === '-' && pattern[this.at + 1] !== ']') {
                this.at++;
                to = this.member(set, start);
                if (to < from) throw refused(`has a range that does not go up: ${pattern.slice(here, this.at)}`, here);
            }
            set.add([from, to]);
        }
        if (set.isEmpty()) throw refused('has an empty [ ]: write \\] for the character', start);
        return set.done(allBut);
    }

    /** One character of a class, or -1 for several, added to `set`. */
    private member(set: Characters, start: number): number {
        if (this.at === this.pattern.length) throw refused('has a [ that is never closed', start);
        const here = this.at;
        const c = this.take();
        if (c === '[') throw refused('has a [ inside [ ]: write \\[ for the character', here);
        if (c === '&' && this.next('&')) throw refused('has && inside [ ]: write one & for the character', here);
        return c === '\\' ? this.escaped(set, here) : c.codePointAt(0)!;
    }

    /** What a backslash and the next character stand for: a character, or -1 for several, added to `set`. */
    private escaped(set: Characters, start: number): number {
        if (this.at === this.pattern.length) throw refused('ends with a lone \\', start);
        const c = this.take();
        switch (c) {
            case 'd': set.add(DIGITS); return -1;
            case 'D': set.addAllBut(DIGITS); return -1;
            case 'w': set.add(WORDS); return -1;
            case 'W': set.addAllBut(WORDS); return -1;
            case 's': set.add(SPACES); return -1;
            case 'S': set.addAllBut(SPACES); return -1;
            case 'p':
            case 'P': {
                const end = this.pattern.indexOf('}', this.at);
                if (!this.next('{') || end < 0 || !set.addCategory(this.pattern.slice(this.at, end), c === 'P')) {
                    throw refused(`names no category of Unicode after \\${c}: use one like {L}, {Lu} or {Nd}`, start);
                }
                this.at = end + 1;
                return -1;
            }
            case 't': return 9;
            case 'n': return 10;
            case 'r': return 13;
            case 'f': return 12;
            case 'x': return this.hexadecimal(2, start);
            case 'u': return this.hexadecimal(4, start);
            default:
                if (/^[1-9k]$/.test(c)) throw refused('cannot refer back to a group', start);
                if (/^[A-Za-z0-9]$/.test(c)) throw refused(`has an unknown \\${c}`, start);
                return c.codePointAt(0)!;
        }
    }

    private hexadecimal(digits: number, start: number): number {
        const code = this.pattern.slice(this.at, this.at + digits);
        if (code.length < digits || !/^[0-9A-Fa-f]+$/.test(code)) {
            throw refused(`needs ${digits} hexadecimal digits after ${this.pattern.slice(start, this.at)}`, start);
        }
        this.at += digits;
        const c = parseInt(code, 16);
        if (c >= 0xd800 && c <= 0xdfff) throw refused('has half a character: write the character itself', start);
        return c;
    }

    /** The character that comes next, moving past it. */
    private take(): string {
        const c = String.fromCodePoint(this.pattern.codePointAt(this.at)!);
        this.at += c.length;
        return c;
    }

    /** Whether `c` comes next, moving past it when it does. */
    private next(c: string): boolean {
        const comes = this.pattern[this.at] === c;
        if (comes) this.at++;
        return comes;
    }
}

function number(digits: string): number {
    return digits.length > 6 ? 1_000_000 : parseInt(digits, 10);
}

function sized(steps: Step[]): Step[] {
    if (steps.length <= Regex.MAX_STEPS) return steps;
    throw new Error('The pattern is too large: with its repeats written out it has more than '
        + `${Regex.MAX_STEPS} steps`);
}

function refused(why: string, place: number): Error {
    return new Error(`The pattern ${why} (at character ${place + 1})`);
}
