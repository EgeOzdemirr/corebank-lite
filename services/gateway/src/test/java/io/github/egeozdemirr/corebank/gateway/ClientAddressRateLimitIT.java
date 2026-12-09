package io.github.egeozdemirr.corebank.gateway;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import io.github.egeozdemirr.corebank.gateway.infrastructure.ratelimit.ClientAddressResolver;
import io.github.egeozdemirr.corebank.gateway.infrastructure.ratelimit.TokenBucketLimiter;
import io.github.egeozdemirr.corebank.gateway.support.FakeServices;
import io.github.egeozdemirr.corebank.gateway.support.FakeServicesConfiguration;
import io.github.egeozdemirr.corebank.gateway.support.RedisContainerConfiguration;
import io.github.egeozdemirr.corebank.gateway.support.RedisTestContainer;
import io.github.egeozdemirr.corebank.gateway.support.TestTokenConfiguration;
import io.github.egeozdemirr.corebank.gateway.support.TestTokens;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Supplier;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webtestclient.autoconfigure.AutoConfigureWebTestClient;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.reactive.server.EntityExchangeResult;
import org.springframework.test.web.reactive.server.WebTestClient;

/**
 * The limit per client address (ADR-0015), checked before the token: a client without a token is refused with 429
 * once over it, not 401, and so is one with a valid token. The test client connects from the loopback interface, which
 * these properties trust as a proxy, so each test names its own client in {@code X-Forwarded-For}, as the panel's
 * nginx does; ClientAddressResolverTest covers whose header is believed. A bucket holds 3 requests and refills one per
 * second. The bucket script reads Redis's clock in whole seconds, so requests that cross a second boundary get one more
 * request through; a test's requests take far less than two seconds.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
    "corebank.gateway.rate-limit.client-address.replenish-rate=1",
    "corebank.gateway.rate-limit.client-address.burst-capacity=3",
    "corebank.gateway.client-address.trusted-proxies=127.0.0.1,::1"})
@AutoConfigureWebTestClient
@Import({TestTokenConfiguration.class, RedisContainerConfiguration.class, FakeServicesConfiguration.class})
class ClientAddressRateLimitIT {

    private static final int BURST = 3;
    /** Requests a bucket may gain when a test's requests cross one second of Redis's clock. */
    private static final int ONE_SECOND_BOUNDARY_REFILL = 1;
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

        EntityExchangeResult<byte[]> refused = firstRefused(() -> withoutToken(address));

        assertThat(refused.getResponseHeaders().getFirst(HttpHeaders.RETRY_AFTER)).isEqualTo("1");
        assertThat(refused.getResponseHeaders().getFirst("X-Correlation-Id")).isNotBlank();
        assertThat(JsonPath.<String>read(new String(refused.getResponseBody(), StandardCharsets.UTF_8), "$.errorCode"))
                .isEqualTo("RATE_LIMITED");
        assertThat(services.received()).isEmpty();
    }

    /**
     * A valid token does not get past the limit: it is checked first, and the service is spared (but for a request
     * refilled at a second boundary).
     */
    @Test
    void theLimitAppliesBeforeTheToken() {
        String address = newClient();
        IntStream.range(0, BURST).forEach(request -> withoutToken(address).expectStatus().isUnauthorized());

        firstRefused(() -> withToken(address));

        assertThat(services.received()).hasSizeLessThanOrEqualTo(ONE_SECOND_BOUNDARY_REFILL);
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

        firstRefused(() -> withoutToken(address));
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

        firstRefused(() -> withoutToken(address));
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

    /**
     * Sends the request until it is refused with 429 and returns that answer; it may pass once more than the bucket
     * holds, if the requests crossed a second boundary.
     */
    private static EntityExchangeResult<byte[]> firstRefused(Supplier<WebTestClient.ResponseSpec> request) {
        EntityExchangeResult<byte[]> answer = request.get().expectBody().returnResult();
        for (int refill = 0; refill < ONE_SECOND_BOUNDARY_REFILL && !isRefused(answer); refill++) {
            answer = request.get().expectBody().returnResult();
        }
        assertThat(answer.getStatus().value()).as("refused by the limit")
                .isEqualTo(HttpStatus.TOO_MANY_REQUESTS.value());
        return answer;
    }

    private static boolean isRefused(EntityExchangeResult<byte[]> answer) {
        return answer.getStatus().value() == HttpStatus.TOO_MANY_REQUESTS.value();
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
