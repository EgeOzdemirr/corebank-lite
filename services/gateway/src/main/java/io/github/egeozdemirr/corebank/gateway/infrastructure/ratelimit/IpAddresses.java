package io.github.egeozdemirr.corebank.gateway.infrastructure.ratelimit;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Reads IP address literals without ever asking DNS. {@link InetAddress#getByName} looks up anything it does not take
 * for a literal, so a header value like {@code 999.1.1.1} or {@code attacker.example} would make the gateway resolve
 * a name a client chose; only text that is certainly a literal is passed on.
 */
final class IpAddresses {

    private static final String OCTET = "(25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)";
    private static final Pattern IPV4 = Pattern.compile("^" + OCTET + "(\\." + OCTET + "){3}$");
    /** Hex groups with at least one colon, optionally ending in dotted IPv4; no zone id, no brackets, no port. */
    private static final Pattern IPV6 = Pattern.compile("^[0-9a-fA-F:]*:[0-9a-fA-F:.]*$");

    private IpAddresses() {
    }

    /** The address the text spells, or empty if it is not an IPv4 or IPv6 literal. */
    static Optional<InetAddress> parse(String text) {
        if (!IPV4.matcher(text).matches() && !IPV6.matcher(text).matches()) {
            return Optional.empty();
        }
        try {
            // A literal: getByName parses it and never looks anything up.
            return Optional.of(InetAddress.getByName(text));
        } catch (UnknownHostException malformed) {
            // A malformed IPv6 literal; the caller treats it as no address, the same as any other text.
            return Optional.empty();
        }
    }
}
