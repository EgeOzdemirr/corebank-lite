package io.github.egeozdemirr.corebank.aml.infrastructure.party;

import io.github.egeozdemirr.corebank.aml.domain.alert.AccountId;
import io.github.egeozdemirr.corebank.aml.domain.event.EventId;
import io.github.egeozdemirr.corebank.aml.domain.party.PartyName;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.AccountHolder;
import io.github.egeozdemirr.corebank.aml.infrastructure.messaging.CheckedEvents;
import io.github.egeozdemirr.corebank.aml.infrastructure.messaging.InvalidEventException;
import io.github.egeozdemirr.corebank.aml.infrastructure.messaging.JsonFields;
import io.github.egeozdemirr.corebank.contracts.EventCatalog;
import java.util.Currency;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Reads the holder of an {@code AccountOpened} event (ADR-0001, ADR-0031) after checking its event type and schema
 * version. The IBAN and the customer are not read. A malformed event becomes an {@link InvalidEventException} that
 * names the field, never its value.
 */
@Component
class AccountHolderReader {

    private static final EventCatalog DEFINITION = EventCatalog.ACCOUNT_OPENED_V1;

    private final JsonMapper jsonMapper;

    AccountHolderReader(JsonMapper jsonMapper) {
        this.jsonMapper = jsonMapper;
    }

    AccountHolder read(String message) {
        JsonNode event = CheckedEvents.read(jsonMapper, message, DEFINITION);
        JsonNode payload = JsonFields.object(event, "payload");
        return new AccountHolder(new AccountId(JsonFields.uuid(payload, "accountId")),
                new EventId(JsonFields.uuid(event, "eventId")),
                JsonFields.parsed(payload, "currency", Currency::getInstance),
                JsonFields.parsed(payload, "holderName", PartyName::new));
    }
}
