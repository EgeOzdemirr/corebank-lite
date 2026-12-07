package io.github.egeozdemirr.corebank.notification.api.messaging;

import io.github.egeozdemirr.corebank.contracts.EventCatalog;
import io.github.egeozdemirr.corebank.notification.domain.transfer.AccountId;
import io.github.egeozdemirr.corebank.notification.domain.transfer.InvalidTransferOutcomeException;
import io.github.egeozdemirr.corebank.notification.domain.transfer.InvalidTransferOutcomeException.Violation;
import io.github.egeozdemirr.corebank.notification.domain.transfer.MaskedIban;
import io.github.egeozdemirr.corebank.notification.domain.transfer.Money;
import io.github.egeozdemirr.corebank.notification.domain.transfer.Outcome;
import io.github.egeozdemirr.corebank.notification.domain.transfer.Party;
import io.github.egeozdemirr.corebank.notification.domain.transfer.TransferId;
import io.github.egeozdemirr.corebank.notification.domain.transfer.TransferOutcome;
import java.util.UUID;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Reads a {@code TransferPosted}, {@code TransferFailed} or {@code TransferReversed} event (ADR-0001) into a
 * {@link TransferOutcome}, after checking that its event type and schema version are the ones the event catalog names
 * for its topic.
 *
 * <p>Only the fields a notification needs are read. The beneficiary name, a reversal's reason code and the staff ids
 * are never touched, and IBANs are masked as soon as they are read. Parse errors become
 * {@link InvalidTransferOutcomeException}s without the parser's message, which would quote the event.
 */
@Component
class TransferOutcomeReader {

    static final String EVENT_ID = "eventId";
    static final String EVENT_TYPE = "eventType";
    static final String SCHEMA_VERSION = "schemaVersion";
    static final String PAYLOAD = "payload";
    static final String TRANSFER_ID = "transferId";
    static final String SOURCE_ACCOUNT_ID = "sourceAccountId";
    static final String SOURCE_IBAN = "sourceIban";
    static final String TARGET_ACCOUNT_ID = "targetAccountId";
    static final String TARGET_IBAN = "targetIban";
    static final String AMOUNT = "amount";
    static final String CURRENCY = "currency";
    static final String FAILURE_CODE = "failureCode";
    private static final String MESSAGE = "message";
    private static final String TOPIC = "topic";

    private final JsonMapper jsonMapper;

    TransferOutcomeReader(JsonMapper jsonMapper) {
        this.jsonMapper = jsonMapper;
    }

    TransferOutcome read(String topic, String message) {
        EventCatalog definition = NotifiedTopics.definitionOf(topic)
                .orElseThrow(() -> new InvalidTransferOutcomeException(Violation.UNKNOWN_TOPIC, TOPIC));
        JsonNode event = parse(message);
        if (!definition.eventType().equals(text(event, EVENT_TYPE))) {
            throw new InvalidTransferOutcomeException(Violation.EVENT_TYPE_MISMATCH, EVENT_TYPE);
        }
        if (definition.schemaVersion() != schemaVersion(event)) {
            throw new InvalidTransferOutcomeException(Violation.SCHEMA_VERSION_MISMATCH, SCHEMA_VERSION);
        }
        JsonNode payload = object(event, PAYLOAD);
        JsonNode amount = object(payload, AMOUNT);
        return new TransferOutcome(uuid(event, EVENT_ID), new TransferId(uuid(payload, TRANSFER_ID)),
                party(payload, SOURCE_ACCOUNT_ID, SOURCE_IBAN), party(payload, TARGET_ACCOUNT_ID, TARGET_IBAN),
                Money.of(text(amount, AMOUNT), text(amount, CURRENCY)), outcome(definition, payload));
    }

    private JsonNode parse(String message) {
        if (message == null || message.isBlank()) {
            throw new InvalidTransferOutcomeException(Violation.MISSING_FIELD, MESSAGE);
        }
        try {
            JsonNode event = jsonMapper.readTree(message);
            if (!event.isObject()) {
                throw new InvalidTransferOutcomeException(Violation.MALFORMED_JSON, MESSAGE);
            }
            return event;
        } catch (JacksonException exception) {
            throw new InvalidTransferOutcomeException(Violation.MALFORMED_JSON, MESSAGE, exception);
        }
    }

    private static Outcome outcome(EventCatalog definition, JsonNode payload) {
        return switch (definition) {
            case TRANSFER_FAILED_V1 -> new Outcome.Failed(text(payload, FAILURE_CODE));
            case TRANSFER_REVERSED_V1 -> new Outcome.Reversed();
            default -> new Outcome.Posted();
        };
    }

    private static Party party(JsonNode payload, String accountIdField, String ibanField) {
        return new Party(new AccountId(uuid(payload, accountIdField)), MaskedIban.of(text(payload, ibanField),
                ibanField));
    }

    private static int schemaVersion(JsonNode event) {
        JsonNode value = present(event, SCHEMA_VERSION);
        if (!value.isIntegralNumber() || !value.canConvertToInt()) {
            throw new InvalidTransferOutcomeException(Violation.INVALID_FIELD, SCHEMA_VERSION);
        }
        return value.intValue();
    }

    private static UUID uuid(JsonNode node, String field) {
        try {
            return UUID.fromString(text(node, field));
        } catch (IllegalArgumentException exception) {
            throw new InvalidTransferOutcomeException(Violation.INVALID_FIELD, field, exception);
        }
    }

    private static JsonNode object(JsonNode node, String field) {
        JsonNode value = present(node, field);
        if (!value.isObject()) {
            throw new InvalidTransferOutcomeException(Violation.INVALID_FIELD, field);
        }
        return value;
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = present(node, field);
        if (!value.isString() || value.stringValue().isBlank()) {
            throw new InvalidTransferOutcomeException(Violation.INVALID_FIELD, field);
        }
        return value.stringValue();
    }

    private static JsonNode present(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || value.isNull()) {
            throw new InvalidTransferOutcomeException(Violation.MISSING_FIELD, field);
        }
        return value;
    }
}
