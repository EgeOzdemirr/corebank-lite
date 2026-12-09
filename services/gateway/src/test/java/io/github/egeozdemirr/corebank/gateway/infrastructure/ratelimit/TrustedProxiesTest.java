package io.github.egeozdemirr.corebank.gateway.infrastructure.ratelimit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class TrustedProxiesTest {

    private final Map<String, InetAddress[]> dns = new HashMap<>();
    private final TrustedProxies.HostLookup lookup = name -> {
        InetAddress[] addresses = dns.get(name);
        if (addresses == null) {
            throw new UnknownHostException(name);
        }
        return addresses;
    };

    @Test
    void trustsAddressesAndRangesOfEitherVersion() {
        TrustedProxies proxies = new TrustedProxies(List.of("10.0.0.5", " 172.20.0.0/16 ", "fd00::/8", ""), lookup);

        assertThat(proxies.contains(address("10.0.0.5"))).isTrue();
        assertThat(proxies.contains(address("10.0.0.6"))).isFalse();
        assertThat(proxies.contains(address("172.20.255.1"))).isTrue();
        assertThat(proxies.contains(address("172.21.0.1"))).isFalse();
        assertThat(proxies.contains(address("fd12::1"))).isTrue();
        assertThat(proxies.contains(address("fe80::1"))).isFalse();
        assertThat(proxies.hasHostNames()).isFalse();
    }

    @Test
    void rangesWithAPrefixInsideAByteMatchOnlyTheirBits() {
        TrustedProxies proxies = new TrustedProxies(List.of("192.168.4.0/22"), lookup);

        assertThat(proxies.contains(address("192.168.7.255"))).isTrue();
        assertThat(proxies.contains(address("192.168.8.0"))).isFalse();
        assertThat(proxies.contains(address("192.168.3.255"))).isFalse();
    }

    /** The panel's container gets a new address when recreated (ADR-0024); its name is looked up again. */
    @Test
    void trustsAHostNameAtTheAddressesItResolvesToNow() {
        TrustedProxies proxies = new TrustedProxies(List.of("panel"), lookup);
        assertThat(proxies.hasHostNames()).isTrue();

        proxies.lookUpHostNames();
        assertThat(proxies.contains(address("172.18.0.9"))).isFalse();

        dns.put("panel", new InetAddress[] {address("172.18.0.9")});
        proxies.lookUpHostNames();
        assertThat(proxies.contains(address("172.18.0.9"))).isTrue();

        dns.put("panel", new InetAddress[] {address("172.18.0.12")});
        proxies.lookUpHostNames();
        assertThat(proxies.contains(address("172.18.0.9"))).isFalse();
        assertThat(proxies.contains(address("172.18.0.12"))).isTrue();

        dns.remove("panel");
        proxies.lookUpHostNames();
        assertThat(proxies.contains(address("172.18.0.12"))).isFalse();
    }

    @Test
    void refusesAnEntryThatLooksLikeAnAddressButIsNone() {
        List.of("10.0.0.256", "10.0.0.0/33", "10.0.0.0/8/8", "fd00::/129", "10.0.0.0/x").forEach(entry ->
                assertThatIllegalArgumentException()
                        .isThrownBy(() -> new TrustedProxies(List.of(entry), lookup))
                        .withMessageContaining("trusted-proxies").withMessageContaining(entry));
    }

    private static InetAddress address(String literal) {
        return IpAddresses.parse(literal).orElseThrow();
    }
}
