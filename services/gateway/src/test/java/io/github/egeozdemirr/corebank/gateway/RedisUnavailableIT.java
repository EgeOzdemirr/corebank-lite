package io.github.egeozdemirr.corebank.gateway;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.egeozdemirr.corebank.gateway.support.FakeServices;
import io.github.egeozdemirr.corebank.gateway.support.FakeServicesConfiguration;
import io.github.egeozdemirr.corebank.gateway.support.TestTokenConfiguration;
import io.github.egeozdemirr.corebank.gateway.support.TestTokens;
import io.micrometer.core.instrument.MeterRegistry;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.ServerSocket;
import java.util.UUID;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webtestclient.autoconfigure.AutoConfigureWebTestClient;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;

/**
 * Redis is down (ADR-0015): the limiter fails open. Requests pass to the services instead of being refused, and each
 * says so in one WARN line per limit (client address and user) that names the limit and the error type, never the
 * user, the token or the address, and is counted per limit for the fail-open alarm (ADR-0018). Payments are still
 * protected: transfer-service's idempotency store fails closed (ADR-0006).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureWebTestClient
@Import({TestTokenConfiguration.class, FakeServicesConfiguration.class})
@ExtendWith(OutputCaptureExtension.class)
class RedisUnavailableIT {

    private static final int MORE_THAN_ANY_BURST = 6;

    @Autowired
    private WebTestClient client;

    @Autowired
    private FakeServices services;

    @Autowired
    private MeterRegistry meters;

    @DynamicPropertySource
    static void redisNobodyListensOn(DynamicPropertyRegistry registry) {
        registry.add("spring.data.redis.host", () -> "127.0.0.1");
        registry.add("spring.data.redis.port", RedisUnavailableIT::closedPort);
    }

    @Test
    void requestsPassWithAWarningThatNamesNoUser(CapturedOutput output) {
        String user = UUID.randomUUID().toString();
        String token = TestTokens.validFor(user);

        IntStream.range(0, MORE_THAN_ANY_BURST).forEach(request -> client.get().uri("/api/v1/accounts/1")
                .header(HttpHeaders.AUTHORIZATION, TestTokens.bearer(token))
                .exchange()
                .expectStatus().isOk());

        assertThat(services.received()).hasSize(MORE_THAN_ANY_BURST);
        assertThat(output.getAll())
                .contains("WARN")
                .contains("Rate limit not checked, request let through (fail open): limit=standard errorType=")
                .contains("Rate limit not checked, request let through (fail open): limit=client-address errorType=")
                .doesNotContain(user)
                .doesNotContain(token)
                // JSON lines (ADR-0019) without the field account-service and transfer-service exclude explicitly.
                .contains("\"ecs\"")
                .doesNotContain("\"actorUserId\"");
        assertThat(failOpenCount("client-address")).isEqualTo(MORE_THAN_ANY_BURST);
        assertThat(failOpenCount("standard")).isEqualTo(MORE_THAN_ANY_BURST);
        assertThat(failOpenCount("transfer-write")).isZero();
    }

    private long failOpenCount(String limit) {
        return (long) meters.get("corebank.gateway.rate.limit.fail.open").tag("limit", limit).counter().count();
    }

    /** A port that was free a moment ago: connecting to it is refused at once. */
    private static int closedPort() {
        try (ServerSocket socket = new ServerSocket(0)) {
            return socket.getLocalPort();
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }
}
