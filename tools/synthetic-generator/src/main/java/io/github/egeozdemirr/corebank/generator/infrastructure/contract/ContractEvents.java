package io.github.egeozdemirr.corebank.generator.infrastructure.contract;

import io.github.egeozdemirr.corebank.contracts.EventCatalog;
import io.github.egeozdemirr.corebank.contracts.events.accounts.AccountOpenedPayloadV1;
import io.github.egeozdemirr.corebank.contracts.events.accounts.AccountOpenedV1;
import io.github.egeozdemirr.corebank.contracts.events.common.MonetaryAmountV1;
import io.github.egeozdemirr.corebank.contracts.events.common.TransferDetailsV1;
import io.github.egeozdemirr.corebank.contracts.events.transfers.TransferPostedPayloadV1;
import io.github.egeozdemirr.corebank.contracts.events.transfers.TransferPostedV1;
import io.github.egeozdemirr.corebank.generator.domain.SyntheticAccount;
import io.github.egeozdemirr.corebank.generator.domain.SyntheticEvent;
import io.github.egeozdemirr.corebank.generator.domain.SyntheticEvent.AccountOpening;
import io.github.egeozdemirr.corebank.generator.domain.SyntheticEvent.TransferPosting;
import io.github.egeozdemirr.corebank.generator.domain.UserId;
import java.util.List;
import tools.jackson.databind.json.JsonMapper;

/**
 * Turns the synthetic bank's events into the contracts' events, built with the generated DTOs, keyed as P1 keys them
 * and checked against their schemas. An event that fails its schema stops the run: it would be a bug here, and a
 * consumer would only dead-letter it.
 */
public final class ContractEvents {

    private final JsonMapper jsonMapper;
    private final ContractSchemaCheck schemaCheck = new ContractSchemaCheck();

    public ContractEvents(JsonMapper jsonMapper) {
        this.jsonMapper = jsonMapper;
    }

    public ContractMessage toMessage(SyntheticEvent event) {
        return switch (event) {
            case AccountOpening opening -> checked(EventCatalog.ACCOUNT_OPENED_V1, event,
                    accountOpened(EventCatalog.ACCOUNT_OPENED_V1, opening));
            case TransferPosting posting -> checked(EventCatalog.TRANSFER_POSTED_V1, event,
                    transferPosted(EventCatalog.TRANSFER_POSTED_V1, posting));
        };
    }

    private ContractMessage checked(EventCatalog definition, SyntheticEvent event, Object contract) {
        String json = jsonMapper.writeValueAsString(contract);
        List<String> errors = schemaCheck.validate(definition, json);
        if (!errors.isEmpty()) {
            throw new IllegalStateException("Generated " + definition.eventType() + " " + event.eventId()
                    + " does not follow its schema: " + errors);
        }
        return new ContractMessage(definition, event.partitionKey().toString(), event.eventId().toString(), json);
    }

    private static AccountOpenedV1 accountOpened(EventCatalog definition, AccountOpening opening) {
        SyntheticAccount account = opening.account();
        return new AccountOpenedV1()
                .withEventId(opening.eventId().value()).withEventType(definition.eventType())
                .withSchemaVersion(definition.schemaVersion()).withOccurredAt(opening.occurredAt())
                .withCorrelationId(opening.correlationId().toString()).withActorUserId(opening.actor().value())
                .withPayload(new AccountOpenedPayloadV1()
                        .withAccountId(account.accountId().value())
                        .withIban(account.iban().value())
                        .withCustomerId(account.customerId().value())
                        .withHolderName(account.holderName())
                        .withCurrency(account.currency().getCurrencyCode())
                        .withOpenedAt(account.openedAt()));
    }

    private static TransferPostedV1 transferPosted(EventCatalog definition, TransferPosting posting) {
        TransferPostedPayloadV1 payload = new TransferPostedPayloadV1()
                .withPostingId(posting.transferId().value())
                .withPostedAt(posting.occurredAt())
                // Synthetic transfers name a checker exactly when they are above the threshold (Bank).
                .withApprovalRequired(posting.checker().isPresent());
        payload.setTransferId(posting.transferId().value());
        payload.setSourceAccountId(posting.source().accountId().value());
        payload.setSourceIban(posting.source().iban().value());
        payload.setTargetAccountId(posting.target().accountId().value());
        payload.setTargetIban(posting.target().iban().value());
        payload.setBeneficiaryName(posting.target().holderName());
        payload.setAmount(new MonetaryAmountV1()
                .withAmount(posting.amount().plainAmount())
                .withCurrency(posting.amount().currency().getCurrencyCode()));
        payload.setChannel(TransferDetailsV1.Channel.valueOf(posting.channel().name()));
        payload.setMakerUserId(posting.maker().value());
        payload.setCheckerUserId(posting.checker().map(UserId::value).orElse(null));
        payload.setInitiatingClientId(null);
        return new TransferPostedV1()
                .withEventId(posting.eventId().value()).withEventType(definition.eventType())
                .withSchemaVersion(definition.schemaVersion()).withOccurredAt(posting.occurredAt())
                .withCorrelationId(posting.correlationId().toString()).withActorUserId(posting.actor().value())
                .withPayload(payload);
    }
}
