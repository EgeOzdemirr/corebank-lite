package io.github.egeozdemirr.corebank.aml.infrastructure.detection;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.egeozdemirr.corebank.aml.domain.alert.AccountId;
import io.github.egeozdemirr.corebank.aml.domain.alert.TransferId;
import io.github.egeozdemirr.corebank.aml.domain.detection.AccountOpening;
import io.github.egeozdemirr.corebank.aml.domain.detection.Direction;
import io.github.egeozdemirr.corebank.aml.domain.detection.MonitoredEvent;
import io.github.egeozdemirr.corebank.aml.domain.detection.Movement;
import io.github.egeozdemirr.corebank.aml.domain.event.EventId;
import io.github.egeozdemirr.corebank.aml.infrastructure.messaging.InvalidEventException.Violation;
import io.github.egeozdemirr.corebank.aml.infrastructure.messaging.InvalidEventException;
import io.github.egeozdemirr.corebank.aml.support.TestMessages;
import io.github.egeozdemirr.corebank.aml.support.TestRules;
import io.github.egeozdemirr.corebank.contracts.EventCatalog;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import tools.jackson.databind.json.JsonMapper;

/** The envelope must match its topic; refusals name the rule and the field, never a value (ADR-0010). */
class EventEnvelopeReaderTest {

    private static final String POSTED = EventCatalog.TRANSFER_POSTED_V1.topic();
    private static final UUID EVENT_ID = UUID.randomUUID();
    private static final UUID ACCOUNT_ID = UUID.randomUUID();
    private static final String VALID = TestMessages.transferPosted(EVENT_ID, ACCOUNT_ID, TestMessages.OCCURRED_AT);

    private final EventEnvelopeReader reader = new EventEnvelopeReader(JsonMapper.builder().build());

    @Test
    void validEvent_isReadWithItsIdTypeAndTime() {
        MonitoredEvent event = reader.read(POSTED, bytes(VALID));

        assertThat(event.eventId().value()).isEqualTo(EVENT_ID);
        assertThat(event.eventType()).isEqualTo("TransferPosted");
        assertThat(event.occurredAt()).isEqualTo(TestMessages.OCCURRED_AT);
    }

    @Test
    void transfer_isReadAsMoneyLeavingTheSourceAndArrivingAtTheTarget() {
        UUID transferId = UUID.randomUUID();
        UUID target = UUID.randomUUID();

        MonitoredEvent event = reader.read(POSTED, bytes(TestMessages.transfer(EVENT_ID, transferId, ACCOUNT_ID,
                target, "1500.50", TestMessages.OCCURRED_AT)));

        assertThat(event.activities()).containsExactly(
                movement(transferId, ACCOUNT_ID, Direction.OUTGOING, target),
                movement(transferId, target, Direction.INCOMING, ACCOUNT_ID));
    }

    @Test
    void openedAccount_isReadAsItsOpening() {
        MonitoredEvent event = reader.read(EventCatalog.ACCOUNT_OPENED_V1.topic(),
                bytes(TestMessages.accountOpened(EVENT_ID, ACCOUNT_ID, TestMessages.OCCURRED_AT)));

        assertThat(event.activities()).containsExactly(new AccountOpening(new EventId(EVENT_ID),
                new AccountId(ACCOUNT_ID), TestMessages.OCCURRED_AT));
    }

    static Stream<Arguments> invalidPayloads() {
        String opened = TestMessages.accountOpened(EVENT_ID, ACCOUNT_ID, TestMessages.OCCURRED_AT);
        return Stream.of(
                Arguments.of(POSTED, TestMessages.withEnvelopeField(VALID, "payload", null), Violation.MISSING_FIELD),
                Arguments.of(POSTED, TestMessages.withEnvelopeField(VALID, "payload", "transfer"),
                        Violation.INVALID_FIELD),
                Arguments.of(POSTED, TestMessages.withPayloadField(VALID, "sourceAccountId", TestMessages.SOURCE_IBAN),
                        Violation.INVALID_FIELD),
                Arguments.of(POSTED, TestMessages.withPayloadField(VALID, "transferId", null), Violation.MISSING_FIELD),
                Arguments.of(POSTED, TestMessages.withPayloadField(VALID, "amount",
                        Map.of("amount", "-1.00", "currency", "TRY")), Violation.INVALID_FIELD),
                Arguments.of(POSTED, TestMessages.withPayloadField(VALID, "amount",
                        Map.of("amount", "1.00", "currency", "LIRA")), Violation.INVALID_FIELD),
                Arguments.of(POSTED, TestMessages.withPayloadField(VALID, "amount", "1.00"), Violation.INVALID_FIELD),
                Arguments.of(EventCatalog.ACCOUNT_OPENED_V1.topic(), TestMessages.withPayloadField(opened, "openedAt",
                        TestMessages.HOLDER_NAME), Violation.INVALID_FIELD));
    }

    @ParameterizedTest
    @MethodSource("invalidPayloads")
    void invalidPayload_isRefusedWithoutItsValues(String topic, String message, Violation violation) {
        assertThatThrownBy(() -> reader.read(topic, bytes(message)))
                .isInstanceOfSatisfying(InvalidEventException.class, refused -> {
                    assertThat(refused.violation()).isEqualTo(violation);
                    assertThat(refused.getMessage()).doesNotContain(TestMessages.PERSONAL_DATA);
                });
    }

    private static Movement movement(UUID transferId, UUID account, Direction direction, UUID counterparty) {
        return new Movement(new EventId(EVENT_ID), new TransferId(transferId), new AccountId(account), direction,
                TestRules.lira("1500.50"), TestMessages.OCCURRED_AT, new AccountId(counterparty));
    }

    static Stream<Arguments> invalidEvents() {
        return Stream.of(
                Arguments.of(POSTED, "", Violation.MISSING_FIELD),
                Arguments.of(POSTED, "[1, 2]", Violation.MALFORMED_JSON),
                Arguments.of(POSTED, "{\"sourceIban\":\"" + TestMessages.SOURCE_IBAN, Violation.MALFORMED_JSON),
                Arguments.of("banking.transfers.requested.v1", VALID, Violation.UNKNOWN_TOPIC),
                Arguments.of(EventCatalog.ACCOUNT_OPENED_V1.topic(), VALID, Violation.EVENT_TYPE_MISMATCH),
                Arguments.of(POSTED, TestMessages.withEnvelopeField(VALID, "eventType", null),
                        Violation.MISSING_FIELD),
                Arguments.of(POSTED, TestMessages.withEnvelopeField(VALID, "schemaVersion", 2),
                        Violation.SCHEMA_VERSION_MISMATCH),
                Arguments.of(POSTED, TestMessages.withEnvelopeField(VALID, "schemaVersion", "1"),
                        Violation.INVALID_FIELD),
                Arguments.of(POSTED, TestMessages.withEnvelopeField(VALID, "eventId", TestMessages.SOURCE_IBAN),
                        Violation.INVALID_FIELD),
                Arguments.of(POSTED, TestMessages.withEnvelopeField(VALID, "eventId", null),
                        Violation.MISSING_FIELD),
                Arguments.of(POSTED, TestMessages.withEnvelopeField(VALID, "occurredAt", TestMessages.HOLDER_NAME),
                        Violation.INVALID_FIELD),
                Arguments.of(POSTED, TestMessages.withEnvelopeField(VALID, "occurredAt", "  "),
                        Violation.INVALID_FIELD));
    }

    @ParameterizedTest
    @MethodSource("invalidEvents")
    void invalidEvent_isRefusedNamingTheRuleButNoValue(String topic, String message, Violation violation) {
        assertThatThrownBy(() -> reader.read(topic, bytes(message)))
                .isInstanceOfSatisfying(InvalidEventException.class, refused -> {
                    assertThat(refused.violation()).isEqualTo(violation);
                    assertThat(refused.errorType()).isEqualTo("InvalidEventException/" + violation);
                    TestMessages.PERSONAL_DATA.forEach(value -> {
                        assertThat(refused.getMessage()).doesNotContain(value);
                        if (refused.getCause() != null) {
                            assertThat(refused.getCause().getMessage()).doesNotContain(value);
                        }
                    });
                });
    }

    @Test
    void missingMessage_isRefused() {
        assertThatThrownBy(() -> reader.read(POSTED, null)).isInstanceOf(InvalidEventException.class);
    }

    @Test
    void occurredAt_isReadLeniently() {
        assertThat(reader.occurredAt(bytes(VALID))).contains(TestMessages.OCCURRED_AT);
        assertThat(reader.occurredAt(bytes("not json"))).isEmpty();
        assertThat(reader.occurredAt(bytes(TestMessages.withEnvelopeField(VALID, "occurredAt", "yesterday"))))
                .isEmpty();
    }

    private static byte[] bytes(String message) {
        return message.getBytes(StandardCharsets.UTF_8);
    }
}
