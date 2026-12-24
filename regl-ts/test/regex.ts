// What the shared fixtures cannot hold: that no pattern is slow, long texts, and a check
// against another engine.
import { Regex, RuleEvaluators } from '../src/index';

let failures = 0;

function check(what: string, right: boolean): void {
    if (right) return;
    failures++;
    console.error(`FAIL  ${what}`);
}

/** The best of five: the first runs before anything is compiled, any may meet a garbage collection. */
function within50ms(what: string, right: () => boolean): void {
    let best = Infinity;
    for (let i = 0; i < 5; i++) {
        const start = performance.now();
        check(what, right());
        best = Math.min(best, performance.now() - start);
    }
    check(`${what}: took ${best} ms`, best < 50);
}

// Patterns that keep an engine busy that tries one way after another: for seconds, or for ever
const slow: Array<[string, string, boolean]> = [
    ['(.*a){12}x', 'a'.repeat(32), false],
    ['^(a+)+$', 'a'.repeat(40) + '!', false],
    ['^(a|b)*$', 'ab'.repeat(100), true],
    ['(?:(?:){2000000000}){2000000000}x', 'abc', false],
    ['(?:|)'.repeat(40) + 'x', 'abc', false],
];
for (const [pattern, text, matches] of slow) {
    within50ms(pattern, () => Regex.of(pattern).find(text) === matches);
    const texts = Array.from({ length: 1000 }, (_, i) => text + (i % 10));
    within50ms(`${pattern} over 1,000 texts`, () => !texts.some(t => Regex.of(pattern).find(t)));
}

within50ms('a long text', () => Regex.of('^(a|b)*$').find('ab'.repeat(32_768)));
within50ms('groups in groups', () => Regex.of('('.repeat(500) + ')'.repeat(500)).find('a'));
check('a long language tag',
    RuleEvaluators.test(RuleEvaluators.require('languageCode'), 'en' + '-abcde'.repeat(10_000)));

check('steps', Regex.of('').steps === 0 && Regex.of('^[a-z]{3}$').steps === 5 && Regex.of('.{1024}').steps === 1024);

// Random patterns answer as RegExp does, with its flag for whole characters. \B is left out:
// RegExp also finds it between the two halves of an emoji
let seed = 1;
const random = (below: number): number => {
    seed = (seed * 48271) % 2147483647;
    return seed % below;
};
const oneOf = (from: string[]): string => from[random(from.length)];
const PARTS = ['a', 'b', 'é', '😀', '.', '\\d', '\\D', '\\w', '\\W', '\\s', '\\S', '\\p{L}', '\\P{Lu}', '[ab]', '[^ab]',
    '[a-c_-]', '[^\\W\\d]', '[é-😀]', '\\b', '^', '$', '\\x61'];
const TIMES = ['', '', '', '', '*', '+', '?', '{0}', '{2}', '{1,3}', '{0,2}?', '{2,}', '|'];
const LETTERS = ['a', 'b', 'c', 'A', '1', ' ', '\n', '-', '_', 'é', '😀'];

function randomPattern(depth: number): string {
    let pattern = '';
    for (let parts = 1 + random(4); parts > 0; parts--) {
        const part = depth > 0 && random(3) === 0
            ? oneOf(['(', '(?:']) + randomPattern(depth - 1) + ')'
            : oneOf(PARTS);
        // RegExp refuses to repeat an edge outside a group
        pattern += /^(?:\\b|\^|\$)$/.test(part) ? `(?:${part})` : part;
        pattern += oneOf(TIMES);
    }
    return pattern;
}

let found = 0;
for (let i = 0; i < 20_000; i++) {
    const pattern = randomPattern(3);
    const theirs = new RegExp(pattern, 'u');
    for (let j = 0; j < 8; j++) {
        const text = Array.from({ length: random(7) }, () => oneOf(LETTERS)).join('');
        const matches = theirs.test(text);
        if (matches) found++;
        check(`${pattern} on ${JSON.stringify(text)}`, Regex.of(pattern).find(text) === matches);
    }
}
check(`found ${found} of 160000`, found > 40_000 && found < 120_000);

if (failures > 0) {
    console.error(`\n${failures} checks failed`);
    process.exit(1);
}
console.log(`ok  ${slow.length} slow patterns, 20000 random ones`);
