package io.github.egeozdemirr.corebank.aml.domain.whitelist;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;

/**
 * The limits every whitelist entry keeps to (ADR-0031), from the configuration: the longest validity an analyst may
 * ask for, and how long an entry's note is kept once the entry has ended.
 */
public record WhitelistRules(WhitelistValidity maximumValidity, Duration noteRetention) {

    public WhitelistRules {
        Objects.requireNonNull(maximumValidity, "maximumValidity");
        Objects.requireNonNull(noteRetention, "noteRetention");
        if (!noteRetention.isPositive()) {
            throw new IllegalArgumentException("A note is kept for some time after its entry has ended");
        }
    }

    public void requireAllowed(WhitelistValidity validity) {
        if (validity.days() > maximumValidity.days()) {
            throw new InvalidWhitelistProposalException("WHITELIST_VALIDITY_TOO_LONG",
                    "A whitelist entry applies for at most " + maximumValidity.days() + " days");
        }
    }

    /** The notes of entries that ended at this time or before are due to be erased. */
    public Instant notesDueForEntriesEndedBy(Instant now) {
        return now.minus(noteRetention);
    }
}
