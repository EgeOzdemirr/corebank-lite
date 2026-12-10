package io.github.egeozdemirr.corebank.transfer.application;

import io.github.egeozdemirr.corebank.transfer.domain.account.AccountId;
import io.github.egeozdemirr.corebank.transfer.domain.account.CustomerId;
import io.github.egeozdemirr.corebank.transfer.domain.identity.Iban;
import io.github.egeozdemirr.corebank.transfer.domain.money.Money;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.BeneficiaryName;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.InitiatingClient;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.TransferChannel;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.TransferOrder;
import io.github.egeozdemirr.corebank.transfer.domain.user.UserId;
import java.util.Objects;
import java.util.Optional;

/**
 * A payment that a customer authorised in open-banking-service, relayed by {@code initiatedBy} (ADR-0026). The
 * customer is the maker; transfer-service checks the debtor account against {@code customerId} itself.
 *
 * @param customerUser the customer's user id, the subject of the login that authorised the payment
 */
public record InitiatePaymentCommand(
        PaymentId paymentId,
        UserId customerUser,
        CustomerId customerId,
        AccountId debtorAccountId,
        Iban creditorIban,
        BeneficiaryName creditorName,
        Money amount,
        InitiatingClient initiatedBy) {

    public InitiatePaymentCommand {
        Objects.requireNonNull(paymentId, "paymentId");
        Objects.requireNonNull(customerUser, "customerUser");
        Objects.requireNonNull(customerId, "customerId");
        Objects.requireNonNull(debtorAccountId, "debtorAccountId");
        Objects.requireNonNull(creditorIban, "creditorIban");
        Objects.requireNonNull(creditorName, "creditorName");
        Objects.requireNonNull(amount, "amount");
        Objects.requireNonNull(initiatedBy, "initiatedBy");
    }

    CreateTransferCommand toTransferCommand() {
        return new CreateTransferCommand(debtorAccountId, creditorIban, creditorName, amount,
                TransferChannel.OPEN_BANKING, customerUser, customerId, idempotencyKey(), initiatedBy);
    }

    IdempotencyKey idempotencyKey() {
        return paymentId.idempotencyKey();
    }

    /** Whether {@code order} is the transfer of this very payment, as a repeated call must find it. */
    boolean isPaymentOf(TransferOrder order) {
        return order.initiatingClient().equals(Optional.of(initiatedBy))
                && order.source().accountId().equals(debtorAccountId)
                && order.target().iban().equals(creditorIban)
                && order.beneficiaryName().equals(creditorName)
                && order.amount().equals(amount);
    }
}
