package io.github.egeozdemirr.corebank.transfer.domain.transfer;

import io.github.egeozdemirr.corebank.transfer.domain.account.AccountReference;
import io.github.egeozdemirr.corebank.transfer.domain.exception.CurrencyMismatchException;
import io.github.egeozdemirr.corebank.transfer.domain.exception.SameAccountTransferException;
import io.github.egeozdemirr.corebank.transfer.domain.money.Money;
import io.github.egeozdemirr.corebank.transfer.domain.user.UserId;
import java.util.Objects;
import java.util.Optional;

/**
 * What the maker asked for. Immutable: approval and posting change the transfer's status, never its content.
 * Invariants: two different accounts, a positive amount, one currency on both accounts and the amount, and an
 * initiating client only on the {@code OPEN_BANKING} channel. The initiating client is {@code null} when the maker
 * asked transfer-service directly.
 */
public record TransferOrder(
        AccountReference source,
        AccountReference target,
        BeneficiaryName beneficiaryName,
        Money amount,
        TransferChannel channel,
        UserId maker,
        InitiatingClient initiatedBy) {

    /** An order the maker gave transfer-service directly, without a service in between. */
    public TransferOrder(AccountReference source, AccountReference target, BeneficiaryName beneficiaryName,
                         Money amount, TransferChannel channel, UserId maker) {
        this(source, target, beneficiaryName, amount, channel, maker, null);
    }

    public TransferOrder {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(beneficiaryName, "beneficiaryName");
        Objects.requireNonNull(amount, "amount").requirePositive();
        Objects.requireNonNull(channel, "channel");
        Objects.requireNonNull(maker, "maker");
        if (source.accountId().equals(target.accountId())) {
            throw new SameAccountTransferException(source.accountId());
        }
        requireCurrencyOf(source, amount);
        requireCurrencyOf(target, amount);
        if (initiatedBy != null && channel != TransferChannel.OPEN_BANKING) {
            throw new IllegalArgumentException("Only an open banking payment has an initiating client");
        }
    }

    public Optional<InitiatingClient> initiatingClient() {
        return Optional.ofNullable(initiatedBy);
    }

    private static void requireCurrencyOf(AccountReference account, Money amount) {
        if (!amount.hasCurrency(account.currency())) {
            throw new CurrencyMismatchException(account.currency(), amount.currency());
        }
    }
}
