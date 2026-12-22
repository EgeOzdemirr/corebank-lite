package io.github.egeozdemirr.corebank.aml.infrastructure.detection;

import io.github.egeozdemirr.corebank.aml.domain.alert.AccountId;
import io.github.egeozdemirr.corebank.aml.domain.alert.TransferId;
import io.github.egeozdemirr.corebank.aml.domain.event.EventId;
import io.github.egeozdemirr.corebank.aml.domain.party.PartyName;
import io.github.egeozdemirr.corebank.aml.domain.rule.Money;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.ScreenedParty;
import io.github.egeozdemirr.corebank.aml.infrastructure.messaging.InvalidEventException.Violation;
import io.github.egeozdemirr.corebank.aml.infrastructure.messaging.InvalidEventException;
import io.github.egeozdemirr.corebank.aml.infrastructure.messaging.JsonFields;
import io.github.egeozdemirr.corebank.contracts.EventCatalog;
import java.time.Instant;
import java.util.Currency;
import java.util.List;
import tools.jackson.databind.JsonNode;

/**
 * Reads the name a monitored event gives an account's holder, for sanctions screening (R05, ADR-0031): a posted
 * transfer's beneficiary, the holder of its target account, and the holder of an account just opened. The name is
 * kept only in the event while it passes; IBANs are not read.
 */
final class PartyReader {

    private static final String PAYLOAD = "payload";

    List<ScreenedParty> read(EventCatalog definition, JsonNode event, EventId eventId, Instant occurredAt) {
        JsonNode payload = JsonFields.object(event, PAYLOAD);
        return switch (definition) {
            case ACCOUNT_OPENED_V1 -> List.of(new ScreenedParty(eventId, occurredAt, account(payload, "accountId"),
                    List.of(), Money.zero(JsonFields.parsed(payload, "currency", Currency::getInstance)),
                    name(payload, "holderName")));
            case TRANSFER_POSTED_V1 -> List.of(new ScreenedParty(eventId, occurredAt,
                    account(payload, "targetAccountId"),
                    List.of(new TransferId(JsonFields.uuid(payload, "transferId"))),
                    ActivityReader.money(JsonFields.object(payload, "amount")), name(payload, "beneficiaryName")));
            default -> throw new InvalidEventException(Violation.UNKNOWN_TOPIC, "topic");
        };
    }

    private static AccountId account(JsonNode payload, String field) {
        return new AccountId(JsonFields.uuid(payload, field));
    }

    private static PartyName name(JsonNode payload, String field) {
        return JsonFields.parsed(payload, field, PartyName::new);
    }
}
