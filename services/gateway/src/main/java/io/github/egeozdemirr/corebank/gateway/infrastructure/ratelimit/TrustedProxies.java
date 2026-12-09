package io.github.egeozdemirr.corebank.gateway.infrastructure.ratelimit;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The proxies whose {@code X-Forwarded-For} the gateway believes (ADR-0015): addresses, CIDR ranges and host names. A
 * container's address changes when it is recreated (ADR-0024), so compose names the panel by its host name, which
 * {@link #lookUpHostNames()} resolves again at a fixed interval. A name that does not resolve, such as a panel not
 * started yet, trusts nothing: its requests are then counted under the proxy's own address, never under one a client
 * wrote.
 */
public final class TrustedProxies {

    private static final Logger LOG = LoggerFactory.getLogger(TrustedProxies.class);

    private final List<AddressRange> ranges = new ArrayList<>();
    private final List<String> hostNames = new ArrayList<>();
    private final HostLookup lookup;
    /** Replaced whole by the lookup thread, read by the event loop. */
    private final AtomicReference<Set<InetAddress>> hostAddresses = new AtomicReference<>(Set.of());

    /** Looks a host name up; {@link InetAddress#getAllByName} in production. */
    @FunctionalInterface
    public interface HostLookup {
        InetAddress[] addressesOf(String hostName) throws UnknownHostException;
    }

    /**
     * @param entries addresses, CIDR ranges or host names; an entry that looks like an address but is not a valid one
     *                is a configuration error
     */
    public TrustedProxies(List<String> entries, HostLookup lookup) {
        this.lookup = Objects.requireNonNull(lookup, "lookup");
        entries.stream().map(String::strip).filter(entry -> !entry.isEmpty()).forEach(this::add);
    }

    public boolean contains(InetAddress address) {
        return hostAddresses.get().contains(address) || ranges.stream().anyMatch(range -> range.contains(address));
    }

    public boolean hasHostNames() {
        return !hostNames.isEmpty();
    }

    /** Resolves the host names again; the addresses found replace the earlier ones. */
    public void lookUpHostNames() {
        Set<InetAddress> found = new HashSet<>();
        for (String hostName : hostNames) {
            try {
                found.addAll(List.of(lookup.addressesOf(hostName)));
            } catch (UnknownHostException notRunning) {
                // Expected while the proxy is not running; its requests are counted under its own address meanwhile.
                LOG.debug("Trusted proxy not resolved: name={}", hostName);
            }
        }
        Set<InetAddress> earlier = hostAddresses.getAndSet(Set.copyOf(found));
        if (!found.equals(earlier)) {
            LOG.info("Trusted proxy addresses changed: names={} addresses={}", hostNames.size(), found.size());
        }
    }

    private void add(String entry) {
        if (looksLikeAnAddress(entry)) {
            ranges.add(AddressRange.parse(entry).orElseThrow(() -> new IllegalArgumentException(
                    "corebank.gateway.client-address.trusted-proxies: not a valid address or range: " + entry)));
        } else {
            hostNames.add(entry);
        }
    }

    /** IPv6 has a colon; IPv4 starts with a digit, which no host name of a compose service does here. */
    private static boolean looksLikeAnAddress(String entry) {
        return entry.contains(":") || Character.isDigit(entry.charAt(0));
    }
}
