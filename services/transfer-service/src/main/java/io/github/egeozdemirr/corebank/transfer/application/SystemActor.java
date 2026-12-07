package io.github.egeozdemirr.corebank.transfer.application;

import io.github.egeozdemirr.corebank.transfer.domain.user.UserId;

/**
 * The system as the actor of an event, when no user's request caused it. Published as the envelope's
 * {@code actorUserId}; the reserved prefix keeps it apart from every user id (ADR-0008). A system actor is never a
 * checker: {@code checkerUserId} stays null for what it does.
 */
public enum SystemActor {

    /** Closes transfers whose approval was not given within the business day of the request. */
    APPROVAL_EXPIRY("approval-expiry"),

    /** Repeats transfer and reversal postings whose outcome was unknown, under the same posting id. */
    POSTING_RECOVERY("posting-recovery");

    private final String principal;

    SystemActor(String name) {
        this.principal = UserId.SYSTEM_PREFIX + name;
    }

    /** The value written to {@code actorUserId}, for example {@code system:approval-expiry}. */
    public String principal() {
        return principal;
    }
}
