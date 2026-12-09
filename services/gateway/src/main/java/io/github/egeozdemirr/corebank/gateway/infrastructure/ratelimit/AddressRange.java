package io.github.egeozdemirr.corebank.gateway.infrastructure.ratelimit;

import java.net.InetAddress;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** An address or a CIDR range of one IP version, such as {@code 10.0.0.0/8} or {@code fd00::/8}. */
final class AddressRange {

    /** An address, optionally followed by a slash and a prefix length. */
    private static final Pattern RANGE = Pattern.compile("^([^/]+)(?:/(\\d{1,3}))?$");
    private static final int ADDRESS_GROUP = 1;
    private static final int PREFIX_LENGTH_GROUP = 2;
    private static final int BITS_PER_BYTE = 8;
    private static final int FULL_BYTE = 0xFF;

    private final byte[] network;
    private final int prefixLength;

    private AddressRange(byte[] network, int prefixLength) {
        this.network = network;
        this.prefixLength = prefixLength;
    }

    /** The range the text spells, or empty if it is not an address literal with an optional valid prefix length. */
    static Optional<AddressRange> parse(String text) {
        Matcher range = RANGE.matcher(text);
        if (!range.matches()) {
            return Optional.empty();
        }
        String prefixLength = range.group(PREFIX_LENGTH_GROUP);
        return IpAddresses.parse(range.group(ADDRESS_GROUP)).flatMap(address -> {
            int addressLength = address.getAddress().length * BITS_PER_BYTE;
            return Optional.of(prefixLength == null ? addressLength : Integer.parseInt(prefixLength))
                    .filter(length -> length <= addressLength)
                    .map(length -> new AddressRange(address.getAddress(), length));
        });
    }

    boolean contains(InetAddress address) {
        byte[] candidate = address.getAddress();
        if (candidate.length != network.length) {
            return false;
        }
        boolean inRange = true;
        int bitsLeft = prefixLength;
        for (int index = 0; inRange && bitsLeft > 0; index++) {
            int bits = Math.min(bitsLeft, BITS_PER_BYTE);
            int mask = (FULL_BYTE << (BITS_PER_BYTE - bits)) & FULL_BYTE;
            inRange = (candidate[index] & mask) == (network[index] & mask);
            bitsLeft -= bits;
        }
        return inRange;
    }
}
