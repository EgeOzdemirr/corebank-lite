package io.github.egeozdemirr.corebank.gateway;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.egeozdemirr.corebank.gateway.infrastructure.ratelimit.ClientAddressResolver;
import io.github.egeozdemirr.corebank.gateway.infrastructure.ratelimit.TokenBucketLimiter;
import io.github.egeozdemirr.corebank.gateway.support.FakeServices;
import io.github.egeozdemirr.corebank.gateway.support.FakeServicesConfiguration;
import io.github.egeozdemirr.corebank.gateway.support.RedisContainerConfiguration;
import io.github.egeozdemirr.corebank.gateway.support.RedisTestContainer;
import io.github.egeozdemirr.corebank.gateway.support.TestTokenConfiguration;
import io.github.egeozdemirr.corebank.gateway.support.TestTokens;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webtestclient.autoconfigure.AutoConfigureWebTestClient;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.reactive.server.WebTestClient;

/**
 * The limit per client address (ADR-0015), checked before the token: a client without a token is refused with 429
 * once over it, not 401, and so is one with a valid token. The test client connects from the loopback interface, which
 * these properties trust as a proxy, so each test names its own client in {@code X-Forwarded-For}, as the panel's
 * nginx does; ClientAddressResolverTest covers whose header is believed. A bucket holds 3 requests and refills one per
 * second.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
    "corebank.gateway.rate-limit.client-address.replenish-rate=1",
    "corebank.gateway.rate-limit.client-address.burst-capacity=3",
    "corebank.gateway.client-address.trusted-proxies=127.0.0.1,::1"})
@AutoConfigureWebTestClient
@Import({TestTokenConfiguration.class, RedisContainerConfiguration.class, FakeServicesConfiguration.class})
class ClientAddressRateLimitIT {

    private static final int BURST = 3;
    private static final String PATH = "/api/v1/accounts/1";

    @Autowired
    private WebTestClient client;

    @Autowired
    private FakeServices services;

    @Autowired
    private RedisTestContainer redis;

    @Value("${local.management.port}")
    private int managementPort;

    @BeforeEach
    void forgetEarlierRequests() {
        services.clear();
    }

    @Test
    void aClientWithoutATokenOverTheLimit_getsTooManyRequestsInsteadOfUnauthorized() {
        String address = newClient();

        IntStream.range(0, BURST).forEach(request -> withoutToken(address).expectStatus().isUnauthorized());

        withoutToken(address)
                .expectStatus().isEqualTo(429)
                .expectHeader().valueEquals(HttpHeaders.RETRY_AFTER, "1")
                .expectHeader().exists("X-Correlation-Id")
                .expectBody().jsonPath("$.errorCode").isEqualTo("RATE_LIMITED");
        assertThat(services.received()).isEmpty();
    }

    /** A valid token does not get past the limit: it is checked first, and the service is spared. */
    @Test
    void theLimitAppliesBeforeTheToken() {
        String address = newClient();
        IntStream.range(0, BURST).forEach(request -> withoutToken(address).expectStatus().isUnauthorized());

        withToken(address).expectStatus().isEqualTo(429);

        assertThat(services.received()).isEmpty();
    }

    @Test
    void eachClientHasABucketOfItsOwn() {
        String limited = newClient();
        IntStream.range(0, BURST + 1).forEach(request -> withoutToken(limited));

        withoutToken(newClient()).expectStatus().isUnauthorized();
        withToken(newClient()).expectStatus().isOk();
    }

    /** Requests with a token count too; the bucket is the client's, whoever it sends as. */
    @Test
    void requestsWithATokenCountAgainstTheClientsBucket() {
        String address = newClient();
        IntStream.range(0, BURST).forEach(request -> withToken(address).expectStatus().isOk());

        withoutToken(address).expectStatus().isEqualTo(429);
        assertThat(services.received()).hasSize(BURST);
    }

    /** What a client writes left of the proxy's entry cannot move it to a fresh bucket. */
    @Test
    void addressesAClientWritesItselfAreIgnored() {
        String address = newClient();
        IntStream.range(0, BURST).forEach(request -> client.get().uri(PATH)
                .header(ClientAddressResolver.FORWARDED_FOR, newClient() + ", " + address)
                .exchange()
                .expectStatus().isUnauthorized());

        withoutToken(address).expectStatus().isEqualTo(429);
    }

    /** The bucket lives under the gateway's prefix, which its Redis user may use (ACL); the script sets its expiry. */
    @Test
    void theBucketIsKeptUnderTheGatewaysPrefix() {
        String address = newClient();
        withoutToken(address);

        redis.asGateway(commands -> assertThat(
                commands.get(TokenBucketLimiter.KEY_PREFIX + "{client-address:" + address + "}.tokens")).isNotNull());
    }

    /** Prometheus and the container platform call the management endpoints all the time. */
    @Test
    void theManagementEndpointsAreNotCounted() {
        IntStream.range(0, BURST * 2).forEach(request -> WebTestClient.bindToServer()
                .baseUrl("http://localhost:" + managementPort).build()
                .get().uri("/actuator/health/liveness").exchange()
                .expectStatus().isOk());
    }

    private WebTestClient.ResponseSpec withoutToken(String address) {
        return client.get().uri(PATH).header(ClientAddressResolver.FORWARDED_FOR, address).exchange();
    }

    private WebTestClient.ResponseSpec withToken(String address) {
        return client.get().uri(PATH)
                .header(ClientAddressResolver.FORWARDED_FOR, address)
                .header(HttpHeaders.AUTHORIZATION, TestTokens.bearer(TestTokens.validFor(UUID.randomUUID().toString())))
                .exchange();
    }

    /** An address of 10.0.0.0/8 that no other test of this run uses. */
    private static String newClient() {
        ThreadLocalRandom random = ThreadLocalRandom.current();
        return "10." + random.nextInt(256) + "." + random.nextInt(256) + "." + random.nextInt(1, 255);
    }
}
