package io.github.egeozdemirr.corebank.gateway;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import io.github.egeozdemirr.corebank.gateway.support.FakeServicesConfiguration;
import io.github.egeozdemirr.corebank.gateway.support.RedisContainerConfiguration;
import io.github.egeozdemirr.corebank.gateway.support.TestTokenConfiguration;
import io.github.egeozdemirr.corebank.gateway.support.TestTokens;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.time.Duration;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webtestclient.autoconfigure.AutoConfigureWebTestClient;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.reactive.server.WebTestClient;

/**
 * The gateway's alarms (ADR-0018) read {@code http_server_requests_seconds}: its 5xx share, its p95 latency and the
 * rate of 401 and 403. Requests the security filter refuses never reach a route, so they are checked here to be counted
 * as well, with their status, and the timer to keep histogram buckets for the percentile.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureWebTestClient
@Import({TestTokenConfiguration.class, RedisContainerConfiguration.class, FakeServicesConfiguration.class})
class GatewayRequestMetricsIT {

    private static final String REQUESTS = "http.server.requests";
    private static final String STATUS = "status";
    /** The observation ends when the response has been written, which can be just after the client has read it. */
    private static final Duration RECORDED = Duration.ofSeconds(5);

    @Autowired
    private WebTestClient client;

    @Autowired
    private MeterRegistry meters;

    @Test
    void requestsRefusedByTheSecurityFilter_areCountedWithTheirStatus() {
        long unauthorizedBefore = requestsWithStatus("401");
        long forbiddenBefore = requestsWithStatus("403");

        client.get().uri("/api/v1/accounts/1").exchange().expectStatus().isUnauthorized();
        client.get().uri("/ops/jobs").header(HttpHeaders.AUTHORIZATION, TestTokens.bearer(validToken()))
                .exchange().expectStatus().isForbidden();

        await().atMost(RECORDED).untilAsserted(() -> {
            assertThat(requestsWithStatus("401")).isEqualTo(unauthorizedBefore + 1);
            assertThat(requestsWithStatus("403")).isEqualTo(forbiddenBefore + 1);
        });
    }

    @Test
    void routedRequests_keepHistogramBucketsForThePercentile() {
        client.get().uri("/api/v1/accounts/1").header(HttpHeaders.AUTHORIZATION, TestTokens.bearer(validToken()))
                .exchange().expectStatus().isOk();

        await().atMost(RECORDED).untilAsserted(() -> assertThat(meters.find(REQUESTS).tag(STATUS, "200").timers())
                .isNotEmpty()
                .allSatisfy(timer -> assertThat(timer.takeSnapshot().histogramCounts()).isNotEmpty()));
    }

    private long requestsWithStatus(String status) {
        return meters.find(REQUESTS).tag(STATUS, status).timers().stream().mapToLong(Timer::count).sum();
    }

    private static String validToken() {
        return TestTokens.validFor(UUID.randomUUID().toString());
    }
}
