package io.github.egeozdemirr.corebank.gateway.infrastructure.ratelimit;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;

class ClientAddressResolverTest {

    private static final String PROXY = "10.0.0.5";
    private static final String CLIENT = "203.0.113.7";
    private static final String STRANGER = "198.51.100.9";
    private static final int PORT = 50_000;

    private final List<String> lookedUp = new ArrayList<>();
    private final ClientAddressResolver resolver = new ClientAddressResolver(
            new TrustedProxies(List.of(PROXY, "172.20.0.0/16"), name -> {
                lookedUp.add(name);
                throw new UnknownHostException(name);
            }));

    @Test
    void aDirectClientIsCountedUnderItsOwnAddress() {
        assertThat(resolve(CLIENT)).isEqualTo(CLIENT);
    }

    /** Anybody can write the header; only a trusted proxy's is read. */
    @Test
    void theHeaderOfAnUntrustedPeerIsIgnored() {
        assertThat(resolve(STRANGER, CLIENT)).isEqualTo(STRANGER);
    }

    @Test
    void aTrustedProxyNamesTheClient() {
        assertThat(resolve(PROXY, CLIENT)).isEqualTo(CLIENT);
    }

    /** A client sends the header with addresses of its choice; the proxy appends the real one on the right. */
    @Test
    void whatTheClientWroteLeftOfTheProxysEntryIsIgnored() {
        assertThat(resolve(PROXY, "1.1.1.1, 8.8.8.8", CLIENT)).isEqualTo(CLIENT);
        assertThat(resolve(PROXY, "1.1.1.1, " + CLIENT)).isEqualTo(CLIENT);
    }

    @Test
    void aChainOfTrustedProxiesIsFollowedToTheClient() {
        assertThat(resolve(PROXY, CLIENT + ", 172.20.4.4")).isEqualTo(CLIENT);
    }

    @Test
    void whenEveryHopIsTrustedTheLeftmostCounts() {
        assertThat(resolve(PROXY, "172.20.1.1, 172.20.2.2")).isEqualTo("172.20.1.1");
    }

    /** Neither a host name nor an address-like text that is no literal is ever looked up in DNS. */
    @Test
    void aHopThatIsNoAddressStopsAtTheLastTrustedProxy() {
        assertThat(resolve(PROXY, "attacker.example")).isEqualTo(PROXY);
        assertThat(resolve(PROXY, "999.1.1.1")).isEqualTo(PROXY);
        assertThat(resolve(PROXY, "203.0.113.7:443")).isEqualTo(PROXY);
        assertThat(resolve(PROXY, "fe80::1%eth0")).isEqualTo(PROXY);
        assertThat(resolve(PROXY, "unknown")).isEqualTo(PROXY);
        assertThat(resolve(PROXY, "1::2::3")).isEqualTo(PROXY);
        assertThat(lookedUp).isEmpty();
    }

    @Test
    void aTrustedProxyWithoutTheHeaderIsCountedItself() {
        assertThat(resolve(PROXY)).isEqualTo(PROXY);
    }

    /** One host may use any address of its /64; counting each address apart would let it multiply its limit. */
    @Test
    void anIpv6ClientIsCountedPerSixtyFourNetwork() {
        assertThat(resolve(PROXY, "2001:db8:1:2:aaaa::1")).isEqualTo("2001:db8:1:2:0:0:0:0/64");
        assertThat(resolve(PROXY, "2001:db8:1:2:bbbb:cccc:dddd:eeee")).isEqualTo("2001:db8:1:2:0:0:0:0/64");
        assertThat(resolve("2001:db8:9::7")).isEqualTo("2001:db8:9:0:0:0:0:0/64");
    }

    @Test
    void aRequestWithoutAPeerHasNoAddress() {
        assertThat(resolver.clientAddressOf(MockServerHttpRequest.get("/api/v1/accounts").build())).isEmpty();
    }

    private String resolve(String peer, String... forwardedFor) {
        MockServerHttpRequest.BaseBuilder<?> request = MockServerHttpRequest.get("/api/v1/accounts")
                .remoteAddress(new InetSocketAddress(literal(peer), PORT));
        for (String value : forwardedFor) {
            request.header(ClientAddressResolver.FORWARDED_FOR, value);
        }
        return resolver.clientAddressOf(request.build()).orElseThrow();
    }

    private static InetAddress literal(String address) {
        return IpAddresses.parse(address).orElseThrow();
    }
}
