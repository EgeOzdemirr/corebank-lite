package io.github.egeozdemirr.corebank.gateway.infrastructure.ratelimit;

import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.UnknownHostException;
import java.util.Arrays;
import java.util.List;
import java.util.ListIterator;
import java.util.Objects;
import java.util.Optional;
import org.springframework.http.server.reactive.ServerHttpRequest;

/**
 * Which client a request comes from, for the limit per client address (ADR-0015). The connection's peer counts, unless
 * it is a trusted proxy: then {@code X-Forwarded-For} is read from the right, hop by hop, as long as each hop is itself
 * trusted. The first untrusted hop is the client; anything to its left was written by the client and is ignored. A hop
 * that is not an address stops the walk at the last trusted proxy, so a malformed header never lets a client choose its
 * bucket.
 *
 * <p>IPv6 clients are counted per /64, the smallest network a provider assigns: one host may use any address in it.
 */
public final class ClientAddressResolver {

    public static final String FORWARDED_FOR = "X-Forwarded-For";

    private static final int IPV6_NETWORK_BYTES = 8;
    private static final int IPV6_BYTES = 16;
    private static final String IPV6_NETWORK_SUFFIX = "/64";

    private final TrustedProxies trustedProxies;

    public ClientAddressResolver(TrustedProxies trustedProxies) {
        this.trustedProxies = Objects.requireNonNull(trustedProxies, "trustedProxies");
    }

    /** The key the request is counted under; empty if the connection has no peer address. */
    public Optional<String> clientAddressOf(ServerHttpRequest request) {
        InetSocketAddress peer = request.getRemoteAddress();
        if (peer == null || peer.getAddress() == null) {
            return Optional.empty();
        }
        return Optional.of(bucketOf(originOf(peer.getAddress(), request.getHeaders().getValuesAsList(FORWARDED_FOR))));
    }

    private InetAddress originOf(InetAddress peer, List<String> forwardedFor) {
        InetAddress origin = peer;
        ListIterator<String> hops = forwardedFor.listIterator(forwardedFor.size());
        while (trustedProxies.contains(origin) && hops.hasPrevious()) {
            Optional<InetAddress> hop = IpAddresses.parse(hops.previous());
            if (hop.isEmpty()) {
                return origin;
            }
            origin = hop.get();
        }
        return origin;
    }

    private static String bucketOf(InetAddress address) {
        if (!(address instanceof Inet6Address)) {
            return address.getHostAddress();
        }
        byte[] network = Arrays.copyOf(Arrays.copyOf(address.getAddress(), IPV6_NETWORK_BYTES), IPV6_BYTES);
        try {
            return InetAddress.getByAddress(network).getHostAddress() + IPV6_NETWORK_SUFFIX;
        } catch (UnknownHostException impossible) {
            throw new IllegalStateException("Sixteen bytes are always an IPv6 address", impossible);
        }
    }
}
