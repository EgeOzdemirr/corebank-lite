package io.github.egeozdemirr.corebank.transfer.infrastructure.monitoring;

import io.github.egeozdemirr.corebank.transfer.application.ReviewReason;
import java.time.Instant;
import java.util.Optional;

/** Work only a person can finish, as the database holds it right now. */
interface ManualWorkStatistics {

    /** How many transfers or reversals wait on the given review queue for the given reason. */
    long reviewQueueSize(ReviewQueue queue, ReviewReason reason);

    /** When the oldest reversal still waiting for a checker was requested; empty when none waits. */
    Optional<Instant> oldestReversalAwaitingApprovalRequestedAt();
}
