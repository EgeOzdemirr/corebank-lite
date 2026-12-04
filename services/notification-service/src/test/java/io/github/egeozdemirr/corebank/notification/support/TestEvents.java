package io.github.egeozdemirr.corebank.notification.support;

import io.github.egeozdemirr.corebank.contracts.EventCatalog;
import io.github.egeozdemirr.corebank.contracts.events.common.MonetaryAmountV1;
import io.github.egeozdemirr.corebank.contracts.events.common.TransferDetailsV1;
import io.github.egeozdemirr.corebank.contracts.events.transfers.TransferFailedPayloadV1;
import io.github.egeozdemirr.corebank.contracts.events.transfers.TransferFailedV1;
import io.github.egeozdemirr.corebank.contracts.events.transfers.TransferPostedPayloadV1;
import io.github.egeozdemirr.corebank.contracts.events.transfers.TransferPostedV1;
import io.github.egeozdemirr.corebank.notification.domain.transfer.AccountId;
import io.github.egeozdemirr.corebank.notification.domain.transfer.MaskedIban;
import io.github.egeozdemirr.corebank.notification.domain.transfer.Money;
import io.github.egeozdemirr.corebank.notification.domain.transfer.Outcome;
import io.github.egeozdemirr.corebank.notification.domain.transfer.Party;
import io.github.egeozdemirr.corebank.notification.domain.transfer.TransferId;
import io.github.egeozdemirr.corebank.notification.domain.transfer.TransferOutcome;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import tools.jackson.databind.json.JsonMapper;

/**
 * Synthetic transfer outcome events for tests, with the synthetic bank code 99999. The IBANs and the name are personal
 * data in a real event and must never appear in a log line; {@link #PERSONAL_DATA} lists them.
 */
public final class TestEvents {

    public static final String SOURCE_IBAN = "TR990999990000000000001111";
    public static final String TARGET_IBAN = "TR990999990000000000002222";
    public static final String BENEFICIARY_NAME = "Sentetik Alıcı Yılmaz";
    public static final String AMOUNT = "1500.50";
    public static final String CURRENCY = "TRY";
    public static final String FAILURE_CODE = "INSUFFICIENT_FUNDS";
    public static final Instant OCCURRED_AT = Instant.parse("2026-12-04T09:15:30.123456Z");
    private static final String CORRELATION_ID = "corr-notification-test";
    private static final String MAKER = "maker-1";
    private static final JsonMapper JSON = JsonMapper.builder().build();

    /** Nothing of this may reach a log line, the database or an exception message. */
    public static final List<String> PERSONAL_DATA = List.of(SOURCE_IBAN, TARGET_IBAN, BENEFICIARY_NAME,
            "@example.invalid", "+999");

    private TestEvents() {
    }

    public static TransferOutcome posted() {
        return posted(UUID.randomUUID());
    }

    public static TransferOutcome posted(UUID eventId) {
        return outcome(eventId, new Outcome.Posted());
    }

    public static TransferOutcome failed() {
        return outcome(UUID.randomUUID(), new Outcome.Failed(FAILURE_CODE));
    }

    private static TransferOutcome outcome(UUID eventId, Outcome outcome) {
        return new TransferOutcome(eventId, new TransferId(UUID.randomUUID()),
                new Party(new AccountId(UUID.randomUUID()), MaskedIban.of(SOURCE_IBAN, "sourceIban")),
                new Party(new AccountId(UUID.randomUUID()), MaskedIban.of(TARGET_IBAN, "targetIban")),
                Money.of(AMOUNT, CURRENCY), outcome);
    }

    /** A message as the transfer-service relay publishes it, built from the generated contract classes. */
    public static String message(EventCatalog definition, UUID eventId, UUID sourceAccountId, UUID targetAccountId) {
        return message(definition, definition.eventType(), eventId, sourceAccountId, targetAccountId);
    }

    /** Like {@link #message(EventCatalog, UUID, UUID, UUID)}, with the event type the message claims to be. */
    public static String message(EventCatalog definition, String eventType, UUID eventId, UUID sourceAccountId,
                                 UUID targetAccountId) {
        Object event = switch (definition) {
            case TRANSFER_POSTED_V1 -> new TransferPostedV1().withEventId(eventId).withEventType(eventType)
                    .withSchemaVersion(definition.schemaVersion()).withOccurredAt(OCCURRED_AT)
                    .withCorrelationId(CORRELATION_ID).withActorUserId(MAKER)
                    .withPayload(details(new TransferPostedPayloadV1().withPostingId(UUID.randomUUID())
                            .withPostedAt(OCCURRED_AT), sourceAccountId, targetAccountId));
            case TRANSFER_FAILED_V1 -> new TransferFailedV1().withEventId(eventId).withEventType(eventType)
                    .withSchemaVersion(definition.schemaVersion()).withOccurredAt(OCCURRED_AT)
                    .withCorrelationId(CORRELATION_ID).withActorUserId(MAKER)
                    .withPayload(details(new TransferFailedPayloadV1().withFailureCode(FAILURE_CODE)
                            .withFailedAt(OCCURRED_AT), sourceAccountId, targetAccountId));
            default -> throw new IllegalArgumentException("Not a transfer outcome: " + definition);
        };
        return JSON.writeValueAsString(event);
    }

    private static <T extends TransferDetailsV1> T details(T payload, UUID sourceAccountId, UUID targetAccountId) {
        payload.setTransferId(UUID.randomUUID());
        payload.setSourceAccountId(sourceAccountId);
        payload.setSourceIban(SOURCE_IBAN);
        payload.setTargetAccountId(targetAccountId);
        payload.setTargetIban(TARGET_IBAN);
        payload.setBeneficiaryName(BENEFICIARY_NAME);
        payload.setAmount(new MonetaryAmountV1().withAmount(AMOUNT).withCurrency(CURRENCY));
        payload.setChannel(TransferDetailsV1.Channel.INTERNET_BANKING);
        payload.setMakerUserId(MAKER);
        return payload;
    }
}
