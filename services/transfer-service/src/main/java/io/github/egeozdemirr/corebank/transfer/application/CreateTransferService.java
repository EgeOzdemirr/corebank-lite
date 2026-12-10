package io.github.egeozdemirr.corebank.transfer.application;

import io.github.egeozdemirr.corebank.transfer.application.port.AccountDirectory;
import io.github.egeozdemirr.corebank.transfer.application.port.TransferReader;
import io.github.egeozdemirr.corebank.transfer.domain.account.CustomerId;
import io.github.egeozdemirr.corebank.transfer.domain.exception.AccountNotActiveException;
import io.github.egeozdemirr.corebank.transfer.domain.exception.ChannelNotAllowedException;
import io.github.egeozdemirr.corebank.transfer.domain.exception.CustomerIdentityRequiredException;
import io.github.egeozdemirr.corebank.transfer.domain.exception.SourceAccountNotOwnedException;
import io.github.egeozdemirr.corebank.transfer.domain.policy.TransferPolicy;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.Transfer;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.TransferChannel;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.TransferId;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.TransferOrder;
import java.time.Clock;
import org.springframework.stereotype.Service;

/**
 * Creates a transfer. Every check that can fail runs before anything is recorded, so a rejected request leaves no
 * row, no event and no limit usage behind; then the transfer is recorded and, if approved, posted. Only a customer
 * creates transfers, and only from their own account (ADR-0012); the same checks hold for a payment that
 * open-banking-service relays (ADR-0026). Only such a relayed payment may use the {@code OPEN_BANKING} channel.
 */
@Service
public class CreateTransferService {

    private final AccountDirectory accountDirectory;
    private final TransferReader transferReader;
    private final TransferPolicy policy;
    private final TransferRecorder recorder;
    private final TransferPostingStep postingStep;
    private final Clock clock;

    public CreateTransferService(AccountDirectory accountDirectory, TransferReader transferReader,
                                 TransferPolicy policy, TransferRecorder recorder, TransferPostingStep postingStep,
                                 Clock clock) {
        this.accountDirectory = accountDirectory;
        this.transferReader = transferReader;
        this.policy = policy;
        this.recorder = recorder;
        this.postingStep = postingStep;
        this.clock = clock;
    }

    /**
     * Local checks first (channel, customer login, single limit), so an invalid request never waits for
     * account-service.
     * Ownership is checked before the account's state, so a customer learns nothing about someone else's account.
     */
    public Transfer create(CreateTransferCommand command) {
        requireChannelAllowed(command);
        CustomerId customer = requireCustomer(command);
        policy.requireWithinSingleTransactionLimit(command.amount());
        CustomerAccount source = requireActive(requireOwnedBy(accountDirectory.findById(command.sourceAccountId()),
                customer));
        CustomerAccount target = requireActive(accountDirectory.findByIban(command.targetIban()));
        TransferOrder order = new TransferOrder(source.reference(), target.reference(), command.beneficiaryName(),
                command.amount(), command.channel(), command.maker(), command.initiatedBy());
        Transfer transfer = Transfer.request(TransferId.newId(), order, policy, clock.instant());
        Transfer recorded = recordOnce(transfer, command);
        return postingStep.postIfApproved(recorded);
    }

    /**
     * The database refuses a second transfer with the maker's idempotency key even if the idempotency store was
     * bypassed (for example after an expired lease); the client learns which transfer the key created.
     */
    private Transfer recordOnce(Transfer transfer, CreateTransferCommand command) {
        try {
            return recorder.recordRequest(transfer, policy.dailyLimit(command.amount().currency()),
                    command.idempotencyKey());
        } catch (DuplicateIdempotencyKeyException duplicate) {
            Transfer existing = transferReader.findByIdempotencyKey(command.maker(), command.idempotencyKey())
                    .orElseThrow(() -> duplicate);
            throw new IdempotencyKeyAlreadyUsedException(existing.id(), duplicate);
        }
    }

    /** The channel is the payment's origin as monitoring sees it: OPEN_BANKING only through the relaying service. */
    private static void requireChannelAllowed(CreateTransferCommand command) {
        if (command.channel() == TransferChannel.OPEN_BANKING && command.initiatedBy() == null) {
            throw new ChannelNotAllowedException(command.channel());
        }
    }

    private static CustomerId requireCustomer(CreateTransferCommand command) {
        if (command.makerCustomerId() == null) {
            throw new CustomerIdentityRequiredException();
        }
        return command.makerCustomerId();
    }

    private static CustomerAccount requireOwnedBy(CustomerAccount account, CustomerId customer) {
        if (!account.isOwnedBy(customer)) {
            throw new SourceAccountNotOwnedException(account.reference().accountId());
        }
        return account;
    }

    private static CustomerAccount requireActive(CustomerAccount account) {
        if (!account.active()) {
            throw new AccountNotActiveException(account.reference().accountId());
        }
        return account;
    }
}
