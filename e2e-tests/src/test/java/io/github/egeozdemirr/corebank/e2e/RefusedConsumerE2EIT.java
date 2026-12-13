package io.github.egeozdemirr.corebank.e2e;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import io.github.egeozdemirr.corebank.e2e.support.CorebankClient;
import io.github.egeozdemirr.corebank.e2e.support.CorebankClient.Response;
import io.github.egeozdemirr.corebank.e2e.support.CorebankEnvironment;
import io.github.egeozdemirr.corebank.e2e.support.Databases;
import io.github.egeozdemirr.corebank.e2e.support.KafkaClient;
import io.github.egeozdemirr.corebank.e2e.support.SyntheticTckn;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.Container.ExecResult;

/**
 * A consumer that Kafka refuses keeps retrying and loses nothing (ADR-0010, libs/consumers). audit-service starts
 * while Kafka does not know its user, as after a recreated broker before kafka-init has run. Its consumer does not
 * stop: the metric says it is not consuming, and once its user exists again it records every event published
 * meanwhile, from its committed offset, in one valid chain.
 */
class RefusedConsumerE2EIT {

    private static final Duration EVENTUAL = Duration.ofSeconds(60);
    /** Longer than two retry intervals (10 s, corebank.consumers.auth-retry-interval). */
    private static final Duration REFUSED_FOR = Duration.ofSeconds(25);
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(10);
    private static final String KAFKA_ADMIN = "admin";
    private static final String PROMETHEUS = "/actuator/prometheus";
    private static final Pattern CONSUMING = Pattern.compile(
            "^corebank_consumer_consuming\\{[^}]*consumer=\"audit-trail-0\"[^}]*} (\\S+)$", Pattern.MULTILINE);
    private static final String CONSUMING_VALUE = "1.0";
    private static final String NOT_CONSUMING_VALUE = "0.0";

    private final CorebankEnvironment environment = CorebankEnvironment.get();
    private final CorebankClient client = new CorebankClient(environment);
    private final Databases databases = environment.databases();
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(REQUEST_TIMEOUT).build();

    @AfterAll
    static void keepLogs() {
        CorebankEnvironment.get().saveLogs(Path.of("target", "e2e-logs"));
    }

    @Test
    void consumerRefusedByKafka_keepsRetryingAndRecordsEveryEventOnceAccepted()
            throws IOException, InterruptedException {
        try (KafkaClient kafka = KafkaClient.start(environment)) {
            String admin = KafkaClient.scram(KAFKA_ADMIN, environment.kafkaAdminPassword());
            assertSucceeded(kafka.removeScramUser(admin, CorebankEnvironment.AUDIT_SERVICE));
            Response source;
            Response target;
            Response transfer;
            try {
                environment.kill(CorebankEnvironment.AUDIT_SERVICE);
                environment.start(CorebankEnvironment.AUDIT_SERVICE);

                source = client.openAccount("Arda Sentetik Bekleyen", SyntheticTckn.next(), "1000.00");
                target = client.openAccount("Duru Sentetik Bekleyen", SyntheticTckn.next(), null);
                transfer = client.createTransfer(source.text("accountId"), target.text("iban"),
                        "Duru Sentetik Bekleyen", "10.00");
                assertThat(transfer.text("status")).isEqualTo("POSTED");

                await().atMost(EVENTUAL).untilAsserted(() -> assertThat(consumingValue())
                        .isEqualTo(NOT_CONSUMING_VALUE));
                await().during(REFUSED_FOR).atMost(REFUSED_FOR.plus(REQUEST_TIMEOUT)).untilAsserted(() ->
                        assertThat(databases.auditRecordsOfCorrelations(source.correlationId(),
                                target.correlationId(), transfer.correlationId())).isEmpty());
                String logs = environment.logs(CorebankEnvironment.AUDIT_SERVICE);
                assertThat(logs).contains("keeps retrying").doesNotContain("Fatal consumer exception");
            } finally {
                assertSucceeded(kafka.addScramUser(admin, CorebankEnvironment.AUDIT_SERVICE,
                        environment.kafkaPassword(CorebankEnvironment.AUDIT_SERVICE)));
            }

            // In any order: a backlog is read from several topics at once, and Kafka keeps order only within a
            // partition of one topic (ADR-0007), so the trail may record the approval before the request.
            await().atMost(EVENTUAL).untilAsserted(() -> {
                assertThat(eventTypesOf(source)).containsExactly("AccountOpened");
                assertThat(eventTypesOf(target)).containsExactly("AccountOpened");
                assertThat(eventTypesOf(transfer))
                        .containsExactlyInAnyOrder("TransferRequested", "TransferApproved", "TransferPosted");
            });
            assertThat(consumingValue()).isEqualTo(CONSUMING_VALUE);
            assertThat(client.verifyAuditTrail().text("status")).isEqualTo("VALID");
        }
    }

    private List<Object> eventTypesOf(Response request) {
        return databases.auditRecordsOfCorrelations(request.correlationId()).stream()
                .map((Map<String, Object> row) -> row.get("event_type")).toList();
    }

    /** The value of audit-service's consuming gauge for its consumer, from its management port (ADR-0018). */
    private String consumingValue() throws IOException, InterruptedException {
        HttpResponse<String> metrics = http.send(HttpRequest.newBuilder(URI.create(
                        environment.managementUrl(CorebankEnvironment.AUDIT_SERVICE) + PROMETHEUS))
                .timeout(REQUEST_TIMEOUT).build(), HttpResponse.BodyHandlers.ofString());
        return CONSUMING.matcher(metrics.body()).results().map(match -> match.group(1)).findFirst()
                .orElse("missing");
    }

    private static void assertSucceeded(ExecResult result) {
        assertThat(result.getExitCode()).as(result.getStderr()).isZero();
    }
}
