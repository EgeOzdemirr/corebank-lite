package io.github.egeozdemirr.corebank.transfer.application;

import io.github.egeozdemirr.corebank.transfer.application.port.ActorContext;
import io.github.egeozdemirr.corebank.transfer.application.port.TransferReader;
import io.github.egeozdemirr.corebank.transfer.domain.exception.PaymentIdConflictException;
import io.github.egeozdemirr.corebank.transfer.domain.exception.TransferNotFoundException;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.InitiatingClient;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.Transfer;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.TransferId;
import java.util.Optional;
import org.springframework.stereotype.Service;

/**
 * Transfers of payments that third parties initiated and customers authorised in open-banking-service (ADR-0026).
 * A payment becomes an ordinary transfer: the customer is the maker, and ownership, limits and maker-checker apply
 * exactly as through the customer API, because {@link CreateTransferService} makes it. The payment id is the
 * idempotency key, so the relaying service may ask again whenever the outcome of a call is unknown.
 */
@Service
public class InitiatePaymentService {

    private final CreateTransferService createTransferService;
    private final TransferReader transferReader;
    private final ActorContext actorContext;

    public InitiatePaymentService(CreateTransferService createTransferService, TransferReader transferReader,
                                  ActorContext actorContext) {
        this.createTransferService = createTransferService;
        this.transferReader = transferReader;
        this.actorContext = actorContext;
    }

    /**
     * The payment's transfer, created on the first call. A repeated call returns the transfer as it is now, before
     * any check runs again: the first transfer may itself have used up the daily limit.
     */
    public Transfer initiate(InitiatePaymentCommand command) {
        Optional<Transfer> existing = transferReader.findByIdempotencyKey(command.customerUser(),
                command.idempotencyKey());
        if (existing.isPresent()) {
            return requireSamePayment(existing.get(), command);
        }
        try {
            // The customer acted; the relaying service is recorded on the transfer itself.
            return actorContext.runFor(command.customerUser(),
                    () -> createTransferService.create(command.toTransferCommand()));
        } catch (IdempotencyKeyAlreadyUsedException concurrentCall) {
            Transfer created = transferReader.findById(concurrentCall.existingTransfer())
                    .orElseThrow(() -> concurrentCall);
            return requireSamePayment(created, command);
        }
    }

    /** A transfer that {@code caller} initiated; any other is not found, so callers cannot probe each other's. */
    public Transfer getPaymentTransfer(TransferId transferId, InitiatingClient caller) {
        return transferReader.findById(transferId)
                .filter(transfer -> transfer.order().initiatingClient().equals(Optional.of(caller)))
                .orElseThrow(() -> new TransferNotFoundException(transferId));
    }

    private static Transfer requireSamePayment(Transfer existing, InitiatePaymentCommand command) {
        if (!command.isPaymentOf(existing.order())) {
            throw new PaymentIdConflictException();
        }
        return existing;
    }
}
