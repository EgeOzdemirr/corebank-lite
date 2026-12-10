package io.github.egeozdemirr.corebank.transfer.application;

import io.github.egeozdemirr.corebank.transfer.domain.account.AccountId;
import io.github.egeozdemirr.corebank.transfer.domain.account.CustomerId;
import io.github.egeozdemirr.corebank.transfer.domain.identity.Iban;
import io.github.egeozdemirr.corebank.transfer.domain.money.Money;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.BeneficiaryName;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.InitiatingClient;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.TransferChannel;
import io.github.egeozdemirr.corebank.transfer.domain.user.UserId;
import java.util.Objects;

/**
 * A maker asks to move {@code amount} from a customer account to the customer account with {@code targetIban}.
 *
 * @param makerCustomerId the customer the maker's login acts for; {@code null} for a login that is no customer, which
 *                        the use case refuses
 * @param initiatedBy     the service that relays a payment the maker authorised (ADR-0026); {@code null} when the
 *                        maker asked transfer-service directly
 */
public record CreateTransferCommand(
        AccountId sourceAccountId,
        Iban targetIban,
        BeneficiaryName beneficiaryName,
        Money amount,
        TransferChannel channel,
        UserId maker,
        CustomerId makerCustomerId,
        IdempotencyKey idempotencyKey,
        InitiatingClient initiatedBy) {

    /** A maker's own request, with no service in between. */
    public CreateTransferCommand(AccountId sourceAccountId, Iban targetIban, BeneficiaryName beneficiaryName,
                                 Money amount, TransferChannel channel, UserId maker, CustomerId makerCustomerId,
                                 IdempotencyKey idempotencyKey) {
        this(sourceAccountId, targetIban, beneficiaryName, amount, channel, maker, makerCustomerId, idempotencyKey,
                null);
    }

    public CreateTransferCommand {
        Objects.requireNonNull(sourceAccountId, "sourceAccountId");
        Objects.requireNonNull(targetIban, "targetIban");
        Objects.requireNonNull(beneficiaryName, "beneficiaryName");
        Objects.requireNonNull(amount, "amount");
        Objects.requireNonNull(channel, "channel");
        Objects.requireNonNull(maker, "maker");
        Objects.requireNonNull(idempotencyKey, "idempotencyKey");
    }
}
