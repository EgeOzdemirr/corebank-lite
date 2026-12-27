package io.github.egeozdemirr.corebank.transfer.application;

import io.github.egeozdemirr.corebank.transfer.domain.viewing.ViewReason;
import java.util.Objects;

/**
 * Who looks at transfers and reversals, and why (ADR-0037). Whoever may see other people's transfers has to say why; a
 * customer looks at the ones they made and needs no reason.
 *
 * @param reason null for everybody but reviewers
 */
public record Viewer(Requester requester, ViewReason reason) {

    public Viewer {
        Objects.requireNonNull(requester, "requester");
        if (requester.reviewer() == (reason == null)) {
            throw new IllegalArgumentException("Reviewers give a reason, and nobody else does");
        }
    }
}
