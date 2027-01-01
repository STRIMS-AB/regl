/**
 * Reads dates, times and timestamps as `TemporalFormats` of regl-java does.
 *
 * `Date.parse` is not used: it rolls 2026-02-30 over into March, reads texts such as
 * "June 1, 2026", takes a date-time without an offset for local time, and differs from one
 * browser to the next.
 */
import { MAX_DATE_FORMAT_LENGTH } from './dateFormat';

const ISO_DATE = /^(\d{4})-(\d{2})-(\d{2})$/;
const ISO_TIME = /^(\d{2}):(\d{2})(?::(\d{2})(?:\.\d{1,9})?)?$/;
const ISO_DATETIME = /^\d{4}-\d{2}-\d{2}[T ]\d{2}:\d{2}(:\d{2}(\.\d{1,9})?)?(Z|[+-]\d{2}(:?\d{2})?)?$/;

/**
 * A date-time as `Instant`, `OffsetDateTime` and `LocalDateTime` read it: a year of more than
 * four digits has a sign, and an offset may have seconds. Its parts are all written with a
 * colon or all without, and without only where the time has its seconds.
 */
const DATETIME = /^(\d{4}|-(?!0+-)\d{4,9}|\+\d{5,9})-(\d{2})-(\d{2})T(\d{2}):(\d{2})(?::(\d{2})(?:\.(\d{0,9}))?)?(Z|[+-]\d{2}(?::\d{2}(?::\d{2})?|\d{2}(?:\d{2})?)?)?$/i;

/** The ISO date-time form: a date-time in UTC, where `Z` is a literal. */
const ISO_DATETIME_FORM = 'YYYY-MM-DDTHH:mm:ssZ';

const SECONDS_PER_DAY = 86_400;
const MAX_OFFSET_SECONDS = 18 * 3600;

function daysInMonth(year: number, month: number): number {
    if (month === 2) return year % 4 === 0 && (year % 100 !== 0 || year % 400 === 0) ? 29 : 28;
    return month === 4 || month === 6 || month === 9 || month === 11 ? 30 : 31;
}

function isCalendarDate(year: number, month: number, day: number): boolean {
    return month >= 1 && month <= 12 && day >= 1 && day <= daysInMonth(year, month);
}

/** The days from 1970-01-01 to a date of the calendar. */
function epochDay(year: number, month: number, day: number): number {
    // Count the years from March, so that a leap day is the last day of its year
    const y = month > 2 ? year : year - 1;
    const dayOfYear = Math.floor((153 * ((month + 9) % 12) + 2) / 5) + day - 1;
    return 365 * y + Math.floor(y / 4) - Math.floor(y / 100) + Math.floor(y / 400) + dayOfYear - 719_468;
}

/** Whether a text is a calendar date, YYYY-MM-DD. */
export function isIsoDate(value: string): boolean {
    const m = ISO_DATE.exec(value);
    return m !== null && isCalendarDate(Number(m[1]), Number(m[2]), Number(m[3]));
}

/** Whether a text is a time of day, HH:mm or HH:mm:ss, with up to nine digits of a second. */
export function isIsoTime(value: string): boolean {
    const m = ISO_TIME.exec(value);
    return m !== null && Number(m[1]) < 24 && Number(m[2]) < 60 && Number(m[3] ?? 0) < 60;
}

/** Whether a text is an ISO-8601 date-time. */
export function isIsoDateTime(value: string): boolean {
    return ISO_DATETIME.test(value) && !Number.isNaN(toEpochMillis(value));
}

/** Without the blanks around it: the characters up to U+0020, which is what Java's `trim` takes off. */
export function trim(text: string): string {
    let start = 0;
    let end = text.length;
    while (start < end && text.charCodeAt(start) <= 32) start++;
    while (end > start && text.charCodeAt(end - 1) <= 32) end--;
    return text.slice(start, end);
}

/**
 * The milliseconds since 1970 of a date, a date-time, or a Unix timestamp written as text;
 * `NaN` when it is none of these. Without an offset it is in UTC.
 */
export function toEpochMillis(text: string): number {
    const value = trim(text);
    if (isIsoDate(value)) {
        const [year, month, day] = value.split('-').map(Number);
        return epochDay(year, month, day) * SECONDS_PER_DAY * 1000;
    }
    if (/^[+-]?\d+$/.test(value)) {
        const n = Number(value);
        // As in Java, it is a whole number of 64 bits
        if (Math.abs(n) > 2 ** 63) return NaN;
        const long = BigInt(value.replace('+', ''));
        // Below 10^11 it counts seconds, from there on milliseconds
        return BigInt.asIntN(64, long) !== long ? NaN : n < 100_000_000_000 ? n * 1000 : n;
    }
    return dateTimeToEpochMillis(value);
}

function dateTimeToEpochMillis(value: string): number {
    const m = DATETIME.exec(value);
    if (!m) return NaN;
    const [year, month, day, hour, minute] = m.slice(1, 6).map(Number);
    const fraction = m[7] ?? '';
    let second = Number(m[6] ?? 0);
    if (!isCalendarDate(year, month, day) || minute > 59) return NaN;

    const zone = m[8] ?? '';
    if (m[6] === undefined && /^.\d{4}/.test(zone)) return NaN;

    // Only an instant, which has its seconds and an offset, can be the end of a day, 24:00:00,
    // or a leap second, 23:59:60, which counts as the second before it
    const instant = m[6] !== undefined && zone !== '';
    if (hour > 23 && !(instant && hour === 24 && minute === 0 && second === 0 && !/[1-9]/.test(fraction))) return NaN;
    if (second > 59) {
        if (!(instant && hour === 23 && minute === 59 && second === 60)) return NaN;
        second = 59;
    }

    const [offsetHour, offsetMinute = 0, offsetSecond = 0] = (zone.match(/\d{2}/g) ?? ['0']).map(Number);
    const offset = offsetHour * 3600 + offsetMinute * 60 + offsetSecond;
    if (offsetMinute > 59 || offsetSecond > 59 || offset > MAX_OFFSET_SECONDS) return NaN;

    const local = epochDay(year, month, day) * SECONDS_PER_DAY + hour * 3600 + minute * 60 + second;
    const seconds = zone.startsWith('-') ? local + offset : local - offset;
    return seconds * 1000 + Number(fraction.padEnd(3, '0').slice(0, 3));
}

/**
 * Whether a text is written in a date format: its tokens are digits, and the rest stands for
 * itself. As in the Java engine, a format with a year, a month and a day takes any day up to
 * 31 in any month, one with only some of the three does not check them, and one with an hour
 * and a second but no minute does not check its time.
 */
export function matchesDateFormat(format: string, value: string): boolean {
    if (format.length > MAX_DATE_FORMAT_LENGTH) return false;
    if (/^iso(8601)?$/i.test(format)) return isIsoDate(value) || isIsoDateTime(value) || isIsoTime(value);

    // A value in the ISO date-time form may carry a fraction of a second, one to nine digits
    let fraction = '';
    if (format === ISO_DATETIME_FORM) {
        value = value.replace(/\.(\d{1,9})Z$/, (_, digits) => { fraction = digits; return 'Z'; });
    }

    const tokens: string[] = [];
    const m = new RegExp('^' + format.replace(/YYYY|MM|DD|HH|mm|ss|[\\^$.*+?()[\]{}|/-]/g, part => {
        if (part.length === 1) return '\\' + part;
        tokens.push(part);
        return `(\\d{${part.length}})`;
    }) + '$').exec(value);
    if (!m) return false;

    const fields: Record<string, number> = {};
    for (let i = 0; i < tokens.length; i++) {
        const n = Number(m[i + 1]);
        // A token that comes twice has to say the same twice
        if ((fields[tokens[i]] ?? n) !== n) return false;
        fields[tokens[i]] = n;
    }
    const { YYYY, MM, DD, HH, mm, ss } = fields;
    const wholeDate = YYYY !== undefined && MM !== undefined && DD !== undefined;
    if (wholeDate && (MM < 1 || MM > 12 || DD < 1 || DD > 31)) return false;
    if (HH !== undefined && mm === undefined && ss !== undefined) return true;
    if (mm > 59 || ss > 59) return false;
    // 24:00:00 is the end of a day: nothing comes after it
    return !(HH > 23) || (HH === 24 && !mm && !ss && !/[1-9]/.test(fraction));
}
