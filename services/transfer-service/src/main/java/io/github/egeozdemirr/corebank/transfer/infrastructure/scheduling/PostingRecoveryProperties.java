package io.github.egeozdemirr.corebank.transfer.infrastructure.scheduling;

import java.time.Duration;
import java.util.Objects;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * The posting recovery job (ADR-0005, ADR-0008). Its schedule and lock duration are read by the annotations of
 * {@link PostingRecoveryJob} from the same keys.
 *
 * @param grace             a transfer is retried only this long after its approval; must exceed the posting budget
 * @param batchSize         transfers tried per run
 * @param maxAttempts       recovery attempts before the transfer goes to the review queue
 * @param initialBackoff    wait after the first unknown recovery outcome
 * @param backoffMultiplier factor applied to the wait after every further attempt
 * @param maxBackoff        longest wait between two attempts
 * @param lockAtMostFor     how long a crashed instance holds the job; must exceed a full batch of posting budgets
 */
@ConfigurationProperties("corebank.transfer.jobs.posting-recovery")
public record PostingRecoveryProperties(Duration grace, int batchSize, int maxAttempts, Duration initialBackoff,
                                        int backoffMultiplier, Duration maxBackoff, Duration lockAtMostFor) {

    public PostingRecoveryProperties {
        Objects.requireNonNull(grace, "grace");
        Objects.requireNonNull(initialBackoff, "initialBackoff");
        Objects.requireNonNull(maxBackoff, "maxBackoff");
        Objects.requireNonNull(lockAtMostFor, "lockAtMostFor");
    }
}
