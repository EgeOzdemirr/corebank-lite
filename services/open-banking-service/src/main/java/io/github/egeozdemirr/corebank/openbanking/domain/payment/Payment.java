package io.github.egeozdemirr.corebank.openbanking.domain.payment;

import io.github.egeozdemirr.corebank.openbanking.domain.consent.CustomerId;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.TppClientId;
import io.github.egeozdemirr.corebank.openbanking.domain.event.PaymentClosed;
import io.github.egeozdemirr.corebank.openbanking.domain.event.PaymentInitiated;
import io.github.egeozdemirr.corebank.openbanking.domain.exception.PaymentStateTransitionException;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;

/**
 * A single payment a third party initiated under a consent, waiting for its customer's own authorisation, which binds
 * the amount and the payee (ADR-0026). Its state moves as {@link PaymentStatus} allows; every change is dated with the
 * instant the caller passes. The payee is personal data the customer must see before answering and transfer-service
 * may be asked for again while the outcome is unknown; once the payment is final it is erased, since the transfer
 * keeps it.
 */
public final class Payment {

    private final PaymentId id;
    private final PaymentRequest request;
    private final Instant receivedAt;
    private final Instant authorisationDeadline;
    private final long version;
    private PaymentStatus status;
    private Instant statusChangedAt;
    private PaymentProgress progress;

    private Payment(PaymentId id, PaymentRequest request, Instant receivedAt, Instant authorisationDeadline,
                    PaymentState state, PaymentProgress progress) {
        this.id = Objects.requireNonNull(id, "id");
        this.request = Objects.requireNonNull(request, "request");
        this.receivedAt = Objects.requireNonNull(receivedAt, "receivedAt");
        this.authorisationDeadline = Objects.requireNonNull(authorisationDeadline, "authorisationDeadline");
        this.status = state.status();
        this.statusChangedAt = state.changedAt();
        this.version = state.version();
        this.progress = Objects.requireNonNull(progress, "progress");
    }

    /** A new payment waiting for the customer's answer until the end of the authorisation window. */
    public static Payment receive(PaymentId id, PaymentRequest request, Creditor creditor,
                                  Duration authorisationWindow, Instant now) {
        return new Payment(id, request, now, now.plus(authorisationWindow),
                new PaymentState(PaymentStatus.RECEIVED, now, 0), PaymentProgress.received(creditor));
    }

    /** A payment as it was stored. */
    public static Payment restore(PaymentId id, PaymentRequest request, Instant receivedAt,
                                  Instant authorisationDeadline, PaymentState state, PaymentProgress progress) {
        return new Payment(id, request, receivedAt, authorisationDeadline, state, progress);
    }

    /**
     * The customer authorised it within the authorisation window: transfer-service is about to be asked for the
     * transfer, as {@code user}, which becomes the transfer's maker.
     */
    public void startAuthorisation(CustomerUserId user, Instant now) {
        requireAwaitingAnswer(now);
        advance(PaymentStatus.AUTHORISING, progress.authorisedBy(user), now);
    }

    /** The customer may still answer: the payment is RECEIVED and its authorisation window is open at {@code now}. */
    public void requireAwaitingAnswer(Instant now) {
        if (status != PaymentStatus.RECEIVED) {
            throw new PaymentStateTransitionException(status, PaymentStatus.AUTHORISING);
        }
        if (!now.isBefore(authorisationDeadline)) {
            throw new PaymentStateTransitionException(status, PaymentStatus.AUTHORISING,
                    "its authorisation window has passed");
        }
    }

    /** transfer-service created the transfer; the payment is done, and the payee is erased. */
    public PaymentInitiated complete(TransferId transfer, Instant now) {
        advance(PaymentStatus.AUTHORISED, progress.completedWith(transfer), now);
        return new PaymentInitiated(id, request, transfer, now);
    }

    /** transfer-service refused the transfer for {@code reason}; nothing moved. */
    public PaymentClosed fail(FailureReason reason, Instant now) {
        return close(PaymentStatus.FAILED, Objects.requireNonNull(reason, "reason"), now);
    }

    /** The customer refused it. */
    public PaymentClosed reject(Instant now) {
        return close(PaymentStatus.REJECTED, null, now);
    }

    /** Nobody answered within the authorisation window. */
    public PaymentClosed expire(Instant now) {
        if (!isDueToExpire(now)) {
            throw new PaymentStateTransitionException(status, PaymentStatus.EXPIRED, "its time is not up");
        }
        return close(PaymentStatus.EXPIRED, null, now);
    }

    public boolean isDueToExpire(Instant now) {
        return status == PaymentStatus.RECEIVED && !now.isBefore(authorisationDeadline);
    }

    /** Whether this customer may see and answer it; anyone else is told it does not exist. */
    public boolean belongsTo(CustomerId customer) {
        return request.customerId().equals(customer);
    }

    /** Whether this third party initiated it; any other is told it does not exist. */
    public boolean wasRequestedBy(TppClientId tpp) {
        return request.tppClientId().equals(tpp);
    }

    /**
     * Whether a repeated request under the same key asks for the same payment. The payee is compared while it is kept;
     * once erased, a repetition is still answered with this payment, which never moves money a second time.
     */
    public boolean isRequestFor(PaymentRequest other, Creditor otherCreditor) {
        return request.equals(other) && progress.creditor().map(otherCreditor::equals).orElse(true);
    }

    /** {@code reason} is transfer-service's code for a failure, null otherwise. */
    private PaymentClosed close(PaymentStatus finalStatus, FailureReason reason, Instant now) {
        PaymentStatus previous = status;
        advance(finalStatus, progress.closed(reason), now);
        return new PaymentClosed(id, request, finalStatus, reason, previous, now);
    }

    private void advance(PaymentStatus next, PaymentProgress nextProgress, Instant now) {
        if (!status.canBecome(next)) {
            throw new PaymentStateTransitionException(status, next);
        }
        status = next;
        statusChangedAt = now;
        progress = nextProgress;
    }

    public PaymentId id() {
        return id;
    }

    public PaymentRequest request() {
        return request;
    }

    public Instant receivedAt() {
        return receivedAt;
    }

    public Instant authorisationDeadline() {
        return authorisationDeadline;
    }

    public PaymentStatus status() {
        return status;
    }

    public Instant statusChangedAt() {
        return statusChangedAt;
    }

    /** The stored version this object was read at; the store refuses an update based on an older one. */
    public long version() {
        return version;
    }

    /** The payee (empty once final), the authorising login, the transfer or the refusal. */
    public PaymentProgress progress() {
        return progress;
    }
}
