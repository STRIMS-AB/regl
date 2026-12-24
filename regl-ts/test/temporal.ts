// Mirrors regl-java's TemporalFormatsTest: the ISO date-time form reads a fraction of a
// second, every other pattern reads exactly its tokens. The verdicts themselves are shared
// fixtures (conformance/cases.json); this covers the message and the transform.
import { Rule, ValidationResult, applyTransform } from '../src/index';

const ISO = 'YYYY-MM-DDTHH:mm:ssZ';

let checks = 0;
let failures = 0;

function equal(actual: unknown, expected: unknown, message: string): void {
    checks++;
    if (actual !== expected) {
        failures++;
        console.error(`FAIL  ${message}: got ${JSON.stringify(actual)}, want ${JSON.stringify(expected)}`);
    }
}

function check(pattern: string, value: string): ValidationResult {
    return new Rule('dateFormat', pattern).validate('at', value) as ValidationResult;
}

// --- the ISO date-time form takes a fraction of one to nine digits ------------

for (const at of ['2026-11-30T09:15:00Z', '2026-11-30T09:15:00.000Z', '2026-11-30T09:15:00.2Z',
    '2026-11-30T09:15:00.123456Z', '2026-11-30T09:15:00.123456789Z']) {
    equal(check(ISO, at).valid, true, at);
}
for (const other of ['2026-11-30T09:15:00.Z', '2026-11-30T09:15:00.1234567890Z', '2026-11-30T09:15:00.250+01:00',
    '2026-11-30T09:15:00.250', '2026-11-30T09:15.250Z', '2026-13-40T09:15:00.250Z', '2026-11-30T25:15:00.250Z',
    '2026-11-30T09:15:00+01:00', '2026-11-30 09:15:00.250Z']) {
    equal(check(ISO, other).valid, false, other);
}

// --- a refusal quotes the value as sent and the pattern as declared -----------

equal(check(ISO, '2026-11-30T09:15:00.250+01:00').errors[0].message,
    "Value '2026-11-30T09:15:00.250+01:00' does not match date format 'YYYY-MM-DDTHH:mm:ssZ'.", 'the message of a date-time');
equal(check('HH:mm:ss', '09:15:00.250').errors[0].message,
    "Value '09:15:00.250' does not match date format 'HH:mm:ss'.", 'the message of a time');

// --- a time and a date take no fraction ----------------------------------------

equal(check('HH:mm:ss', '09:15:00').valid, true, 'a time');
equal(check('HH:mm:ss', '09:15:00.250').valid, false, 'a time with a fraction');
equal(check('YYYY-MM-DD', '2026-11-30').valid, true, 'a date');
equal(check('YYYY-MM-DD', '2026-11-30.250').valid, false, 'a date with a fraction');
equal(check('YYYY-MM-DD', '2026-11-30T09:15:00.250Z').valid, false, 'a date-time is not a date');
// Only the ISO form: the same tokens in another pattern read to the second
equal(check('YYYY-MM-DD HH:mm:ss', '2026-11-30 09:15:00').valid, true, 'another pattern');
equal(check('YYYY-MM-DD HH:mm:ss', '2026-11-30 09:15:00.250').valid, false, 'another pattern with a fraction');
equal(check('YYYY-MM-DDTHH:mm:ss', '2026-11-30T09:15:00.250').valid, false, 'the ISO form without its Z');

// --- formatDate reads a value with a fraction and writes it to the second ------

const fromIso = { type: 'formatDate', param: '' };
equal(applyTransform('2026-11-30T09:15:00.250Z', fromIso), '2026-11-30T09:15:00Z', 'formatDate to the ISO form');
equal(applyTransform('2026-11-30T09:15:00.250Z', fromIso, undefined, 'YYYY-MM-DD'), '2026-11-30', 'formatDate to a date');
equal(applyTransform('2026-11-30T09:15:00.123456789Z', fromIso, undefined, 'DD/MM/YYYY HH:mm:ss'), '30/11/2026 09:15:00', 'formatDate of nine digits');
equal(applyTransform('2026-11-30T09:15:00Z', fromIso, undefined, 'YYYY-MM-DD'), '2026-11-30', 'formatDate without a fraction');
// What is not in the form is left as it came
equal(applyTransform('2026-11-30T09:15:00.Z', fromIso, undefined, 'YYYY-MM-DD'), '2026-11-30T09:15:00.Z', 'formatDate of a lone point');
equal(applyTransform('2026-11-30', { type: 'formatDate', param: 'YYYY-MM-DD' }, undefined, 'DD/MM/YYYY'), '30/11/2026', 'formatDate of a date');
equal(applyTransform('1.2.2026', { type: 'formatDate', param: 'DD.MM.YYYY' }, undefined, 'YYYY-MM-DD'), '1.2.2026', 'formatDate of a day in one digit');

// --- a format has at most 100 characters, and none is slow -----------------------

const longest = 'YYYY' + '-'.repeat(96);
equal(check(longest, longest.replace('YYYY', '2026')).valid, true, 'the longest format');
equal(check(longest + '-', longest.replace('YYYY', '2026') + '-').valid, false, 'a longer one matches nothing');
equal(applyTransform(longest.replace('YYYY', '2026') + '-', { type: 'formatDate', param: longest + '-' }, undefined, 'YYYY'),
    longest.replace('YYYY', '2026') + '-', 'formatDate with a longer one');
const started = Date.now();
equal(applyTransform('1'.repeat(75) + 'x', { type: 'formatDate', param: 'MM'.repeat(50) }), '1'.repeat(75) + 'x', 'formatDate with 50 months');
equal(Date.now() - started < 50, true, 'formatDate with 50 months ends within 50 ms');

// --- summary --------------------------------------------------------------------

if (failures === 0) {
    console.log(`ok  the ISO date-time form reads a fraction of a second, as in regl-java (${checks} checks)`);
} else {
    console.error(`\n${failures} of ${checks} checks failed`);
    process.exit(1);
}
