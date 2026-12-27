package io.github.egeozdemirr.corebank.e2e;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import io.github.egeozdemirr.corebank.e2e.support.CorebankEnvironment;
import io.github.egeozdemirr.corebank.e2e.support.KafkaClient;
import java.time.Duration;
import java.util.List;
import java.util.regex.Pattern;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.Container.ExecResult;

/**
 * Kafka's access control lists (ADR-0025, infra/kafka/acls.sh): a service may write only its own topics and its own
 * dead-letter topic, and read only the topics it consumes, as a member of a group under its own prefix
 * {@code corebank.<service>.} (ADR-0010). Each refusal has an allowed counterpart, so a refusal never passes because
 * the client failed for another reason. Nothing is written to an event topic: a test message there would reach
 * audit-service, notification-service and aml-monitor as an invalid event.
 */
class KafkaAccessControlE2EIT {

    private static final String POSTED = "banking.transfers.posted.v1";
    private static final String REQUESTED = "banking.transfers.requested.v1";
    private static final String CONSENT_GRANTED = "banking.consents.granted.v1";
    private static final String PAYMENT_INITIATED = "banking.payments.initiated.v1";
    private static final String AUDIT_DEAD_LETTERS = "banking.dlt.audit-service";
    private static final String NOTIFICATION_DEAD_LETTERS = "banking.dlt.notification-service";
    private static final String NOTIFICATION_GROUP = "corebank.notification-service.e2e-access-check";
    /** Not under notification-service's prefix, though it names the service. */
    private static final String FOREIGN_GROUP = "notification-service-e2e-access-check";
    private static final String AUDIT_GROUP = "corebank.audit-service.e2e-access-check";
    private static final String AML_MONITOR_GROUP = "corebank.aml-monitor.e2e-access-check";
    private static final String AML_MONITOR_DEAD_LETTERS = "banking.dlt.aml-monitor";
    private static final String ALERTS = "banking.aml.alerts.v1";
    private static final String WHITELIST = "banking.aml.whitelist.v1";
    private static final String SUPPRESSIONS = "banking.aml.suppressions.v1";
    private static final String ALERT_TRIAGE = "banking.aml.alert-triage.v1";
    private static final String CASES = "banking.aml.cases.v1";
    private static final String REVEALS = "banking.aml.personal-data-revealed.v1";
    private static final String EVIDENCE_PACKS = "banking.aml.evidence-pack-generated.v1";
    private static final String EVIDENCE_OPENINGS = "banking.aml.evidence-key-revealed.v1";
    private static final String EVIDENCE_SHREDDINGS = "banking.aml.evidence-key-destroyed.v1";
    private static final String RECORD_DELETIONS = "banking.aml.case-record-deleted.v1";
    private static final String REFUSED_NAMES = "banking.aml.party-name-refused.v1";
    private static final String REFUSED_ACCESS = "banking.access.refused.v1";
    private static final String GATEWAY_GROUP = "corebank.gateway.e2e-access-check";
    private static final String ITGC_GROUP = "corebank.itgc-controls.e2e-access-check";
    private static final String ITGC_DEAD_LETTERS = "banking.dlt.itgc-controls";
    /** Under itgc-controls' own prefix: nobody else may announce a control's result. */
    private static final String ITGC_EVENT = "banking.itgc.control-run.v1";
    /** Another service's internal topic name: aml-monitor may create topics only under its own prefix. */
    private static final String FOREIGN_INTERNAL_TOPIC = "corebank.audit-service.e2e-access-check";
    /** The topic detection repartitions by account; Kafka Streams creates it once aml-monitor's detection starts. */
    private static final String REPARTITION = "corebank.aml-monitor.detection-account-activity-repartition";
    private static final Duration DETECTION_STARTED = Duration.ofSeconds(90);
    private static final Pattern REFUSED = Pattern.compile("(?i)authorization(Exception| failed)");
    private static final String CONSUMED = "Processed a total of";
    private static final String DELETED = "low_watermark";

    private static final CorebankEnvironment ENVIRONMENT = CorebankEnvironment.get();
    private static KafkaClient client;

    @BeforeAll
    static void startClient() {
        client = KafkaClient.start(ENVIRONMENT);
    }

    @AfterAll
    static void stopClient() {
        client.close();
    }

    @Test
    void aConsumerWritesItsOwnDeadLetterTopic() {
        assertAllowed(client.produce(as(CorebankEnvironment.AUDIT_SERVICE), AUDIT_DEAD_LETTERS));
    }

    @Test
    void aConsumerCannotWriteAnotherServicesDeadLetterTopic() {
        assertRefused(client.produce(as(CorebankEnvironment.AUDIT_SERVICE), NOTIFICATION_DEAD_LETTERS));
    }

    @Test
    void notificationServiceCannotPublishATransferEvent() {
        assertRefused(client.produce(as(CorebankEnvironment.NOTIFICATION_SERVICE), POSTED));
    }

    @Test
    void accountServiceCannotPublishATransferEvent() {
        assertRefused(client.produce(as(CorebankEnvironment.ACCOUNT_SERVICE), POSTED));
    }

    @Test
    void openBankingServiceCannotPublishATransferEvent() {
        assertRefused(client.produce(as(CorebankEnvironment.OPEN_BANKING_SERVICE), POSTED));
    }

    @Test
    void transferServiceCannotPublishAConsentEvent() {
        assertRefused(client.produce(as(CorebankEnvironment.TRANSFER_SERVICE), CONSENT_GRANTED));
    }

    /** Only open-banking-service names a payment initiated (ADR-0026); transfer-service names only transfers. */
    @Test
    void transferServiceCannotPublishAPaymentEvent() {
        assertRefused(client.produce(as(CorebankEnvironment.TRANSFER_SERVICE), PAYMENT_INITIATED));
    }

    @Test
    void auditServiceReadsThePaymentTopic() {
        assertConsumed(client.consumeOne(as(CorebankEnvironment.AUDIT_SERVICE), PAYMENT_INITIATED, AUDIT_GROUP));
    }

    /** audit-service keeps every catalog topic in its trail, the consent topic included (ADR-0026). */
    @Test
    void auditServiceReadsTheConsentTopic() {
        assertConsumed(client.consumeOne(as(CorebankEnvironment.AUDIT_SERVICE), CONSENT_GRANTED, AUDIT_GROUP));
    }

    @Test
    void notificationServiceReadsANotifiedTopicInItsOwnGroup() {
        assertConsumed(client.consumeOne(as(CorebankEnvironment.NOTIFICATION_SERVICE), POSTED, NOTIFICATION_GROUP));
    }

    @Test
    void notificationServiceCannotReadInAGroupOutsideItsPrefix() {
        assertRefused(client.consumeOne(as(CorebankEnvironment.NOTIFICATION_SERVICE), POSTED, FOREIGN_GROUP));
    }

    @Test
    void notificationServiceCannotReadATopicItDoesNotConsume() {
        assertRefused(client.consumeOne(as(CorebankEnvironment.NOTIFICATION_SERVICE), REQUESTED,
                NOTIFICATION_GROUP));
    }

    @Test
    void auditServiceReadsAnEventTopic() {
        assertConsumed(client.consumeOne(as(CorebankEnvironment.AUDIT_SERVICE), POSTED, AUDIT_GROUP));
    }

    @Test
    void auditServiceCannotReadNotificationServicesDeadLetters() {
        assertRefused(client.consumeOne(as(CorebankEnvironment.AUDIT_SERVICE), NOTIFICATION_DEAD_LETTERS,
                AUDIT_GROUP));
    }

    /** aml-monitor reads what its detection consumes (ADR-0028), in a group under its own prefix. */
    @Test
    void amlMonitorReadsAMonitoredTopicInItsOwnGroup() {
        assertConsumed(client.consumeOne(as(CorebankEnvironment.AML_MONITOR), POSTED, AML_MONITOR_GROUP));
    }

    @Test
    void amlMonitorCannotReadATopicItDoesNotMonitor() {
        assertRefused(client.consumeOne(as(CorebankEnvironment.AML_MONITOR), REQUESTED, AML_MONITOR_GROUP));
    }

    @Test
    void amlMonitorCannotPublishATransferEvent() {
        assertRefused(client.produce(as(CorebankEnvironment.AML_MONITOR), POSTED));
    }

    @Test
    void amlMonitorWritesItsOwnDeadLetterTopic() {
        assertAllowed(client.produce(as(CorebankEnvironment.AML_MONITOR), AML_MONITOR_DEAD_LETTERS));
    }

    /** Only aml-monitor's detection publishes alerts; TransactionMonitoringE2EIT shows it can (ADR-0028). */
    @Test
    void aP1ServiceCannotPublishAnAlert() {
        assertRefused(client.produce(as(CorebankEnvironment.TRANSFER_SERVICE), ALERTS));
    }

    /** Only aml-monitor and the audit trail read P4's events. */
    @Test
    void notificationServiceCannotReadTheAlerts() {
        assertRefused(client.consumeOne(as(CorebankEnvironment.NOTIFICATION_SERVICE), ALERTS, NOTIFICATION_GROUP));
    }

    /** A forged whitelist entry would keep a sanctions match from raising its alert (ADR-0031). */
    @Test
    void nobodyButAmlMonitorWritesTheWhitelist() {
        assertRefused(client.produce(as(CorebankEnvironment.TRANSFER_SERVICE), WHITELIST));
        assertRefused(client.produce(as(CorebankEnvironment.AUDIT_SERVICE), WHITELIST));
    }

    /** The control on second approvers reads these topics (ADR-0032), so nobody else may put a closure into them. */
    @Test
    void onlyAmlMonitorWritesWhatIsDecidedAboutAlertsAndCases() {
        assertAllowed(client.produce(as(CorebankEnvironment.AML_MONITOR), ALERT_TRIAGE));
        assertAllowed(client.produce(as(CorebankEnvironment.AML_MONITOR), CASES));
        assertAllowed(client.produce(as(CorebankEnvironment.AML_MONITOR), REVEALS));
        assertAllowed(client.produce(as(CorebankEnvironment.AML_MONITOR), EVIDENCE_PACKS));
        assertAllowed(client.produce(as(CorebankEnvironment.AML_MONITOR), EVIDENCE_OPENINGS));
        assertAllowed(client.produce(as(CorebankEnvironment.AML_MONITOR), EVIDENCE_SHREDDINGS));
        assertAllowed(client.produce(as(CorebankEnvironment.AML_MONITOR), RECORD_DELETIONS));
        assertAllowed(client.produce(as(CorebankEnvironment.AML_MONITOR), REFUSED_NAMES));
        assertRefused(client.produce(as(CorebankEnvironment.TRANSFER_SERVICE), ALERT_TRIAGE));
        assertRefused(client.produce(as(CorebankEnvironment.TRANSFER_SERVICE), CASES));
    }

    /** It records its suppressions for the audit trail; nothing of its own reads them back. */
    @Test
    void amlMonitorCannotReadItsSuppressions() {
        assertRefused(client.consumeOne(as(CorebankEnvironment.AML_MONITOR), SUPPRESSIONS, AML_MONITOR_GROUP));
    }

    @Test
    void amlMonitorCannotWriteUnderAnotherServicesPrefix() {
        assertRefused(client.produce(as(CorebankEnvironment.AML_MONITOR), FOREIGN_INTERNAL_TOPIC));
    }

    /** Kafka Streams deletes the records it has consumed from its repartition topic, which has no retention limit. */
    @Test
    void amlMonitorDeletesRecordsOfItsOwnInternalTopic() {
        await().atMost(DETECTION_STARTED).untilAsserted(() -> {
            ExecResult result = client.deleteRecordsBefore(as(CorebankEnvironment.AML_MONITOR), REPARTITION, 0);
            assertAllowed(result);
            assertThat(output(result)).contains(DELETED);
        });
    }

    /** itgc-controls reads what its controls test, in a group under its own prefix, and nothing else (ADR-0033). */
    @Test
    void itgcControlsReadsOnlyTheTopicsItsControlsTest() {
        String itgcControls = as(CorebankEnvironment.ITGC_CONTROLS);

        assertConsumed(client.consumeOne(itgcControls, POSTED, ITGC_GROUP));
        assertConsumed(client.consumeOne(itgcControls, CASES, ITGC_GROUP));
        assertRefused(client.consumeOne(itgcControls, REQUESTED, ITGC_GROUP));
        assertRefused(client.consumeOne(itgcControls, REVEALS, ITGC_GROUP));
        assertRefused(client.consumeOne(itgcControls, POSTED, AML_MONITOR_GROUP));
    }

    /** Whoever tests a system does not write what it reads or publishes (ADR-0033); its dead letters are its own. */
    @Test
    void itgcControlsWritesNothingToTheSystemsItTests() {
        String itgcControls = as(CorebankEnvironment.ITGC_CONTROLS);

        assertAllowed(client.produce(itgcControls, ITGC_DEAD_LETTERS));
        assertRefused(client.produce(itgcControls, POSTED));
        assertRefused(client.produce(itgcControls, CASES));
        assertRefused(client.produce(itgcControls, WHITELIST));
        assertRefused(client.produce(itgcControls, AUDIT_DEAD_LETTERS));
        assertRefused(client.deleteRecordsBefore(itgcControls, POSTED, 0));
    }

    /** The other way round: what is tested does not write the tests' results. */
    @Test
    void amlMonitorCannotWriteWhatItgcControlsPublishes() {
        assertRefused(client.produce(as(CorebankEnvironment.AML_MONITOR), ITGC_EVENT));
        assertRefused(client.produce(as(CorebankEnvironment.AML_MONITOR), ITGC_DEAD_LETTERS));
    }

    /**
     * The gateway is the one service everybody outside can reach (ADR-0036): whoever took it over could write refusals,
     * and neither a business event nor a dead letter.
     */
    @Test
    void theGatewayWritesTheRequestsItRefusedAndNothingElse() {
        String gateway = as(CorebankEnvironment.GATEWAY);

        assertAllowed(client.produce(gateway, REFUSED_ACCESS));
        for (String topic : List.of(POSTED, CONSENT_GRANTED, PAYMENT_INITIATED, ALERTS, WHITELIST, ITGC_EVENT,
                AUDIT_DEAD_LETTERS)) {
            assertRefused(client.produce(gateway, topic));
        }
        assertRefused(client.deleteRecordsBefore(gateway, REFUSED_ACCESS, 0));
    }

    /** Not even its own topic, and in no group; the audit trail, whose reading is allowed, shows the topic is there. */
    @Test
    void theGatewayReadsNoTopic() {
        String gateway = as(CorebankEnvironment.GATEWAY);

        assertRefused(client.consumeOneWithoutAGroup(gateway, REFUSED_ACCESS));
        assertRefused(client.consumeOneWithoutAGroup(gateway, POSTED));
        assertRefused(client.consumeOne(gateway, REFUSED_ACCESS, GATEWAY_GROUP));
        assertConsumed(client.consumeOneWithoutAGroup(as(CorebankEnvironment.AUDIT_SERVICE), REFUSED_ACCESS));
    }

    /** A forged refusal would put an innocent user on record. */
    @Test
    void nobodyButTheGatewayWritesRefusedRequests() {
        assertRefused(client.produce(as(CorebankEnvironment.ACCOUNT_SERVICE), REFUSED_ACCESS));
        assertRefused(client.produce(as(CorebankEnvironment.TRANSFER_SERVICE), REFUSED_ACCESS));
        assertRefused(client.produce(as(CorebankEnvironment.AUDIT_SERVICE), REFUSED_ACCESS));
    }

    /** It reads this topic, so only the missing right to delete can refuse it. */
    @Test
    void amlMonitorCannotDeleteTransferEvents() {
        ExecResult result = client.deleteRecordsBefore(as(CorebankEnvironment.AML_MONITOR), POSTED, 0);
        assertRefused(result);
        assertThat(output(result)).doesNotContain(DELETED);
    }

    private static String as(String service) {
        return KafkaClient.scram(service, ENVIRONMENT.kafkaPassword(service));
    }

    private static void assertAllowed(ExecResult result) {
        assertThat(output(result)).doesNotContainPattern(REFUSED);
        assertThat(result.getExitCode()).as(output(result)).isZero();
    }

    /** The topic may be empty when this runs; a consumer let in reports how many it read, possibly none. */
    private static void assertConsumed(ExecResult result) {
        assertAllowed(result);
        assertThat(output(result)).contains(CONSUMED);
    }

    private static void assertRefused(ExecResult result) {
        assertThat(output(result)).containsPattern(REFUSED);
    }

    private static String output(ExecResult result) {
        return result.getStdout() + result.getStderr();
    }
}
