package dev.regl;

/** What the rule {@code url} accepts, as regl-spec/README.md defines it. */
final class Urls {

    // The same pattern as in url.ts of regl-ts: the platforms' own URL parsers do not agree
    /** What stands nowhere in a URL: control characters, every space, and the signs {@code " < > \ ^ ` { | }} */
    private static final String NOWHERE =
            "\\x00-\\x20\"<>\\\\^`{|}\\x7f-\\xa0\\u1680\\u2000-\\u200a\\u2028\\u2029\\u202f\\u205f\\u3000";
    private static final String ESCAPED = "%[0-9a-fA-F]{2}";
    private static final Regex URL_PATTERN = Regex.of("^[hH][tT][tT][pP][sS]?://"
            + "(([^" + NOWHERE + "%/?#\\[\\]@]|" + ESCAPED + ")*@)?"
            + "(\\[[0-9a-fA-F:.]+\\]|[^" + NOWHERE + "%/?#\\[\\]@:!$&'()*+,;=]+)"
            + "(:(0*([0-9]{1,4}|[1-5][0-9]{4}|6[0-4][0-9]{3}|65[0-4][0-9]{2}|655[0-2][0-9]|6553[0-5]))?)?"
            + "(/([^" + NOWHERE + "%?#\\[\\]]|" + ESCAPED + ")*)?"
            + "(\\?([^" + NOWHERE + "%#]|" + ESCAPED + ")*)?"
            + "(#([^" + NOWHERE + "%#]|" + ESCAPED + ")*)?$");
    private static final String IPV6_GROUP = "[0-9a-fA-F]{1,4}";
    private static final String IPV4_BYTE = "(25[0-5]|2[0-4][0-9]|1[0-9]{2}|[1-9]?[0-9])";
    private static final String IPV4 = IPV4_BYTE + "(\\." + IPV4_BYTE + "){3}";

    private Urls() {
    }

    /** Whether a text is an {@code http} or {@code https} URL. */
    static boolean isHttpUrl(String text) {
        if (!URL_PATTERN.find(text)) return false;
        String authority = text.substring(text.indexOf("://") + 3).split("[/?#]", 2)[0];
        String host = authority.substring(authority.indexOf('@') + 1);
        return !host.startsWith("[") || isIpv6(host.substring(1, host.indexOf(']')));
    }

    /** Eight groups of hex digits; one {@code ::} stands for one or more groups of zeros. */
    private static boolean isIpv6(String address) {
        int gap = address.indexOf("::");
        if (gap < 0) return countGroups(address, true) == 8;
        String before = address.substring(0, gap);
        String after = address.substring(gap + 2);
        int groups = (before.isEmpty() ? 0 : countGroups(before, false)) + (after.isEmpty() ? 0 : countGroups(after, true));
        return groups <= 7;
    }

    /** How many groups there are, or more than any address has when one is wrong. An IPv4 address at the end is two. */
    private static int countGroups(String text, boolean atEnd) {
        String[] parts = text.split(":", -1);
        int groups = 0;
        for (int i = 0; i < parts.length; i++) {
            if (parts[i].matches(IPV6_GROUP)) groups++;
            else if (atEnd && i == parts.length - 1 && parts[i].matches(IPV4)) groups += 2;
            else return 9;
        }
        return groups;
    }
}
