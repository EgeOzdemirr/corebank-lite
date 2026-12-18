package io.github.egeozdemirr.corebank.aml.infrastructure.party;

import io.github.egeozdemirr.corebank.aml.domain.alert.TransferId;
import io.github.egeozdemirr.corebank.aml.domain.event.EventId;
import io.github.egeozdemirr.corebank.aml.domain.party.Iban;
import io.github.egeozdemirr.corebank.aml.domain.party.PartyName;
import io.github.egeozdemirr.corebank.aml.domain.party.TransferParties;
import io.github.egeozdemirr.corebank.aml.infrastructure.messaging.InvalidEventException;
import io.github.egeozdemirr.corebank.aml.infrastructure.messaging.InvalidEventException.Violation;
import io.github.egeozdemirr.corebank.aml.infrastructure.messaging.JsonFields;
import io.github.egeozdemirr.corebank.contracts.EventCatalog;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Reads the parties of a {@code TransferPosted} event (ADR-0001, ADR-0030) after checking its event type and schema
 * version: the transfer's id and time, both IBANs and the beneficiary name. A malformed event becomes an
 * {@link InvalidEventException} that names the field, never its value.
 */
@Component
class TransferPartiesReader {

    private static final EventCatalog DEFINITION = EventCatalog.TRANSFER_POSTED_V1;
    private static final String MESSAGE = "message";
    private static final String EVENT_TYPE = "eventType";
    private static final String SCHEMA_VERSION = "schemaVersion";

    private final JsonMapper jsonMapper;

    TransferPartiesReader(JsonMapper jsonMapper) {
        this.jsonMapper = jsonMapper;
    }

    /** The event's id and the transfer's parties. */
    PostedParties read(String message) {
        JsonNode event = parse(message);
        if (!DEFINITION.eventType().equals(JsonFields.text(event, EVENT_TYPE))) {
            throw new InvalidEventException(Violation.EVENT_TYPE_MISMATCH, EVENT_TYPE);
        }
        if (DEFINITION.schemaVersion() != JsonFields.integer(event, SCHEMA_VERSION)) {
            throw new InvalidEventException(Violation.SCHEMA_VERSION_MISMATCH, SCHEMA_VERSION);
        }
        JsonNode payload = JsonFields.object(event, "payload");
        return new PostedParties(new EventId(JsonFields.uuid(event, "eventId")), new TransferParties(
                new TransferId(JsonFields.uuid(payload, "transferId")), JsonFields.instant(event, "occurredAt"),
                JsonFields.parsed(payload, "sourceIban", Iban::new),
                JsonFields.parsed(payload, "targetIban", Iban::new),
                JsonFields.parsed(payload, "beneficiaryName", PartyName::new)));
    }

    private JsonNode parse(String message) {
        if (message == null || message.isBlank()) {
            throw new InvalidEventException(Violation.MISSING_FIELD, MESSAGE);
        }
        try {
            JsonNode event = jsonMapper.readTree(message);
            if (!event.isObject()) {
                throw new InvalidEventException(Violation.MALFORMED_JSON, MESSAGE);
            }
            return event;
        } catch (JacksonException malformed) {
            throw new InvalidEventException(Violation.MALFORMED_JSON, MESSAGE, malformed);
        }
    }

    /** A posted transfer's event id and parties. */
    record PostedParties(EventId eventId, TransferParties parties) {
    }
}
