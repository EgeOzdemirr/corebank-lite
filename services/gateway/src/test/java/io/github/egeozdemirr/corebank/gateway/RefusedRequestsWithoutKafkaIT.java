package io.github.egeozdemirr.corebank.gateway;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import io.github.egeozdemirr.corebank.gateway.support.FakeServicesConfiguration;
import io.github.egeozdemirr.corebank.gateway.support.RedisContainerConfiguration;
import io.github.egeozdemirr.corebank.gateway.support.TestTokenConfiguration;
import io.github.egeozdemirr.corebank.gateway.support.TestTokens;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Duration;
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
import org.springframework.test.web.reactive.server.WebTestClient;

/**
 * Kafka is away (ADR-0036). "No record, no answer" does not hold for a refusal: if it did, a flood of refused requests
 * during an outage would hold up everybody else's. The gateway goes on answering, a failed send is counted for its
 * alarm, and no log line names the user.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureWebTestClient
@Import({TestTokenConfiguration.class, RedisContainerConfiguration.class, FakeServicesConfiguration.class})
@ExtendWith(OutputCaptureExtension.class)
class RefusedRequestsWithoutKafkaIT {

    private static final String FAILED_SENDS = "corebank.gateway.refusals.failed.sends";
    private static final String LOST = "corebank.gateway.refusals.lost";
    private static final int REFUSALS = 50;
    /** Less than one blocked send (max.block.ms) for all of them together. */
    private static final Duration UNHINDERED = Duration.ofSeconds(1);

    @Autowired
    private WebTestClient client;

    @Autowired
    private MeterRegistry meters;

    /** Other test classes share this gateway, and what they had refused is counted too: only the difference is ours. */
    @Test
    void refusalsAndOtherRequestsAreAnsweredAtOnce(CapturedOutput output) {
        long failedBefore = count(FAILED_SENDS);
        long lostBefore = count(LOST);
        String user = UUID.randomUUID().toString();
        String bearer = TestTokens.bearer(TestTokens.validFor(user));
        client.get().uri("/ops/jobs").header(HttpHeaders.AUTHORIZATION, bearer).exchange()
                .expectStatus().isForbidden();
        await().untilAsserted(() -> assertThat(count(FAILED_SENDS)).isGreaterThan(failedBefore));

        long started = System.nanoTime();
        IntStream.range(0, REFUSALS).forEach(request -> client.get().uri("/ops/jobs")
                .header(HttpHeaders.AUTHORIZATION, bearer).exchange().expectStatus().isForbidden());
        client.get().uri("/api/v1/accounts/1").header(HttpHeaders.AUTHORIZATION, bearer).exchange()
                .expectStatus().isOk();

        assertThat(Duration.ofNanos(System.nanoTime() - started)).isLessThan(UNHINDERED);
        assertThat(count(LOST)).isEqualTo(lostBefore);
        assertThat(output.getAll()).contains("A refused request is not recorded yet and is sent again: errorType=")
                .doesNotContain(user);
    }

    private long count(String meter) {
        return (long) meters.get(meter).counter().count();
    }
}
