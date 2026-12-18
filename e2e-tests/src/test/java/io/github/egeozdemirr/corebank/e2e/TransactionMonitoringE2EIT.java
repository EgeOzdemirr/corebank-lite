package io.github.egeozdemirr.corebank.e2e;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import io.github.egeozdemirr.corebank.e2e.support.CorebankClient;
import io.github.egeozdemirr.corebank.e2e.support.CorebankClient.Response;
import io.github.egeozdemirr.corebank.e2e.support.CorebankEnvironment;
import io.github.egeozdemirr.corebank.e2e.support.KafkaClient;
import io.github.egeozdemirr.corebank.e2e.support.PersonalData;
import io.github.egeozdemirr.corebank.e2e.support.SyntheticTckn;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.Container.ExecResult;

/**
 * aml-monitor's detection runs against the real broker with nothing but its own rights (ADR-0025, ADR-0028): SASL_SSL
 * as its SCRAM user, exactly once, its internal topics created under its own prefix. Each event it reads is
 * remembered by its id in its state store, and none of the event's personal data reaches its log.
 */
class TransactionMonitoringE2EIT {

    private static final Duration EVENTUAL = Duration.ofSeconds(90);
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(10);
    private static final String PROMETHEUS = "/actuator/prometheus";
    private static final Pattern CONSUMING = Pattern.compile(
            "^corebank_consumer_consuming\\{[^}]*consumer=\"corebank.aml-monitor.detection\"[^}]*} 1\\.0$",
            Pattern.MULTILINE);
    /** The alert store's listener (ADR-0028); Kafka refusing its user or its topic would set it to 0. */
    private static final Pattern ALERT_STORE_CONSUMING = Pattern.compile(
            "^corebank_consumer_consuming\\{[^}]*listener=\"alert-store\"[^}]*} 1\\.0$", Pattern.MULTILINE);
    /** The deduplication store's changelog (ADR-0010), named after the application id. */
    private static final String SEEN_EVENT_IDS = "corebank.aml-monitor.detection-seen-event-ids-changelog";
    private static final String KAFKA_ADMIN = "admin";
    private static final String CONSUMED_ONE = "Processed a total of 1 messages";
    private static final int CREATED = 201;

    private final CorebankEnvironment environment = CorebankEnvironment.get();
    private final CorebankClient client = new CorebankClient(environment);
    private final PersonalData personalData = new PersonalData();
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(REQUEST_TIMEOUT).build();

    @Test
    void detection_consumesAsItsOwnUserExactlyOnce() {
        await().atMost(EVENTUAL).untilAsserted(() -> assertThat(prometheus()).containsPattern(CONSUMING));
    }

    @Test
    void alertStore_consumesTheAlertsAsItsOwnUser() {
        await().atMost(EVENTUAL).untilAsserted(() -> assertThat(prometheus()).containsPattern(ALERT_STORE_CONSUMING));
    }

    @Test
    void openedAccount_isRememberedByItsEventId_withoutPersonalDataInTheLog() {
        Response account = client.openAccount(personalData.remember("Deniz Sentetik İzleme"),
                personalData.remember(SyntheticTckn.next()), "100.00");
        assertThat(account.status()).as(account.body().toString()).isEqualTo(CREATED);
        personalData.remember(account.text("iban"));

        try (KafkaClient kafka = KafkaClient.start(environment)) {
            String admin = KafkaClient.scram(KAFKA_ADMIN, environment.kafkaAdminPassword());
            await().atMost(EVENTUAL).untilAsserted(() -> assertThat(output(kafka.consumeOne(admin, SEEN_EVENT_IDS,
                    "e2e-seen-event-ids-check"))).contains(CONSUMED_ONE));
        }
        personalData.assertNotLogged(environment);
    }

    private String prometheus() throws IOException, InterruptedException {
        URI uri = URI.create(environment.managementUrl(CorebankEnvironment.AML_MONITOR) + PROMETHEUS);
        return http.send(HttpRequest.newBuilder(uri).timeout(REQUEST_TIMEOUT).GET().build(),
                HttpResponse.BodyHandlers.ofString()).body();
    }

    private static String output(ExecResult result) {
        return result.getStdout() + result.getStderr();
    }
}
