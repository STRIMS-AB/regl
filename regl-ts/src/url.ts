import { Regex } from './regex';

// The same pattern as in Urls.java of regl-java: the platforms' own URL parsers do not agree
/** What stands nowhere in a URL: control characters, every space, and the signs " < > \ ^ ` { | } */
const NOWHERE = '\\x00-\\x20"<>\\\\^`{|}\\x7f-\\xa0\\u1680\\u2000-\\u200a\\u2028\\u2029\\u202f\\u205f\\u3000';
const ESCAPED = '%[0-9a-fA-F]{2}';
const URL_PATTERN = Regex.of('^[hH][tT][tT][pP][sS]?://'
    + `(([^${NOWHERE}%/?#\\[\\]@]|${ESCAPED})*@)?`
    + `(\\[[0-9a-fA-F:.]+\\]|[^${NOWHERE}%/?#\\[\\]@:!$&'()*+,;=]+)`
    + '(:(0*([0-9]{1,4}|[1-5][0-9]{4}|6[0-4][0-9]{3}|65[0-4][0-9]{2}|655[0-2][0-9]|6553[0-5]))?)?'
    + `(/([^${NOWHERE}%?#\\[\\]]|${ESCAPED})*)?`
    + `(\\?([^${NOWHERE}%#]|${ESCAPED})*)?`
    + `(#([^${NOWHERE}%#]|${ESCAPED})*)?$`);
const IPV6_GROUP = /^[0-9a-fA-F]{1,4}$/;
const IPV4 = /^(25[0-5]|2[0-4][0-9]|1[0-9]{2}|[1-9]?[0-9])(\.(25[0-5]|2[0-4][0-9]|1[0-9]{2}|[1-9]?[0-9])){3}$/;

/** Whether a text is an `http` or `https` URL, as regl-spec/README.md defines it. */
export function isHttpUrl(text: string): boolean {
    if (!URL_PATTERN.find(text)) return false;
    const authority = text.slice(text.indexOf('://') + 3).split(/[/?#]/, 1)[0];
    const host = authority.slice(authority.indexOf('@') + 1);
    return !host.startsWith('[') || isIpv6(host.slice(1, host.indexOf(']')));
}

/** Eight groups of hex digits; one `::` stands for one or more groups of zeros. */
function isIpv6(address: string): boolean {
    const gap = address.indexOf('::');
    if (gap < 0) return countGroups(address, true) === 8;
    const before = address.slice(0, gap);
    const after = address.slice(gap + 2);
    const groups = (before === '' ? 0 : countGroups(before, false)) + (after === '' ? 0 : countGroups(after, true));
    return groups <= 7;
}

/** How many groups there are, or more than any address has when one is wrong. An IPv4 address at the end is two. */
function countGroups(text: string, atEnd: boolean): number {
    const parts = text.split(':');
    let groups = 0;
    for (let i = 0; i < parts.length; i++) {
        if (IPV6_GROUP.test(parts[i])) groups++;
        else if (atEnd && i === parts.length - 1 && IPV4.test(parts[i])) groups += 2;
        else return 9;
    }
    return groups;
}
