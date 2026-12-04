package io.github.egeozdemirr.corebank.audit.api.messaging;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.egeozdemirr.corebank.audit.domain.trail.AuditedEvent;
import io.github.egeozdemirr.corebank.audit.domain.trail.InvalidAuditEventException;
import io.github.egeozdemirr.corebank.audit.domain.trail.InvalidAuditEventException.Violation;
import io.github.egeozdemirr.corebank.audit.support.TestEvents;
import io.github.egeozdemirr.corebank.contracts.EventCatalog;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.json.JsonMapper;

class EnvelopeReaderTest {

    private static final String POSTED_TOPIC = EventCatalog.TRANSFER_POSTED_V1.topic();

    private final EnvelopeReader reader = new EnvelopeReader(JsonMapper.builder().build());

    @ParameterizedTest
    @EnumSource(EventCatalog.class)
    void everyCatalogEvent_isReadFromItsTopic(EventCatalog definition) {
        UUID eventId = UUID.randomUUID();
        String message = TestEvents.message(eventId, definition);

        AuditedEvent event = reader.read(definition.topic(), message);

        assertThat(event.eventId()).isEqualTo(eventId);
        assertThat(event.eventType()).isEqualTo(definition.eventType());
        assertThat(event.schemaVersion()).isEqualTo(definition.schemaVersion());
        assertThat(event.topic()).isEqualTo(definition.topic());
        assertThat(event.occurredAt()).isEqualTo(TestEvents.OCCURRED_AT);
        assertThat(event.correlationId()).isEqualTo(TestEvents.CORRELATION_ID);
        assertThat(event.actorUserId()).isEqualTo(TestEvents.ACTOR);
        assertThat(event.payload()).as("kept exactly as published").isEqualTo(message);
    }

    @Test
    void auditedTopics_areTheCatalogTopics() {
        assertThat(new AuditedTopics().names()).hasSize(EventCatalog.values().length)
                .contains(POSTED_TOPIC, EventCatalog.ACCOUNT_OPENED_V1.topic());
    }

    @Test
    void unknownTopic_isRefused() {
        assertViolation("banking.unknown.v1", TestEvents.message(UUID.randomUUID(), EventCatalog.TRANSFER_POSTED_V1),
                Violation.UNKNOWN_TOPIC);
    }

    @Test
    void eventOnAnotherEventsTopic_isRefused() {
        String failed = TestEvents.message(UUID.randomUUID(), EventCatalog.TRANSFER_FAILED_V1);

        assertViolation(POSTED_TOPIC, failed, Violation.EVENT_TYPE_MISMATCH);
    }

    @Test
    void schemaVersionOtherThanTheTopics_isRefused() {
        String version2 = TestEvents.message(UUID.randomUUID(), "TransferPosted", 2);

        assertViolation(POSTED_TOPIC, version2, Violation.SCHEMA_VERSION_MISMATCH);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = " ")
    void emptyMessage_isRefused(String message) {
        assertViolation(POSTED_TOPIC, message, Violation.MISSING_FIELD);
    }

    @ParameterizedTest
    @ValueSource(strings = {"{\"eventId\":", "[1,2]", "\"text\""})
    void messageThatIsNotAJsonObject_isRefused(String message) {
        assertViolation(POSTED_TOPIC, message, Violation.MALFORMED_JSON);
    }

    /** The parser's message quotes the input; the exception that may reach a log must not. */
    @Test
    void malformedMessage_doesNotQuoteItsContent() {
        String message = "{\"sourceIban\": " + TestEvents.PERSONAL_DATA_MARKER + "}";

        assertThatThrownBy(() -> reader.read(POSTED_TOPIC, message))
                .isInstanceOf(InvalidAuditEventException.class)
                .satisfies(exception -> {
                    assertThat(exception.getMessage()).doesNotContain(TestEvents.PERSONAL_DATA_MARKER);
                    assertThat(exception.getCause().getMessage()).doesNotContain(TestEvents.PERSONAL_DATA_MARKER);
                });
    }

    @ParameterizedTest
    @ValueSource(strings = {"eventId", "eventType", "schemaVersion", "occurredAt", "correlationId", "actorUserId"})
    void missingEnvelopeField_isRefused(String field) {
        String message = TestEvents.message(UUID.randomUUID(), EventCatalog.TRANSFER_POSTED_V1)
                .replaceFirst("\"" + field + "\":(\"[^\"]*\"|\\d+),", "");

        assertViolation(POSTED_TOPIC, message, Violation.MISSING_FIELD);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "\"eventId\":\"[^\"]*\"       | \"eventId\":\"not-a-uuid\"    | INVALID_FIELD",
        "\"eventId\":\"[^\"]*\"       | \"eventId\":null            | MISSING_FIELD",
        "\"occurredAt\":\"[^\"]*\"    | \"occurredAt\":\"yesterday\"  | INVALID_FIELD",
        "\"schemaVersion\":1        | \"schemaVersion\":\"1\"       | INVALID_FIELD",
        "\"schemaVersion\":1        | \"schemaVersion\":1.5         | INVALID_FIELD",
        "\"schemaVersion\":1        | \"schemaVersion\":99999999999 | INVALID_FIELD",
        "\"correlationId\":\"[^\"]*\" | \"correlationId\":\" \"      | INVALID_FIELD",
        "\"actorUserId\":\"[^\"]*\"   | \"actorUserId\":7            | INVALID_FIELD"})
    void invalidEnvelopeField_isRefused(String original, String replacement, Violation violation) {
        String message = TestEvents.message(UUID.randomUUID(), EventCatalog.TRANSFER_POSTED_V1)
                .replaceFirst(original, replacement);

        assertViolation(POSTED_TOPIC, message, violation);
    }

    private void assertViolation(String topic, String message, Violation violation) {
        assertThatThrownBy(() -> reader.read(topic, message))
                .isInstanceOfSatisfying(InvalidAuditEventException.class,
                        invalid -> assertThat(invalid.violation()).isEqualTo(violation));
    }
}
