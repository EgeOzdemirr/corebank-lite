package io.github.egeozdemirr.corebank.e2e;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import io.github.egeozdemirr.corebank.e2e.probe.AccessProbe.Answer;
import io.github.egeozdemirr.corebank.e2e.support.CorebankEnvironment;
import io.github.egeozdemirr.corebank.e2e.support.KafkaAccess;
import io.github.egeozdemirr.corebank.e2e.support.KafkaAccess.Attempt;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * Kafka's access control lists (ADR-0025, infra/kafka/acls.sh): a service may write only its own topics and its own
 * dead-letter topic, and read only the topics it consumes, as a member of a group under its own prefix
 * {@code corebank.<service>.} (ADR-0010). Each refusal has an allowed counterpart, so a refusal never passes because
 * the client failed for another reason. Nothing is written to an event topic: a test message there would reach
 * audit-service, notification-service and aml-monitor as an invalid event.
 */
@Tag("controls")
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
    private static final String AML_VIEWS = "banking.aml.viewed.v1";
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
    /** No service has a right to it, so every user's try is refused and named in the broker's log. */
    private static final String NOBODYS_TOPIC = "corebank.nobody.e2e-access-check";

    private static final CorebankEnvironment ENVIRONMENT = CorebankEnvironment.get();
    private static KafkaAccess access;

    @BeforeAll
    static void startProbe() {
        access = KafkaAccess.start(ENVIRONMENT);
    }

    @AfterAll
    static void stopProbe() {
        access.close();
    }

    /**
     * All tries come from one process, so this shows that none of them borrows another user's login: the broker's own
     * log names who it refused.
     */
    @Test
    void everyTryReachesTheBrokerAsItsOwnUser() {
        for (String user : ENVIRONMENT.kafkaUsers()) {
            String topic = NOBODYS_TOPIC + "." + user;

            assertRefused(access.produce(user, topic));

            assertThat(ENVIRONMENT.kafkaRefusals()).filteredOn(refusal -> refusal.contains(topic)).isNotEmpty()
                    .allSatisfy(refusal -> assertThat(refusal).contains("Principal = User:" + user + " is Denied "));
        }
    }

    @Test
    void aConsumerWritesItsOwnDeadLetterTopic() {
        assertAllowed(access.produce(CorebankEnvironment.AUDIT_SERVICE, AUDIT_DEAD_LETTERS));
    }

    @Test
    void aConsumerCannotWriteAnotherServicesDeadLetterTopic() {
        assertRefused(access.produce(CorebankEnvironment.AUDIT_SERVICE, NOTIFICATION_DEAD_LETTERS));
    }

    @Test
    void notificationServiceCannotPublishATransferEvent() {
        assertRefused(access.produce(CorebankEnvironment.NOTIFICATION_SERVICE, POSTED));
    }

    @Test
    void accountServiceCannotPublishATransferEvent() {
        assertRefused(access.produce(CorebankEnvironment.ACCOUNT_SERVICE, POSTED));
    }

    @Test
    void openBankingServiceCannotPublishATransferEvent() {
        assertRefused(access.produce(CorebankEnvironment.OPEN_BANKING_SERVICE, POSTED));
    }

    @Test
    void transferServiceCannotPublishAConsentEvent() {
        assertRefused(access.produce(CorebankEnvironment.TRANSFER_SERVICE, CONSENT_GRANTED));
    }

    /** Only open-banking-service names a payment initiated (ADR-0026); transfer-service names only transfers. */
    @Test
    void transferServiceCannotPublishAPaymentEvent() {
        assertRefused(access.produce(CorebankEnvironment.TRANSFER_SERVICE, PAYMENT_INITIATED));
    }

    @Test
    void auditServiceReadsThePaymentTopic() {
        assertAllowed(access.consume(CorebankEnvironment.AUDIT_SERVICE, PAYMENT_INITIATED, AUDIT_GROUP));
    }

    /** audit-service keeps every catalog topic in its trail, the consent topic included (ADR-0026). */
    @Test
    void auditServiceReadsTheConsentTopic() {
        assertAllowed(access.consume(CorebankEnvironment.AUDIT_SERVICE, CONSENT_GRANTED, AUDIT_GROUP));
    }

    @Test
    void notificationServiceReadsANotifiedTopicInItsOwnGroup() {
        assertAllowed(access.consume(CorebankEnvironment.NOTIFICATION_SERVICE, POSTED, NOTIFICATION_GROUP));
    }

    @Test
    void notificationServiceCannotReadInAGroupOutsideItsPrefix() {
        assertRefused(access.consume(CorebankEnvironment.NOTIFICATION_SERVICE, POSTED, FOREIGN_GROUP));
    }

    @Test
    void notificationServiceCannotReadATopicItDoesNotConsume() {
        assertRefused(access.consume(CorebankEnvironment.NOTIFICATION_SERVICE, REQUESTED,
                NOTIFICATION_GROUP));
    }

    @Test
    void auditServiceReadsAnEventTopic() {
        assertAllowed(access.consume(CorebankEnvironment.AUDIT_SERVICE, POSTED, AUDIT_GROUP));
    }

    @Test
    void auditServiceCannotReadNotificationServicesDeadLetters() {
        assertRefused(access.consume(CorebankEnvironment.AUDIT_SERVICE, NOTIFICATION_DEAD_LETTERS,
                AUDIT_GROUP));
    }

    /** aml-monitor reads what its detection consumes (ADR-0028), in a group under its own prefix. */
    @Test
    void amlMonitorReadsAMonitoredTopicInItsOwnGroup() {
        assertAllowed(access.consume(CorebankEnvironment.AML_MONITOR, POSTED, AML_MONITOR_GROUP));
    }

    @Test
    void amlMonitorCannotReadATopicItDoesNotMonitor() {
        assertRefused(access.consume(CorebankEnvironment.AML_MONITOR, REQUESTED, AML_MONITOR_GROUP));
    }

    @Test
    void amlMonitorCannotPublishATransferEvent() {
        assertRefused(access.produce(CorebankEnvironment.AML_MONITOR, POSTED));
    }

    @Test
    void amlMonitorWritesItsOwnDeadLetterTopic() {
        assertAllowed(access.produce(CorebankEnvironment.AML_MONITOR, AML_MONITOR_DEAD_LETTERS));
    }

    /** Only aml-monitor's detection publishes alerts; TransactionMonitoringE2EIT shows it can (ADR-0028). */
    @Test
    void aP1ServiceCannotPublishAnAlert() {
        assertRefused(access.produce(CorebankEnvironment.TRANSFER_SERVICE, ALERTS));
    }

    /** Only aml-monitor and the audit trail read P4's events. */
    @Test
    void notificationServiceCannotReadTheAlerts() {
        assertRefused(access.consume(CorebankEnvironment.NOTIFICATION_SERVICE, ALERTS, NOTIFICATION_GROUP));
    }

    /** A forged whitelist entry would keep a sanctions match from raising its alert (ADR-0031). */
    @Test
    void nobodyButAmlMonitorWritesTheWhitelist() {
        assertRefused(access.produce(CorebankEnvironment.TRANSFER_SERVICE, WHITELIST));
        assertRefused(access.produce(CorebankEnvironment.AUDIT_SERVICE, WHITELIST));
    }

    /** The control on second approvers reads these topics (ADR-0032), so nobody else may put a closure into them. */
    @Test
    void onlyAmlMonitorWritesWhatIsDecidedAboutAlertsAndCases() {
        assertAllowed(access.produce(CorebankEnvironment.AML_MONITOR, ALERT_TRIAGE));
        assertAllowed(access.produce(CorebankEnvironment.AML_MONITOR, CASES));
        assertAllowed(access.produce(CorebankEnvironment.AML_MONITOR, REVEALS));
        assertAllowed(access.produce(CorebankEnvironment.AML_MONITOR, EVIDENCE_PACKS));
        assertAllowed(access.produce(CorebankEnvironment.AML_MONITOR, EVIDENCE_OPENINGS));
        assertAllowed(access.produce(CorebankEnvironment.AML_MONITOR, EVIDENCE_SHREDDINGS));
        assertAllowed(access.produce(CorebankEnvironment.AML_MONITOR, RECORD_DELETIONS));
        assertAllowed(access.produce(CorebankEnvironment.AML_MONITOR, REFUSED_NAMES));
        assertRefused(access.produce(CorebankEnvironment.TRANSFER_SERVICE, ALERT_TRIAGE));
        assertRefused(access.produce(CorebankEnvironment.TRANSFER_SERVICE, CASES));
    }

    /** Who looked at AML data is for the audit trail only (ADR-0038): not even aml-monitor reads it. */
    @Test
    void onlyAmlMonitorWritesWhoLookedAtAmlData_andNoControlReadsIt() {
        assertAllowed(access.produce(CorebankEnvironment.AML_MONITOR, AML_VIEWS));
        assertRefused(access.produce(CorebankEnvironment.ACCOUNT_SERVICE, AML_VIEWS));
        assertRefused(access.consume(CorebankEnvironment.AML_MONITOR, AML_VIEWS, AML_MONITOR_GROUP));
        assertRefused(access.consume(CorebankEnvironment.ITGC_CONTROLS, AML_VIEWS, ITGC_GROUP));
    }

    /** It records its suppressions for the audit trail; nothing of its own reads them back. */
    @Test
    void amlMonitorCannotReadItsSuppressions() {
        assertRefused(access.consume(CorebankEnvironment.AML_MONITOR, SUPPRESSIONS, AML_MONITOR_GROUP));
    }

    @Test
    void amlMonitorCannotWriteUnderAnotherServicesPrefix() {
        assertRefused(access.produce(CorebankEnvironment.AML_MONITOR, FOREIGN_INTERNAL_TOPIC));
    }

    /** Kafka Streams deletes the records it has consumed from its repartition topic, which has no retention limit. */
    @Test
    void amlMonitorDeletesRecordsOfItsOwnInternalTopic() {
        await().atMost(DETECTION_STARTED).untilAsserted(() ->
                assertAllowed(access.deleteRecords(CorebankEnvironment.AML_MONITOR, REPARTITION)));
    }

    /** itgc-controls reads what its controls test, in a group under its own prefix, and nothing else (ADR-0033). */
    @Test
    void itgcControlsReadsOnlyTheTopicsItsControlsTest() {
        assertAllowed(access.consume(CorebankEnvironment.ITGC_CONTROLS, POSTED, ITGC_GROUP));
        assertAllowed(access.consume(CorebankEnvironment.ITGC_CONTROLS, CASES, ITGC_GROUP));
        assertRefused(access.consume(CorebankEnvironment.ITGC_CONTROLS, REQUESTED, ITGC_GROUP));
        assertRefused(access.consume(CorebankEnvironment.ITGC_CONTROLS, REVEALS, ITGC_GROUP));
        assertRefused(access.consume(CorebankEnvironment.ITGC_CONTROLS, POSTED, AML_MONITOR_GROUP));
    }

    /** Whoever tests a system does not write what it reads or publishes (ADR-0033); its dead letters are its own. */
    @Test
    void itgcControlsWritesNothingToTheSystemsItTests() {
        assertAllowed(access.produce(CorebankEnvironment.ITGC_CONTROLS, ITGC_DEAD_LETTERS));
        assertRefused(access.produce(CorebankEnvironment.ITGC_CONTROLS, POSTED));
        assertRefused(access.produce(CorebankEnvironment.ITGC_CONTROLS, CASES));
        assertRefused(access.produce(CorebankEnvironment.ITGC_CONTROLS, WHITELIST));
        assertRefused(access.produce(CorebankEnvironment.ITGC_CONTROLS, AUDIT_DEAD_LETTERS));
        assertRefused(access.deleteRecords(CorebankEnvironment.ITGC_CONTROLS, POSTED));
    }

    /** The other way round: what is tested does not write the tests' results. */
    @Test
    void amlMonitorCannotWriteWhatItgcControlsPublishes() {
        assertRefused(access.produce(CorebankEnvironment.AML_MONITOR, ITGC_EVENT));
        assertRefused(access.produce(CorebankEnvironment.AML_MONITOR, ITGC_DEAD_LETTERS));
    }

    /**
     * The gateway is the one service everybody outside can reach (ADR-0036): whoever took it over could write refusals,
     * and neither a business event nor a dead letter.
     */
    @Test
    void theGatewayWritesTheRequestsItRefusedAndNothingElse() {
        assertAllowed(access.produce(CorebankEnvironment.GATEWAY, REFUSED_ACCESS));
        for (String topic : List.of(POSTED, CONSENT_GRANTED, WHITELIST, ITGC_EVENT, AUDIT_DEAD_LETTERS)) {
            assertRefused(access.produce(CorebankEnvironment.GATEWAY, topic));
        }
        assertRefused(access.deleteRecords(CorebankEnvironment.GATEWAY, REFUSED_ACCESS));
    }

    /** Not even its own topic, and in no group. That the audit trail reads it is RefusedRequestsE2EIT's to show. */
    @Test
    void theGatewayReadsNoTopic() {
        assertRefused(access.consumeWithoutAGroup(CorebankEnvironment.GATEWAY, REFUSED_ACCESS));
        assertRefused(access.consumeWithoutAGroup(CorebankEnvironment.GATEWAY, POSTED));
        assertRefused(access.consume(CorebankEnvironment.GATEWAY, REFUSED_ACCESS, GATEWAY_GROUP));
    }

    /** A forged refusal would put an innocent user on record. */
    @Test
    void nobodyButTheGatewayWritesRefusedRequests() {
        assertRefused(access.produce(CorebankEnvironment.ACCOUNT_SERVICE, REFUSED_ACCESS));
        assertRefused(access.produce(CorebankEnvironment.TRANSFER_SERVICE, REFUSED_ACCESS));
        assertRefused(access.produce(CorebankEnvironment.AUDIT_SERVICE, REFUSED_ACCESS));
    }

    /** It reads this topic, so only the missing right to delete can refuse it. */
    @Test
    void amlMonitorCannotDeleteTransferEvents() {
        assertRefused(access.deleteRecords(CorebankEnvironment.AML_MONITOR, POSTED));
    }

    private static void assertAllowed(Attempt attempt) {
        assertThat(attempt.answer()).as("infra/kafka/acls.sh must allow this: %s", attempt).isEqualTo(Answer.ALLOWED);
    }

    /** Only Kafka's own "not authorized" counts: a client that failed for another reason has shown nothing. */
    private static void assertRefused(Attempt attempt) {
        assertThat(attempt.answer()).as("infra/kafka/acls.sh must not allow this: %s", attempt)
                .isEqualTo(Answer.REFUSED);
    }
}
