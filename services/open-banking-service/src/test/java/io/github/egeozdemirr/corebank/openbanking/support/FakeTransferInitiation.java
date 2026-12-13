package io.github.egeozdemirr.corebank.openbanking.support;

import io.github.egeozdemirr.corebank.openbanking.application.TransferOutcome;
import io.github.egeozdemirr.corebank.openbanking.application.TransferServiceUnavailableException;
import io.github.egeozdemirr.corebank.openbanking.application.TransferState;
import io.github.egeozdemirr.corebank.openbanking.application.TransferStatus;
import io.github.egeozdemirr.corebank.openbanking.application.port.TransferInitiation;
import io.github.egeozdemirr.corebank.openbanking.domain.payment.FailureReason;
import io.github.egeozdemirr.corebank.openbanking.domain.payment.Payment;
import io.github.egeozdemirr.corebank.openbanking.domain.payment.PaymentId;
import io.github.egeozdemirr.corebank.openbanking.domain.payment.TransferId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * transfer-service as the test sets it up: by default it creates one transfer per payment id and answers a repeated
 * call with the same transfer, as the real one does; it can refuse, or lose its answers.
 */
public final class FakeTransferInitiation implements TransferInitiation {

    private final Map<PaymentId, TransferId> created = new HashMap<>();
    private final Map<TransferId, TransferState> states = new HashMap<>();
    private final List<Payment> requests = new ArrayList<>();
    private FailureReason refusal;
    private boolean unknownOutcome;
    private boolean createsBeforeLosingTheAnswer;

    @Override
    public TransferOutcome initiate(Payment payment) {
        requests.add(payment);
        if (unknownOutcome && !createsBeforeLosingTheAnswer) {
            throw unavailable();
        }
        if (refusal != null) {
            return new TransferOutcome.Refused(refusal);
        }
        TransferId transfer = created.computeIfAbsent(payment.id(), id -> {
            TransferId newTransfer = new TransferId(UUID.randomUUID());
            states.put(newTransfer, new TransferState(TransferStatus.POSTED, null));
            return newTransfer;
        });
        if (unknownOutcome) {
            throw unavailable();
        }
        return new TransferOutcome.Created(transfer);
    }

    @Override
    public Optional<TransferState> stateOf(TransferId transfer) {
        if (unknownOutcome) {
            throw unavailable();
        }
        return Optional.ofNullable(states.get(transfer));
    }

    public void refuseWith(String code) {
        refusal = new FailureReason(code);
    }

    /** Every answer is lost; nothing is created. */
    public void loseAnswers() {
        unknownOutcome = true;
        createsBeforeLosingTheAnswer = false;
    }

    /** The transfer is created, but the answer is lost on the way back. */
    public void createButLoseAnswers() {
        unknownOutcome = true;
        createsBeforeLosingTheAnswer = true;
    }

    public void answerAgain() {
        unknownOutcome = false;
    }

    public void setState(TransferId transfer, TransferState state) {
        states.put(transfer, state);
    }

    public Optional<TransferId> transferOf(PaymentId payment) {
        return Optional.ofNullable(created.get(payment));
    }

    public List<Payment> requests() {
        return List.copyOf(requests);
    }

    /** Back to answering and creating; the Spring test context keeps this fake between tests. */
    public void reset() {
        created.clear();
        states.clear();
        requests.clear();
        refusal = null;
        unknownOutcome = false;
        createsBeforeLosingTheAnswer = false;
    }

    private static TransferServiceUnavailableException unavailable() {
        return new TransferServiceUnavailableException(new IllegalStateException("transfer-service did not answer"));
    }
}
