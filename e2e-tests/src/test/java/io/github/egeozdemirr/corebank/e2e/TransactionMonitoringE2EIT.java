package io.github.egeozdemirr.corebank.e2e;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import io.github.egeozdemirr.corebank.e2e.support.CorebankClient;
import io.github.egeozdemirr.corebank.e2e.support.CorebankClient.Response;
import io.github.egeozdemirr.corebank.e2e.support.CorebankEnvironment;
import io.github.egeozdemirr.corebank.e2e.support.Databases;
import io.github.egeozdemirr.corebank.e2e.support.KafkaClient;
import io.github.egeozdemirr.corebank.e2e.support.PersonalData;
import io.github.egeozdemirr.corebank.e2e.support.SyntheticTckn;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.UUID;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.Container.ExecResult;

/**
 * aml-monitor's detection runs against the real broker with nothing but its own rights (ADR-0025, ADR-0028): SASL_SSL
 * as its SCRAM user, exactly once, its internal topics created under its own prefix. Each event it reads is
 * remembered by its id in its state store, a rule's match is published as an alert, and none of the events' personal
 * data reaches its log or the alert. The parties of an alerted transfer are kept, encrypted (ADR-0030).
 */
@Tag("aml")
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
    /** The consumer that holds the transfers' parties (ADR-0030), reading P1's transfer topic as aml-monitor's user. */
    private static final Pattern PARTY_HOLD_CONSUMING = Pattern.compile(
            "^corebank_consumer_consuming\\{[^}]*listener=\"party-hold\"[^}]*} 1\\.0$", Pattern.MULTILINE);
    /** The consumer that records each account's customer for the risk score (ADR-0028), on P1's opening topic. */
    private static final Pattern ACCOUNT_CUSTOMERS_CONSUMING = Pattern.compile(
            "^corebank_consumer_consuming\\{[^}]*listener=\"account-customers\"[^}]*} 1\\.0$", Pattern.MULTILINE);
    /** The consumer that keeps each account's holder for re-screening (ADR-0031), on the same topic. */
    private static final Pattern ACCOUNT_HOLDERS_CONSUMING = Pattern.compile(
            "^corebank_consumer_consuming\\{[^}]*listener=\"account-holders\"[^}]*} 1\\.0$", Pattern.MULTILINE);
    /** The deduplication store's changelog (ADR-0010), named after the application id. */
    private static final String SEEN_EVENT_IDS = "corebank.aml-monitor.detection-seen-event-ids-changelog";
    private static final String REPARTITION = "corebank.aml-monitor.detection-account-activity-repartition";
    /** A partition of it whose earliest records are gone: {@code topic:partition:offset}, the offset above 0. */
    private static final Pattern PURGED = Pattern.compile("^" + Pattern.quote(REPARTITION) + ":\\d+:[1-9]\\d*$",
            Pattern.MULTILINE);
    private static final String REFUSED = "TOPIC_AUTHORIZATION_FAILED";
    private static final String KAFKA_ADMIN = "admin";
    private static final String ALERTS = "banking.aml.alerts.v1";
    private static final String CONSUMED_ONE = "Processed a total of 1 messages";
    private static final int CREATED = 201;
    private static final int ACCEPTED = 202;

    private final CorebankEnvironment environment = CorebankEnvironment.get();
    private final CorebankClient client = new CorebankClient(environment);
    private final PersonalData personalData = new PersonalData();
    private final Databases databases = environment.databases();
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
    void partyHold_consumesTheTransfersAsItsOwnUser() {
        await().atMost(EVENTUAL).untilAsserted(() -> assertThat(prometheus()).containsPattern(PARTY_HOLD_CONSUMING));
    }

    @Test
    void accountCustomers_consumeTheOpeningsAsItsOwnUser() {
        await().atMost(EVENTUAL).untilAsserted(() -> assertThat(prometheus())
                .containsPattern(ACCOUNT_CUSTOMERS_CONSUMING));
    }

    @Test
    void accountHolders_areReadFromTheOpeningsAsItsOwnUser() {
        await().atMost(EVENTUAL).untilAsserted(() -> assertThat(prometheus())
                .containsPattern(ACCOUNT_HOLDERS_CONSUMING));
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

    /**
     * Kafka Streams creates its repartition topic without a retention limit and deletes what it has consumed every 30
     * seconds; without the right to delete the topic would grow without end, with nothing but an ERROR line to tell.
     */
    @Test
    void consumedActivities_areDeletedFromTheRepartitionTopic() {
        Response account = client.openAccount("Defne Sentetik Temizlik", SyntheticTckn.next(), "100.00");
        assertThat(account.status()).as(account.body().toString()).isEqualTo(CREATED);

        try (KafkaClient kafka = KafkaClient.start(environment)) {
            String admin = KafkaClient.scram(KAFKA_ADMIN, environment.kafkaAdminPassword());
            await().atMost(EVENTUAL).untilAsserted(() -> assertThat(output(kafka.earliestOffsets(admin, REPARTITION)))
                    .containsPattern(PURGED));
        }
        assertThat(environment.logs(CorebankEnvironment.AML_MONITOR)).doesNotContain(REFUSED);
    }

    /** R04 v1: 35 000 TRY or more out of an account within 7 days of its opening (aml-rules.yml). */
    @Test
    void largeTransferFromANewAccount_raisesAnAlert_withoutPersonalData() {
        Response source = client.openAccount(personalData.remember("Ece Sentetik Yeni Hesap"),
                personalData.remember(SyntheticTckn.next()), "60000.00");
        Response target = client.openAccount(personalData.remember("Ilgaz Sentetik Alıcı"),
                personalData.remember(SyntheticTckn.next()), "100.00");
        assertThat(source.status()).as(source.body().toString()).isEqualTo(CREATED);
        assertThat(target.status()).as(target.body().toString()).isEqualTo(CREATED);
        String sourceAccount = source.text("accountId");
        personalData.remember(source.text("iban"));
        Response transfer = client.createTransfer(sourceAccount, personalData.remember(target.text("iban")),
                "Ilgaz Sentetik Alıcı", "40000.00");
        assertThat(transfer.status()).as(transfer.body().toString()).isIn(CREATED, ACCEPTED);

        try (KafkaClient kafka = KafkaClient.start(environment)) {
            String admin = KafkaClient.scram(KAFKA_ADMIN, environment.kafkaAdminPassword());
            await().atMost(EVENTUAL).untilAsserted(() -> {
                String alerts = output(kafka.consumeAll(admin, ALERTS, "e2e-alerts-check-" + UUID.randomUUID()));
                assertThat(alerts).contains("\"accountId\":\"" + sourceAccount + "\"", "\"ruleId\":\"R04\"");
                assertThat(alerts).doesNotContain(personalData.values().toArray(String[]::new));
            });
        }
        String transferId = transfer.text("transferId");
        await().atMost(EVENTUAL).untilAsserted(() -> assertThat(databases.alertPartiesOfTransfer(transferId))
                .singleElement().satisfies(party -> {
                    assertThat(party.get("state")).isEqualTo("KEPT");
                    assertThat(party.values()).allSatisfy(value -> assertThat(stored(value))
                            .doesNotContain(personalData.values().toArray(String[]::new)));
                }));
        personalData.assertNotLogged(environment);
    }

    /** A stored value as text, so a plain name or IBAN in it would be found. */
    private static String stored(Object value) {
        return value instanceof byte[] bytes ? new String(bytes, StandardCharsets.UTF_8) : String.valueOf(value);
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
