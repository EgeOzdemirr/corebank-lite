package io.github.egeozdemirr.corebank.transfer.application;

import io.github.egeozdemirr.corebank.transfer.domain.reversal.ReversalRejection;
import java.time.Instant;
import java.util.Objects;

/**
 * What a reversal posting attempt in account-service led to, classified by the rule of ADR-0004 and ADR-0009. Only
 * {@link Refused} may reject an approved reversal; the other non-posted outcomes leave it APPROVED.
 */
public sealed interface ReversalPostingOutcome {

    /** Posted now or by an earlier attempt with the same reversal id; {@code postedAt} is account-service's time. */
    record Posted(Instant postedAt) implements ReversalPostingOutcome {

        public Posted {
            Objects.requireNonNull(postedAt, "postedAt");
        }
    }

    /** A definite refusal, for example INSUFFICIENT_FUNDS: no money moved and none will under this reversal id. */
    record Refused(ReversalRejection reason) implements ReversalPostingOutcome {

        public Refused {
            Objects.requireNonNull(reason, "reason");
        }
    }

    /** No answer, an internal error or retries out of time: the reversal posting may or may not exist. */
    record Unknown(String cause) implements ReversalPostingOutcome {

        public Unknown {
            Objects.requireNonNull(cause, "cause");
        }
    }

    /** The reversal id is taken by a different posting: a bug, never retried, flagged for review. */
    record IdConflict() implements ReversalPostingOutcome {
    }

    /**
     * The transfer's posting was already reversed under another id. With one active reversal per transfer this points
     * to a bug or a reversal made outside transfer-service: never retried, flagged for review, and the transfer is not
     * marked REVERSED until a human has checked the ledger.
     */
    record AlreadyReversed() implements ReversalPostingOutcome {
    }
}
