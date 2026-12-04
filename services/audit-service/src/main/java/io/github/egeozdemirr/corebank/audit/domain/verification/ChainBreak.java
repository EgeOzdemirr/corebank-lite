package io.github.egeozdemirr.corebank.audit.domain.verification;

import java.util.Objects;

/** The first place where the audit chain does not hold: a sequence number and the reason. */
public record ChainBreak(long sequenceNumber, BreakReason reason) {

    public ChainBreak {
        Objects.requireNonNull(reason, "reason");
    }
}
