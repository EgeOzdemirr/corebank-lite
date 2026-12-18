package io.github.egeozdemirr.corebank.aml.domain.party;

import java.io.Serial;
import java.time.Duration;

/** The configured hold would release the parties of transfers an alert can still name (ADR-0030). */
public final class PartyHoldTooShortException extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    public PartyHoldTooShortException(Duration hold, Duration needed) {
        super("The parties' hold of " + hold + " must be longer than " + needed
                + ": the longest rule window, the late-arrival allowance and the copying job's interval together");
    }
}
