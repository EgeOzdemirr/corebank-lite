package io.github.egeozdemirr.corebank.openbanking.domain.consent;

import io.github.egeozdemirr.corebank.openbanking.domain.event.ConsentClosed;
import io.github.egeozdemirr.corebank.openbanking.domain.event.ConsentGranted;
import io.github.egeozdemirr.corebank.openbanking.domain.exception.ConsentNotValidException;
import io.github.egeozdemirr.corebank.openbanking.domain.exception.ConsentScopeMissingException;
import io.github.egeozdemirr.corebank.openbanking.domain.exception.ConsentStateTransitionException;
import io.github.egeozdemirr.corebank.openbanking.domain.exception.InvalidConsentException;
import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * A customer's consent that a third party may read or initiate payments from some of the customer's accounts until a
 * given instant (ADR-0026). The consent keeps identifiers only. Its state moves as {@link ConsentStatus} allows; every
 * change is dated with the instant the caller passes, so the rules can be tested without a clock.
 */
public final class Consent {

    private final ConsentId id;
    private final ConsentRequest request;
    private final Instant receivedAt;
    private final Instant authorisationDeadline;
    private final long version;
    private ConsentStatus status;
    private Instant statusChangedAt;

    private Consent(ConsentId id, ConsentRequest request, Instant receivedAt, Instant authorisationDeadline,
                    ConsentState state) {
        this.id = Objects.requireNonNull(id, "id");
        this.request = Objects.requireNonNull(request, "request");
        this.receivedAt = Objects.requireNonNull(receivedAt, "receivedAt");
        this.authorisationDeadline = Objects.requireNonNull(authorisationDeadline, "authorisationDeadline");
        this.status = state.status();
        this.statusChangedAt = state.changedAt();
        this.version = state.version();
    }

    /**
     * A new consent waiting for the customer's answer until the end of the authorisation window. Its validity must
     * outlast that window, so that an authorised consent is never born expired, and stay within the maximum validity.
     */
    public static Consent receive(ConsentId id, ConsentRequest request, ConsentRules rules, Instant now) {
        Instant authorisationDeadline = now.plus(rules.authorisationWindow());
        if (!request.validUntil().isAfter(authorisationDeadline)) {
            throw new InvalidConsentException("A consent must stay valid beyond its authorisation window of "
                    + rules.authorisationWindow());
        }
        if (request.validUntil().isAfter(now.plus(rules.maximumValidity()))) {
            throw new InvalidConsentException("A consent is valid for at most " + rules.maximumValidity().toDays()
                    + " days");
        }
        return new Consent(id, request, now, authorisationDeadline, new ConsentState(ConsentStatus.RECEIVED, now, 0));
    }

    /** A consent as it was stored; its rules were checked when it was received. */
    public static Consent restore(ConsentId id, ConsentRequest request, Instant receivedAt,
                                  Instant authorisationDeadline, ConsentState state) {
        return new Consent(id, request, receivedAt, authorisationDeadline, state);
    }

    /** The customer agrees, within the authorisation window. */
    public ConsentGranted authorise(Instant now) {
        if (status == ConsentStatus.RECEIVED && !now.isBefore(authorisationDeadline)) {
            throw new ConsentStateTransitionException(status, ConsentStatus.AUTHORISED,
                    "its authorisation window has passed");
        }
        moveTo(ConsentStatus.AUTHORISED, now);
        return new ConsentGranted(id, request.customerId(), request.tppClientId(), List.copyOf(request.scopes()),
                request.accounts().ids(), request.validUntil(), now);
    }

    /** The customer refuses a consent waiting for an answer. */
    public ConsentClosed reject(Instant now) {
        return close(ConsentStatus.REJECTED, now);
    }

    /** The customer withdraws an authorised consent before it expires. */
    public ConsentClosed revoke(Instant now) {
        return close(ConsentStatus.REVOKED, now);
    }

    /** Ends a consent whose time is up: a received one's authorisation window, an authorised one's validity. */
    public ConsentClosed expire(Instant now) {
        if (!isDueToExpire(now)) {
            throw new ConsentStateTransitionException(status, ConsentStatus.EXPIRED, "its time is not up");
        }
        return close(ConsentStatus.EXPIRED, now);
    }

    /** Whether this customer may see and answer the consent; anyone else is told it does not exist. */
    public boolean belongsTo(CustomerId customer) {
        return request.customerId().equals(customer);
    }

    /** Whether this third party asked for the consent; any other is told it does not exist. */
    public boolean wasRequestedBy(TppClientId tpp) {
        return request.tppClientId().equals(tpp);
    }

    /**
     * Account information may be read, and a payment initiated and authorised, only under an authorised consent that
     * includes the scope and whose validity has not ended at {@code now}; checked every time, not once (ADR-0026).
     */
    public void requireAccess(ConsentScope scope, Instant now) {
        if (!request.scopes().contains(scope)) {
            throw new ConsentScopeMissingException(id);
        }
        if (status != ConsentStatus.AUTHORISED || !now.isBefore(request.validUntil())) {
            throw new ConsentNotValidException(id);
        }
    }

    /** Whether the customer named this account in the consent. */
    public boolean covers(AccountId account) {
        return request.accounts().ids().contains(account);
    }

    public boolean isDueToExpire(Instant now) {
        return switch (status) {
            case RECEIVED -> !now.isBefore(authorisationDeadline);
            case AUTHORISED -> !now.isBefore(request.validUntil());
            case REJECTED, REVOKED, EXPIRED -> false;
        };
    }

    private ConsentClosed close(ConsentStatus finalStatus, Instant now) {
        ConsentStatus previous = status;
        moveTo(finalStatus, now);
        return new ConsentClosed(id, request.customerId(), request.tppClientId(), finalStatus, previous, now);
    }

    private void moveTo(ConsentStatus next, Instant now) {
        if (!status.canBecome(next)) {
            throw new ConsentStateTransitionException(status, next);
        }
        status = next;
        statusChangedAt = now;
    }

    public ConsentId id() {
        return id;
    }

    public ConsentRequest request() {
        return request;
    }

    public Instant receivedAt() {
        return receivedAt;
    }

    public Instant authorisationDeadline() {
        return authorisationDeadline;
    }

    public ConsentStatus status() {
        return status;
    }

    public Instant statusChangedAt() {
        return statusChangedAt;
    }

    /** The stored version this object was read at; the store refuses an update based on an older one. */
    public long version() {
        return version;
    }
}
