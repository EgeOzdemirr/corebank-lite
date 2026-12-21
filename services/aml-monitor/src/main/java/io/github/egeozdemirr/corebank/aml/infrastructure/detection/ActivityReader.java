package io.github.egeozdemirr.corebank.aml.infrastructure.detection;

import io.github.egeozdemirr.corebank.aml.domain.alert.AccountId;
import io.github.egeozdemirr.corebank.aml.domain.alert.TransferId;
import io.github.egeozdemirr.corebank.aml.domain.detection.AccountActivity;
import io.github.egeozdemirr.corebank.aml.domain.detection.AccountOpening;
import io.github.egeozdemirr.corebank.aml.domain.detection.Direction;
import io.github.egeozdemirr.corebank.aml.domain.detection.Movement;
import io.github.egeozdemirr.corebank.aml.domain.event.EventId;
import io.github.egeozdemirr.corebank.aml.domain.rule.Money;
import io.github.egeozdemirr.corebank.aml.infrastructure.messaging.InvalidEventException.Violation;
import io.github.egeozdemirr.corebank.aml.infrastructure.messaging.InvalidEventException;
import io.github.egeozdemirr.corebank.aml.infrastructure.messaging.JsonFields;
import io.github.egeozdemirr.corebank.contracts.EventCatalog;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Currency;
import java.util.List;
import tools.jackson.databind.JsonNode;

/**
 * Reads what the rules need from a monitored event's payload (ADR-0028): account and transfer ids, amounts and times.
 * Names and IBANs are never read, so they never reach Kafka Streams state. A transfer becomes two activities: money
 * leaving its source account and arriving at its target, each at the time the event happened and each naming the
 * other account.
 */
final class ActivityReader {

    private static final String PAYLOAD = "payload";
    private static final String AMOUNT = "amount";

    List<AccountActivity> read(EventCatalog definition, JsonNode event, EventId eventId, Instant occurredAt) {
        JsonNode payload = JsonFields.object(event, PAYLOAD);
        return switch (definition) {
            case ACCOUNT_OPENED_V1 -> List.of(new AccountOpening(eventId, account(payload, "accountId"),
                    JsonFields.instant(payload, "openedAt")));
            case TRANSFER_POSTED_V1 -> movements(payload, eventId, occurredAt);
            default -> throw new InvalidEventException(Violation.UNKNOWN_TOPIC, "topic");
        };
    }

    private static List<AccountActivity> movements(JsonNode payload, EventId eventId, Instant occurredAt) {
        TransferId transferId = new TransferId(JsonFields.uuid(payload, "transferId"));
        Money amount = money(JsonFields.object(payload, AMOUNT));
        AccountId source = account(payload, "sourceAccountId");
        AccountId target = account(payload, "targetAccountId");
        return List.of(
                new Movement(eventId, transferId, source, Direction.OUTGOING, amount, occurredAt, target),
                new Movement(eventId, transferId, target, Direction.INCOMING, amount, occurredAt, source));
    }

    private static AccountId account(JsonNode payload, String field) {
        return new AccountId(JsonFields.uuid(payload, field));
    }

    private static Money money(JsonNode amount) {
        Currency currency = JsonFields.parsed(amount, "currency", Currency::getInstance);
        return JsonFields.parsed(amount, AMOUNT, value -> new Money(new BigDecimal(value), currency));
    }
}
