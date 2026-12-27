package io.github.egeozdemirr.corebank.account.application;

import io.github.egeozdemirr.corebank.account.domain.viewing.ViewReason;
import java.util.Objects;

/**
 * Who looks at accounts, and why (ADR-0037). Whoever may see other people's accounts has to say why; a customer looks
 * at their own and needs no reason.
 *
 * @param reason null for everybody but account administrators
 */
public record AccountViewer(Requester requester, ViewReason reason) {

    public AccountViewer {
        Objects.requireNonNull(requester, "requester");
        if (requester.accountAdministrator() == (reason == null)) {
            throw new IllegalArgumentException("Account administrators give a reason, and nobody else does");
        }
    }

    /** What they are shown is recorded: it may be anybody's. */
    boolean isRecorded() {
        return requester.accountAdministrator();
    }
}
