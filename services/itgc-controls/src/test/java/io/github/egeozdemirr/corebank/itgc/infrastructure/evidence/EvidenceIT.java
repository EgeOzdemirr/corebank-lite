package io.github.egeozdemirr.corebank.itgc.infrastructure.evidence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import io.github.egeozdemirr.corebank.contracts.ContractSchemaValidator;
import io.github.egeozdemirr.corebank.contracts.EventCatalog;
import io.github.egeozdemirr.corebank.itgc.application.CaseSteps;
import io.github.egeozdemirr.corebank.itgc.application.EventReading;
import io.github.egeozdemirr.corebank.itgc.application.ItgcControl;
import io.github.egeozdemirr.corebank.itgc.domain.casework.CaseOutcome;
import io.github.egeozdemirr.corebank.itgc.domain.control.Examination;
import io.github.egeozdemirr.corebank.itgc.domain.control.Finding;
import io.github.egeozdemirr.corebank.itgc.domain.control.SourceUnavailableException;
import io.github.egeozdemirr.corebank.itgc.domain.control.UnavailableReason;
import io.github.egeozdemirr.corebank.itgc.domain.control.UnavailableTest;
import io.github.egeozdemirr.corebank.itgc.domain.evidence.EventSource;
import io.github.egeozdemirr.corebank.itgc.support.KafkaContainerConfiguration;
import io.github.egeozdemirr.corebank.itgc.support.PostgresContainerConfiguration;
import io.github.egeozdemirr.corebank.itgc.support.TestEvents;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.config.KafkaListenerEndpointRegistry;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.annotation.DirtiesContext;

/** Broken events on purpose, on a real broker: each is found, none is lost, and what is unread is never clean. */
@SpringBootTest(properties = {"spring.kafka.security.protocol=PLAINTEXT", "corebank.itgc.evidence.read-within=3s"})
@Import({PostgresContainerConfiguration.class, KafkaContainerConfiguration.class})
@ExtendWith(OutputCaptureExtension.class)
@DirtiesContext
class EvidenceIT {

    private static final Duration STORED = Duration.ofSeconds(30);
    private static final Duration RECORDS_KEPT = Duration.ofDays(2922);
    private static final String KEY = "11111111-1111-4111-8111-111111111111";

    private final ContractSchemaValidator contracts = new ContractSchemaValidator();

    @Autowired
    private KafkaListenerEndpointRegistry listeners;

    @Autowired
    private KafkaTemplate<String, String> kafka;

    @Autowired
    private EventReading reading;

    @Autowired
    private List<ItgcControl> controls;

    @Autowired
    private CaseSteps caseSteps;

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private MeterRegistry meters;

    @BeforeEach
    void startReading() {
        listeners.getListenerContainer(EvidenceListener.LISTENER_ID).start();
    }

    @AfterEach
    void stopReading() {
        listeners.getListenerContainer(EvidenceListener.LISTENER_ID).stop();
    }

    @Test
    void everySeededBreachOfTheTransfers_isFound() {
        UUID clean = UUID.randomUUID();
        UUID ownTransfer = UUID.randomUUID();
        UUID ownReversal = UUID.randomUUID();
        UUID unchecked = UUID.randomUUID();
        publish(EventCatalog.TRANSFER_POSTED_V1, TestEvents.posted(clean, "maker", "checker"));
        publish(EventCatalog.TRANSFER_POSTED_V1, TestEvents.posted(UUID.randomUUID(), "maker", null));
        publish(EventCatalog.TRANSFER_POSTED_V1, TestEvents.posted(ownTransfer, "maker", "maker"));
        publish(EventCatalog.TRANSFER_POSTED_V1, TestEvents.posted(unchecked, "maker", null, true));
        publish(EventCatalog.TRANSFER_REVERSED_V1, TestEvents.reversed(UUID.randomUUID(), "requester", "checker"));
        publish(EventCatalog.TRANSFER_REVERSED_V1, TestEvents.reversed(ownReversal, "requester", "requester"));

        assertThat(breaches(examine("ITGC-APP-01"))).contains("MAKER_IS_CHECKER transfer " + ownTransfer,
                        "TRANSFER_WITHOUT_REQUIRED_CHECKER transfer " + unchecked,
                        "REVERSAL_REQUESTER_IS_CHECKER reversal " + ownReversal)
                .noneMatch(breach -> breach.contains(clean.toString()));
    }

    /** An event from before the field: what it leaves open is said, and never taken for clean. */
    @Test
    void aTransferFromBeforeTheApprovalField_leavesThatTestWithoutAnswer() {
        UUID older = UUID.randomUUID();
        publish(EventCatalog.TRANSFER_POSTED_V1, TestEvents.postedWithoutApprovalDecision(older, "maker", null));

        Examination examination = examine("ITGC-APP-01");

        assertThat(examination.unavailableTests()).extracting(UnavailableTest::test)
                .containsExactly("TRANSFER_WITHOUT_REQUIRED_CHECKER");
        assertThat(breaches(examination)).noneMatch(breach -> breach.contains(older.toString()));
    }

    @Test
    void aClosureApprovedByItsProposer_isFound() {
        UUID clean = UUID.randomUUID();
        UUID own = UUID.randomUUID();
        for (UUID caseId : List.of(clean, own)) {
            publish(EventCatalog.AML_CASE_CHANGED_V1, TestEvents.caseOpened(caseId, "opener"));
        }
        publish(EventCatalog.AML_CASE_CHANGED_V1, TestEvents.caseClosed(clean, "analyst", "supervisor"));
        publish(EventCatalog.AML_CASE_CHANGED_V1, TestEvents.caseClosed(own, "analyst", "analyst"));

        assertThat(breaches(examine("ITGC-APP-02"))).contains("APPROVER_IS_PROPOSER closure of case " + own)
                .noneMatch(breach -> breach.contains(clean.toString()));
        assertThat(caseSteps.all()).filteredOn(step -> clean.equals(step.caseId())).hasSize(2)
                .anySatisfy(step -> assertThat(step.conclusion().outcome()).contains(CaseOutcome.FALSE_POSITIVE));
    }

    /** One of each: never deleted, deleted late, deleted early, deleted without a decision. */
    @Test
    void everySeededBreachOfRetention_isFound() {
        Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        Instant expired = now.minus(RECORDS_KEPT).minus(Duration.ofDays(10));
        Instant due = expired.plus(RECORDS_KEPT);
        UUID clean = UUID.randomUUID();
        UUID forgotten = UUID.randomUUID();
        UUID late = UUID.randomUUID();
        UUID early = UUID.randomUUID();
        UUID undecided = UUID.randomUUID();
        for (UUID alertId : List.of(clean, forgotten, late)) {
            publish(EventCatalog.AML_ALERT_TRIAGED_V1, TestEvents.alertDismissed(alertId, expired));
        }
        publish(EventCatalog.AML_CASE_CHANGED_V1, TestEvents.caseClosed(early, "analyst", "supervisor", now));
        publish(EventCatalog.AML_CASE_RECORD_DELETED_V1, TestEvents.dismissalRecordDeleted(clean, expired, due));
        publish(EventCatalog.AML_CASE_RECORD_DELETED_V1,
                TestEvents.dismissalRecordDeleted(late, expired, due.plus(Duration.ofDays(3))));
        publish(EventCatalog.AML_EVIDENCE_KEY_DESTROYED_V1,
                TestEvents.keyDestroyed(early, "PARTIES", expired, now));
        publish(EventCatalog.AML_CASE_RECORD_DELETED_V1, TestEvents.dismissalRecordDeleted(undecided, now, now));

        assertThat(breaches(examine("ITGC-DAT-01")))
                .contains("NOT_DELETED_IN_TIME record of dismissed alert " + forgotten,
                        "DELETED_LATE record of dismissed alert " + late,
                        "DELETED_EARLY parties key of case " + early,
                        "DELETED_WITHOUT_DECISION record of dismissed alert " + undecided)
                .noneMatch(breach -> breach.contains(clean.toString()));
    }

    /** The relay sends an event at least once (ADR-0007). */
    @Test
    void anEventSentTwice_isTestedOnce() {
        UUID transfer = UUID.randomUUID();
        String event = TestEvents.posted(transfer, "maker", "checker");
        publish(EventCatalog.TRANSFER_POSTED_V1, event);
        publish(EventCatalog.TRANSFER_POSTED_V1, event);

        examine("ITGC-APP-01");
        assertThat(jdbc.sql("SELECT count(*) FROM tested_transfer_decision WHERE decision_id = :id")
                .param("id", transfer).query(Long.class).single()).isOne();
    }

    /** An event nobody can read is a finding, a dead letter and a line in the log without its content. */
    @Test
    void anUnreadableEvent_isNeverLeftOut(CapturedOutput output) {
        long before = deadLettered();
        kafka.send(EventCatalog.TRANSFER_POSTED_V1.topic(), KEY, "{\"beneficiaryName\": \"" + TestEvents.BENEFICIARY
                + "\"}").join();

        await().atMost(STORED).untilAsserted(() -> assertThat(deadLettered()).isEqualTo(before + 1));
        assertThat(examine("ITGC-APP-01").findings()).anySatisfy(finding -> {
            assertThat(finding.code()).isEqualTo("EVENT_NOT_TESTED");
            assertThat(finding.matter()).isEqualTo("NOT_READABLE");
        });
        assertThat(output).contains("InvalidEventException/eventType").doesNotContain(TestEvents.BENEFICIARY);
    }

    /** The consumer stands still: whatever is on record is not the whole population. */
    @Test
    void eventsNobodyHasReadYet_areNoVerdict() {
        reading.requireReadToTheEnd(EventSource.TRANSFERS);
        stopReading();
        publish(EventCatalog.TRANSFER_POSTED_V1, TestEvents.posted(UUID.randomUUID(), "maker", "maker"));

        assertThatThrownBy(() -> reading.requireReadToTheEnd(EventSource.TRANSFERS))
                .isInstanceOfSatisfying(SourceUnavailableException.class, unavailable ->
                        assertThat(unavailable.reason()).isEqualTo(UnavailableReason.EVENTS_NOT_READ));
        reading.requireReadToTheEnd(EventSource.CASES);

        startReading();
        await().atMost(STORED).untilAsserted(() -> reading.requireReadToTheEnd(EventSource.TRANSFERS));
    }

    @ParameterizedTest
    @ValueSource(strings = {"DELETE FROM tested_transfer_decision", "TRUNCATE tested_transfer_decision",
        "TRUNCATE tested_case_step", "TRUNCATE untested_events",
        "TRUNCATE tested_alert_triage", "TRUNCATE tested_deletion"})
    void theDatabaseRefusesToRemoveEvidence(String statement) {
        publish(EventCatalog.TRANSFER_POSTED_V1, TestEvents.posted(UUID.randomUUID(), "maker", "checker"));
        reading.requireReadToTheEnd(EventSource.TRANSFERS);

        assertThatThrownBy(() -> jdbc.sql(statement).update()).isInstanceOf(DataAccessException.class)
                .hasMessageContaining("append-only");
    }

    /** Only an event its contract allows shows that a control finds a breach P1 could really publish. */
    private void publish(EventCatalog definition, String event) {
        assertThat(contracts.validate(definition, event)).isEmpty();
        kafka.send(definition.topic(), KEY, event).join();
    }

    private Examination examine(String controlId) {
        ItgcControl control = controls.stream()
                .filter(candidate -> controlId.equals(candidate.definition().id().value())).findFirst().orElseThrow();
        return control.examine();
    }

    private static List<String> breaches(Examination examination) {
        return examination.findings().stream().filter(finding -> !"EVENT_NOT_TESTED".equals(finding.code()))
                .map(EvidenceIT::nameOf).toList();
    }

    private static String nameOf(Finding finding) {
        return finding.code() + " " + finding.subject().name();
    }

    private long deadLettered() {
        return (long) meters.counter(DeadLetterConfig.DEAD_LETTERED_METER).count();
    }
}
