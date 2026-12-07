package io.github.egeozdemirr.corebank.notification.api.messaging;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.egeozdemirr.corebank.contracts.EventCatalog;
import io.github.egeozdemirr.corebank.notification.domain.notification.NotificationTemplate;
import io.github.egeozdemirr.corebank.notification.domain.transfer.InvalidTransferOutcomeException;
import io.github.egeozdemirr.corebank.notification.domain.transfer.InvalidTransferOutcomeException.Violation;
import io.github.egeozdemirr.corebank.notification.domain.transfer.Outcome;
import io.github.egeozdemirr.corebank.notification.domain.transfer.TransferOutcome;
import io.github.egeozdemirr.corebank.notification.support.TestEvents;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

class TransferOutcomeReaderTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String POSTED_TOPIC = EventCatalog.TRANSFER_POSTED_V1.topic();
    private static final String FAILED_TOPIC = EventCatalog.TRANSFER_FAILED_V1.topic();
    private static final String REVERSED_TOPIC = EventCatalog.TRANSFER_REVERSED_V1.topic();

    private final TransferOutcomeReader reader = new TransferOutcomeReader(JSON);
    private final UUID eventId = UUID.randomUUID();
    private final UUID source = UUID.randomUUID();
    private final UUID target = UUID.randomUUID();

    @Test
    void postedEvent_isReadWithMaskedIbansAndWithoutTheName() {
        TransferOutcome outcome = reader.read(POSTED_TOPIC, posted());

        assertThat(outcome.eventId()).isEqualTo(eventId);
        assertThat(outcome.source().accountId().value()).isEqualTo(source);
        assertThat(outcome.target().accountId().value()).isEqualTo(target);
        assertThat(outcome.source().iban().lastFourDigits()).isEqualTo("1111");
        assertThat(outcome.target().iban().lastFourDigits()).isEqualTo("2222");
        assertThat(outcome.amount()).hasToString("1500.50 TRY");
        assertThat(outcome.outcome()).isEqualTo(new Outcome.Posted());
        assertThat(outcome.toString()).doesNotContain(TestEvents.SOURCE_IBAN, TestEvents.TARGET_IBAN,
                TestEvents.BENEFICIARY_NAME);
    }

    @Test
    void failedEvent_carriesItsFailureCode() {
        TransferOutcome outcome = reader.read(FAILED_TOPIC,
                TestEvents.message(EventCatalog.TRANSFER_FAILED_V1, eventId, source, target));

        assertThat(outcome.outcome()).isEqualTo(new Outcome.Failed(TestEvents.FAILURE_CODE));
    }

    @Test
    void reversedEvent_isReadWithoutItsReasonOrTheStaffWhoDecidedIt() {
        TransferOutcome outcome = reader.read(REVERSED_TOPIC, reversed());

        assertThat(outcome.eventId()).isEqualTo(eventId);
        assertThat(outcome.source().accountId().value()).isEqualTo(source);
        assertThat(outcome.target().accountId().value()).isEqualTo(target);
        assertThat(outcome.amount()).hasToString("1500.50 TRY");
        assertThat(outcome.outcome()).isEqualTo(new Outcome.Reversed());
        assertThat(outcome.toString()).doesNotContain(TestEvents.REVERSAL_INTERNALS);
    }

    /**
     * Tipping-off (ADR-0016): a fraud suspicion approved by two staff members is read from the real contract, and no
     * message the holders get from it names the reason or the staff.
     */
    @Test
    void reversedEvent_leavesNoReasonOrStaffInAnyMessageToTheHolders() {
        TransferOutcome outcome = reader.read(REVERSED_TOPIC, reversed());

        assertThat(NotificationTemplate.forOutcome(outcome.outcome())).isNotEmpty().allSatisfy(template ->
                assertThat(template.render(outcome)).doesNotContain(TestEvents.REVERSAL_INTERNALS)
                        .doesNotContain(TestEvents.PERSONAL_DATA));
    }

    @Test
    void reversalDecisionsThatMoveNoMoney_areNotNotified() {
        assertViolation(EventCatalog.TRANSFER_REVERSAL_REQUESTED_V1.topic(), reversed(), Violation.UNKNOWN_TOPIC);
        assertViolation(EventCatalog.TRANSFER_REVERSAL_APPROVED_V1.topic(), reversed(), Violation.UNKNOWN_TOPIC);
        assertViolation(EventCatalog.TRANSFER_REVERSAL_REJECTED_V1.topic(), reversed(), Violation.UNKNOWN_TOPIC);
    }

    @Test
    void postedEventOnTheReversedTopic_isInvalid() {
        assertViolation(REVERSED_TOPIC, posted(), Violation.EVENT_TYPE_MISMATCH);
    }

    @Test
    void topicThatIsNotATransferOutcome_isInvalid() {
        assertViolation(EventCatalog.TRANSFER_REQUESTED_V1.topic(), posted(), Violation.UNKNOWN_TOPIC);
    }

    @Test
    void eventOfAnotherTypeOnTheTopic_isInvalid() {
        assertViolation(POSTED_TOPIC, TestEvents.message(EventCatalog.TRANSFER_FAILED_V1, eventId, source, target),
                Violation.EVENT_TYPE_MISMATCH);
    }

    @Test
    void otherSchemaVersion_isInvalid() {
        assertViolation(POSTED_TOPIC, edited(event -> event.put("schemaVersion", 2)),
                Violation.SCHEMA_VERSION_MISMATCH);
        assertViolation(POSTED_TOPIC, edited(event -> event.put("schemaVersion", "1")), Violation.INVALID_FIELD);
    }

    static Stream<Arguments> brokenMessages() {
        return Stream.of(
                Arguments.of(null, Violation.MISSING_FIELD),
                Arguments.of(" ", Violation.MISSING_FIELD),
                Arguments.of("[1, 2]", Violation.MALFORMED_JSON),
                Arguments.of("{\"sourceIban\":\"" + TestEvents.SOURCE_IBAN, Violation.MALFORMED_JSON));
    }

    @ParameterizedTest
    @MethodSource("brokenMessages")
    void unreadableMessage_isInvalid(String message, Violation violation) {
        assertViolation(POSTED_TOPIC, message, violation);
    }

    @Test
    void missingOrMalformedFields_areInvalidAndNeverQuoted() {
        assertViolation(POSTED_TOPIC, edited(event -> event.remove("eventId")), Violation.MISSING_FIELD);
        assertViolation(POSTED_TOPIC, edited(event -> event.put("eventId", "not-a-uuid")), Violation.INVALID_FIELD);
        assertViolation(POSTED_TOPIC, edited(event -> event.putNull("eventType")), Violation.MISSING_FIELD);
        assertViolation(POSTED_TOPIC, edited(event -> event.put("payload", "text")), Violation.INVALID_FIELD);
        assertViolation(POSTED_TOPIC, editedPayload(payload -> payload.remove("transferId")),
                Violation.MISSING_FIELD);
        assertViolation(POSTED_TOPIC, editedPayload(payload -> payload.put("sourceIban", "TR12")),
                Violation.INVALID_FIELD);
        assertViolation(POSTED_TOPIC, editedPayload(payload -> payload.put("targetAccountId", 42)),
                Violation.INVALID_FIELD);
        assertViolation(POSTED_TOPIC, editedPayload(payload -> payload.remove("amount")), Violation.MISSING_FIELD);
        assertViolation(POSTED_TOPIC, editedPayload(payload -> ((ObjectNode) payload.get("amount"))
                .put("amount", "")), Violation.INVALID_FIELD);
        assertViolation(FAILED_TOPIC, editedPayload(EventCatalog.TRANSFER_FAILED_V1,
                payload -> payload.remove("failureCode")), Violation.MISSING_FIELD);
    }

    @Test
    void malformedJson_keepsTheParserCauseWithoutItsMessage() {
        String broken = "{\"sourceIban\":\"" + TestEvents.SOURCE_IBAN + "\" oops";

        assertThatThrownBy(() -> reader.read(POSTED_TOPIC, broken))
                .isInstanceOf(InvalidTransferOutcomeException.class)
                .cause().hasMessageNotContaining(TestEvents.SOURCE_IBAN);
    }

    @Test
    void notifiedTopics_areThePostedFailedAndReversedTopics() {
        assertThat(new NotifiedTopics().names()).containsExactly(POSTED_TOPIC, FAILED_TOPIC, REVERSED_TOPIC);
    }

    private String posted() {
        return TestEvents.message(EventCatalog.TRANSFER_POSTED_V1, eventId, source, target);
    }

    private String reversed() {
        return TestEvents.message(EventCatalog.TRANSFER_REVERSED_V1, eventId, source, target);
    }

    private String edited(Consumer<ObjectNode> edit) {
        ObjectNode event = (ObjectNode) JSON.readTree(posted());
        edit.accept(event);
        return JSON.writeValueAsString(event);
    }

    private String editedPayload(Consumer<ObjectNode> edit) {
        return editedPayload(EventCatalog.TRANSFER_POSTED_V1, edit);
    }

    private String editedPayload(EventCatalog definition, Consumer<ObjectNode> edit) {
        ObjectNode event = (ObjectNode) JSON.readTree(TestEvents.message(definition, eventId, source, target));
        edit.accept((ObjectNode) event.get("payload"));
        return JSON.writeValueAsString(event);
    }

    private void assertViolation(String topic, String message, Violation violation) {
        assertThatThrownBy(() -> reader.read(topic, message))
                .isInstanceOfSatisfying(InvalidTransferOutcomeException.class,
                        invalid -> assertThat(invalid.violation()).isEqualTo(violation))
                .message().doesNotContain(TestEvents.SOURCE_IBAN, TestEvents.TARGET_IBAN, TestEvents.BENEFICIARY_NAME);
    }
}
