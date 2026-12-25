package io.github.egeozdemirr.corebank.itgc.infrastructure.evidence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import io.github.egeozdemirr.corebank.contracts.EventCatalog;
import io.github.egeozdemirr.corebank.itgc.application.RecordEvidenceService;
import io.github.egeozdemirr.corebank.itgc.domain.casework.CaseAction;
import io.github.egeozdemirr.corebank.itgc.domain.casework.CaseOutcome;
import io.github.egeozdemirr.corebank.itgc.domain.casework.CaseStep;
import io.github.egeozdemirr.corebank.itgc.domain.evidence.EventPosition;
import io.github.egeozdemirr.corebank.itgc.domain.evidence.EventSource;
import io.github.egeozdemirr.corebank.itgc.domain.retention.AlertTriage;
import io.github.egeozdemirr.corebank.itgc.domain.retention.AlertTriage.Verdict;
import io.github.egeozdemirr.corebank.itgc.domain.retention.Deletion;
import io.github.egeozdemirr.corebank.itgc.domain.retention.RetainedItem;
import io.github.egeozdemirr.corebank.itgc.domain.transfer.TransferDecision;
import io.github.egeozdemirr.corebank.itgc.domain.transfer.TransferDecision.Approval;
import io.github.egeozdemirr.corebank.itgc.support.TestEvents;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import tools.jackson.databind.json.JsonMapper;

/** What is read from each event, and that an event which is not what its contract says is never read at all. */
class EvidenceReadersTest {

    private static final Path KAFKA_RIGHTS = Path.of("..", "..", "infra", "kafka", "acls.sh");
    private static final Pattern READABLE_TOPICS = Pattern.compile("CONTROLLED_TOPICS=\\(([^)]*)\\)");
    private static final UUID SUBJECT = UUID.fromString("33333333-3333-4333-8333-333333333333");

    private static final Instant DECIDED = Instant.parse("2018-12-01T10:00:00Z");
    private static final Instant DELETED = Instant.parse("2026-12-01T10:00:00Z");

    private final RecordEvidenceService evidence = mock(RecordEvidenceService.class);
    private final EvidenceReaders readers = new EvidenceReaders(List.of(new PostedTransferReader(evidence),
            new ReversedTransferReader(evidence), new CaseStepReader(evidence),
            new AlertTriageReader(evidence), new RecordDeletionReader(evidence), new KeyDestructionReader(evidence)),
            JsonMapper.builder().build());

    @Test
    void aTransferBelowTheApprovalThreshold_hasNoChecker() {
        TransferDecision decision = storedDecision(EventCatalog.TRANSFER_POSTED_V1,
                TestEvents.posted(SUBJECT, "maker", null));

        assertThat(decision.kind()).isEqualTo(TransferDecision.Kind.TRANSFER);
        assertThat(decision.id()).isEqualTo(SUBJECT);
        assertThat(decision.happenedAt()).isEqualTo(Instant.parse(TestEvents.OCCURRED_AT));
        assertThat(decision.requestedBy()).isEqualTo("maker");
        assertThat(decision.checkedBy()).isEmpty();
        assertThat(decision.approval()).isEqualTo(new Approval(Optional.of(false), Optional.of(1)));
    }

    /** Missing or null, both are allowed by the contract and neither is a no. */
    @ParameterizedTest
    @ValueSource(strings = {"", ", \"approvalRequired\": null, \"approvalPolicyVersion\": null"})
    void anApprovalDecisionTheEventDoesNotSay_staysOpen(String approval) {
        String older = TestEvents.postedWithoutApprovalDecision(SUBJECT, "maker", null);

        assertThat(storedDecision(EventCatalog.TRANSFER_POSTED_V1, older.replace("}}", approval + "}}")).approval())
                .isEqualTo(Approval.NOT_SAID);
    }

    /** The event also names the transfer's own maker and checker, who are not the ones who decided on the reversal. */
    @Test
    void aReversal_isDecidedByItsOwnRequesterAndChecker() {
        TransferDecision decision = storedDecision(EventCatalog.TRANSFER_REVERSED_V1,
                TestEvents.reversed(SUBJECT, "requester", "reviewer"));

        assertThat(decision.kind()).isEqualTo(TransferDecision.Kind.REVERSAL);
        assertThat(decision.id()).isEqualTo(SUBJECT);
        assertThat(decision.requestedBy()).isEqualTo("requester");
        assertThat(decision.checkedBy()).contains("reviewer");
    }

    @Test
    void aClosure_namesWhoProposedAndWhoApproved() {
        readers.store(message(EventCatalog.AML_CASE_CHANGED_V1,
                TestEvents.caseClosed(SUBJECT, "analyst", "supervisor")));

        ArgumentCaptor<CaseStep> step = ArgumentCaptor.forClass(CaseStep.class);
        verify(evidence).record(any(EventPosition.class), step.capture());
        assertThat(step.getValue().caseId()).isEqualTo(SUBJECT);
        assertThat(step.getValue().action()).isEqualTo(CaseAction.CLOSED);
        assertThat(step.getValue().roles().proposedBy()).contains("analyst");
        assertThat(step.getValue().roles().closedBy()).contains("supervisor");
        assertThat(step.getValue().conclusion().outcome()).contains(CaseOutcome.FALSE_POSITIVE);
        assertThat(step.getValue().reasonCode()).contains("EXPECTED_ACTIVITY");
    }

    @Test
    void aDismissal_isReadWithWhetherItIsReviewed() {
        readers.store(message(EventCatalog.AML_ALERT_TRIAGED_V1, TestEvents.alertDismissed(SUBJECT, DECIDED)));

        ArgumentCaptor<AlertTriage> triage = ArgumentCaptor.forClass(AlertTriage.class);
        verify(evidence).record(any(EventPosition.class), triage.capture());
        assertThat(triage.getValue()).usingRecursiveComparison().ignoringFields("eventId").isEqualTo(
                new AlertTriage(SUBJECT, SUBJECT, Verdict.DISMISSED, false, DECIDED, Optional.empty()));
    }

    @Test
    void everyKindOfDeletion_isReadAsWhatItDeleted() {
        assertThat(storedDeletions(
                message(EventCatalog.AML_CASE_RECORD_DELETED_V1,
                        TestEvents.caseRecordDeleted(SUBJECT, DECIDED, DELETED)),
                message(EventCatalog.AML_CASE_RECORD_DELETED_V1,
                        TestEvents.dismissalRecordDeleted(SUBJECT, DECIDED, DELETED)),
                message(EventCatalog.AML_EVIDENCE_KEY_DESTROYED_V1,
                        TestEvents.keyDestroyed(SUBJECT, "NOTES", DECIDED, DELETED)),
                message(EventCatalog.AML_EVIDENCE_KEY_DESTROYED_V1,
                        TestEvents.keyDestroyed(SUBJECT, "PARTIES", DECIDED, DELETED)),
                message(EventCatalog.AML_EVIDENCE_KEY_DESTROYED_V1,
                        TestEvents.keyDestroyed(SUBJECT, "PARTIES", DECIDED, DELETED)
                                .replace("\"part\": \"PARTIES\", ", ""))))
                .allSatisfy(deletion -> {
                    assertThat(deletion.subjectId()).isEqualTo(SUBJECT);
                    assertThat(deletion.claimedDecidedAt()).isEqualTo(DECIDED);
                    assertThat(deletion.deletedAt()).isEqualTo(DELETED);
                })
                .extracting(Deletion::item).as("the last one is a pack's only key").containsExactly(
                        RetainedItem.CASE_RECORD, RetainedItem.DISMISSAL_RECORD, RetainedItem.NOTES_KEY,
                        RetainedItem.PARTIES_KEY, RetainedItem.PARTIES_KEY);
    }

    @Test
    void aDeletionOfSomethingUnknown_isInvalid() {
        assertInvalid(EventCatalog.AML_CASE_RECORD_DELETED_V1,
                TestEvents.caseRecordDeleted(SUBJECT, DECIDED, DELETED).replace("\"CASE\"", "\"CUSTOMER\""),
                "recordType");
        assertInvalid(EventCatalog.AML_EVIDENCE_KEY_DESTROYED_V1,
                TestEvents.keyDestroyed(SUBJECT, "ALL", DECIDED, DELETED), "part");
        assertInvalid(EventCatalog.AML_ALERT_TRIAGED_V1, TestEvents.alertDismissed(SUBJECT, DECIDED)
                .replace("\"sampledForReview\": false", "\"sampledForReview\": \"no\""), "sampledForReview");
    }

    @Test
    void theEventsPlace_isWhereKafkaHasIt() {
        readers.store(message(EventCatalog.TRANSFER_POSTED_V1, TestEvents.posted(SUBJECT, "maker", "checker")));

        verify(evidence).record(eq(new EventPosition(EventSource.TRANSFERS, EventCatalog.TRANSFER_POSTED_V1.topic(), 2,
                5, Instant.EPOCH)), any(TransferDecision.class));
    }

    /** Every change below makes an event its contract refuses; the exception names the field and quotes nothing. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            "eventType": "TransferPosted"      | "eventType": "TransferFailed"   | eventType
            "schemaVersion": 1                 | "schemaVersion": 2              | schemaVersion
            "makerUserId": "maker"             | "maker": "maker"                | makerUserId
            "makerUserId": "maker"             | "makerUserId": " "              | makerUserId
            "makerUserId": "maker"             | "makerUserId": 7                | makerUserId
            "checkerUserId": "checker"         | "checker": "checker"            | checkerUserId
            "approvalRequired": true           | "approvalRequired": "yes"       | approvalRequired
            "approvalPolicyVersion": 1         | "approvalPolicyVersion": 0      | approvalPolicyVersion
            "transferId": "33333333            | "transferId": "Zeynep Sentetik  | transferId
            "occurredAt": "2026                | "occurredAt": "yesterday        | occurredAt
            {"eventId"                         | {"eventId                       | message
            """)
    void aTransferThatIsNotWhatItsContractSays_isInvalid(String valid, String broken, String field) {
        String event = TestEvents.posted(SUBJECT, "maker", "checker");
        assertThat(event).contains(valid);

        assertInvalid(EventCatalog.TRANSFER_POSTED_V1, event.replace(valid, broken), field);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            "action": "CLOSED" | "action": "FORGOTTEN" | action
            "outcome": "FALSE_POSITIVE" | "outcome": "FORGOTTEN" | outcome
            "version": 2       | "version": 0          | version
            "version": 2       | "version": "second"   | version
            """)
    void aCaseStepThatIsNotWhatItsContractSays_isInvalid(String valid, String broken, String field) {
        String event = TestEvents.caseClosed(SUBJECT, "analyst", "supervisor");
        assertThat(event).contains(valid);

        assertInvalid(EventCatalog.AML_CASE_CHANGED_V1, event.replace(valid, broken), field);
    }

    @Test
    void aMessageWithoutContent_isInvalid() {
        assertInvalid(EventCatalog.TRANSFER_POSTED_V1, null, "message");
    }

    /** Kafka would refuse a topic missing there, and the consumer would wait for the right without an end. */
    @Test
    void kafkaLetsTheServiceReadEveryTopicItListensTo() throws IOException {
        var rights = READABLE_TOPICS.matcher(Files.readString(KAFKA_RIGHTS));

        assertThat(rights.find()).isTrue();
        assertThat(rights.group(1).trim().split("\\s+")).contains(readers.topics());
    }

    private void assertInvalid(EventCatalog definition, String event, String field) {
        assertThatThrownBy(() -> readers.store(message(definition, event)))
                .isInstanceOfSatisfying(InvalidEventException.class,
                        invalid -> assertThat(invalid.field()).isEqualTo(field))
                .hasMessageNotContaining(TestEvents.BENEFICIARY);
        verifyNoInteractions(evidence);
    }

    private TransferDecision storedDecision(EventCatalog definition, String event) {
        readers.store(message(definition, event));
        ArgumentCaptor<TransferDecision> decision = ArgumentCaptor.forClass(TransferDecision.class);
        verify(evidence).record(any(EventPosition.class), decision.capture());
        return decision.getValue();
    }

    @SafeVarargs
    private List<Deletion> storedDeletions(ConsumerRecord<String, String>... messages) {
        List.of(messages).forEach(readers::store);
        ArgumentCaptor<Deletion> deletions = ArgumentCaptor.forClass(Deletion.class);
        verify(evidence, times(messages.length)).record(any(EventPosition.class), deletions.capture());
        return deletions.getAllValues();
    }

    private static ConsumerRecord<String, String> message(EventCatalog definition, String event) {
        return TestEvents.message(definition, event);
    }
}
