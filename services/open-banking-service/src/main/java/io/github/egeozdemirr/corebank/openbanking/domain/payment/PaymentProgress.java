package io.github.egeozdemirr.corebank.openbanking.domain.payment;

import java.util.Objects;
import java.util.Optional;

/**
 * What a payment collected on its way, each part empty until its step: the payee until the payment is final, the
 * login that authorised it, the transfer transfer-service created, and the code transfer-service refused with.
 * Immutable: each step returns a new progress.
 */
public final class PaymentProgress {

    private final Creditor creditor;
    private final CustomerUserId authorisedBy;
    private final TransferId transferId;
    private final FailureReason failureReason;

    /** Progress as it was stored; each argument {@code null} until its step. */
    public PaymentProgress(Creditor creditor, CustomerUserId authorisedBy, TransferId transferId,
                           FailureReason failureReason) {
        this.creditor = creditor;
        this.authorisedBy = authorisedBy;
        this.transferId = transferId;
        this.failureReason = failureReason;
    }

    public static PaymentProgress received(Creditor creditor) {
        return new PaymentProgress(Objects.requireNonNull(creditor, "creditor"), null, null, null);
    }

    PaymentProgress authorisedBy(CustomerUserId user) {
        return new PaymentProgress(creditor, Objects.requireNonNull(user, "user"), transferId, failureReason);
    }

    /** The transfer exists; it keeps the payee, so the payment no longer does. */
    PaymentProgress completedWith(TransferId transfer) {
        return new PaymentProgress(null, authorisedBy, Objects.requireNonNull(transfer, "transfer"), failureReason);
    }

    /** Final without a transfer; {@code reason} is transfer-service's code for a failure, null otherwise. */
    PaymentProgress closed(FailureReason reason) {
        return new PaymentProgress(null, authorisedBy, transferId, reason);
    }

    /** Empty once the payment is final. */
    public Optional<Creditor> creditor() {
        return Optional.ofNullable(creditor);
    }

    public Optional<CustomerUserId> authorisedBy() {
        return Optional.ofNullable(authorisedBy);
    }

    public Optional<TransferId> transferId() {
        return Optional.ofNullable(transferId);
    }

    public Optional<FailureReason> failureReason() {
        return Optional.ofNullable(failureReason);
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof PaymentProgress progress && Objects.equals(creditor, progress.creditor)
                && Objects.equals(authorisedBy, progress.authorisedBy)
                && Objects.equals(transferId, progress.transferId)
                && Objects.equals(failureReason, progress.failureReason);
    }

    @Override
    public int hashCode() {
        return Objects.hash(creditor, authorisedBy, transferId, failureReason);
    }

    /** The payee is personal data, and its parts hide themselves: only which steps are done is shown. */
    @Override
    public String toString() {
        return "PaymentProgress[payeeKept=" + (creditor != null) + ", authorised=" + (authorisedBy != null)
                + ", transfer=" + transferId + ", failure=" + failureReason + "]";
    }
}
