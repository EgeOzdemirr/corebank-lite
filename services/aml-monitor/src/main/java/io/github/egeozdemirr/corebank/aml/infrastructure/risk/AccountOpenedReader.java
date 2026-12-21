package io.github.egeozdemirr.corebank.aml.infrastructure.risk;

import io.github.egeozdemirr.corebank.aml.domain.alert.AccountId;
import io.github.egeozdemirr.corebank.aml.domain.event.EventId;
import io.github.egeozdemirr.corebank.aml.domain.risk.CustomerId;
import io.github.egeozdemirr.corebank.aml.infrastructure.messaging.CheckedEvents;
import io.github.egeozdemirr.corebank.aml.infrastructure.messaging.JsonFields;
import io.github.egeozdemirr.corebank.contracts.EventCatalog;
import java.time.Instant;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Reads an {@code AccountOpened} event's identifiers (ADR-0001, ADR-0028): the account, its customer and the opening's
 * time. The event also carries the holder's name and the IBAN; they are never read here.
 */
@Component
class AccountOpenedReader {

    private static final EventCatalog DEFINITION = EventCatalog.ACCOUNT_OPENED_V1;

    private final JsonMapper jsonMapper;

    AccountOpenedReader(JsonMapper jsonMapper) {
        this.jsonMapper = jsonMapper;
    }

    OpenedAccount read(String message) {
        JsonNode event = CheckedEvents.read(jsonMapper, message, DEFINITION);
        JsonNode payload = JsonFields.object(event, "payload");
        return new OpenedAccount(new EventId(JsonFields.uuid(event, "eventId")),
                new AccountId(JsonFields.uuid(payload, "accountId")),
                new CustomerId(JsonFields.uuid(payload, "customerId")), JsonFields.instant(event, "occurredAt"));
    }

    /** An opening's event id, account, customer and time. */
    record OpenedAccount(EventId eventId, AccountId account, CustomerId customer, Instant openedAt) {
    }
}
