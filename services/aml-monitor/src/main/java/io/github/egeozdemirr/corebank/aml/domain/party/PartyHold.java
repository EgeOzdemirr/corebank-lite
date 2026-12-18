package io.github.egeozdemirr.corebank.aml.domain.party;

import java.time.Duration;
import java.util.Objects;

/**
 * How long the parties of every transfer are held, encrypted, so that those of the transfers an alert names can be
 * kept (ADR-0030). An alert can name a transfer as long as detection remembers it, and detection can run behind by up
 * to the late-arrival allowance; the parties are copied by a job that runs once per interval. A hold that does not
 * outlast all three would drop the parties of some alerts without anyone noticing, so it is refused at startup.
 *
 * @param hold                  how long after it was recorded a transfer's parties are released
 * @param lateArrivalAllowance  how far detection may run behind the holding consumer, such as an opening that arrives
 *                              late (ADR-0028)
 */
public record PartyHold(Duration hold, Duration lateArrivalAllowance) {

    public PartyHold {
        Objects.requireNonNull(hold, "hold");
        Objects.requireNonNull(lateArrivalAllowance, "lateArrivalAllowance");
        if (hold.isNegative() || hold.isZero()) {
            throw new IllegalArgumentException("the hold must be positive");
        }
        if (lateArrivalAllowance.isNegative()) {
            throw new IllegalArgumentException("the late-arrival allowance must not be negative");
        }
    }

    /**
     * Refuses a hold that is not longer than detection's memory, the allowance and the copying job's interval together.
     *
     * @param detectionMemory how long detection remembers a transfer: the longest window of the rules in force
     * @param copyInterval    how often the job copies the parties of alerted transfers
     */
    public void requireLongerThan(Duration detectionMemory, Duration copyInterval) {
        Duration needed = detectionMemory.plus(lateArrivalAllowance).plus(copyInterval);
        if (hold.compareTo(needed) <= 0) {
            throw new PartyHoldTooShortException(hold, needed);
        }
    }
}
