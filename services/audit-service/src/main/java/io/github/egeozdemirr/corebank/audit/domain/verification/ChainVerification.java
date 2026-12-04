package io.github.egeozdemirr.corebank.audit.domain.verification;

import java.util.Objects;
import java.util.Optional;

/** Result of walking the audit chain: how many records were confirmed and, if the chain is broken, where. */
public final class ChainVerification {

    private final long verifiedRecords;
    private final ChainBreak firstBreak;

    private ChainVerification(long verifiedRecords, ChainBreak firstBreak) {
        if (verifiedRecords < 0) {
            throw new IllegalArgumentException("The number of verified records cannot be negative");
        }
        this.verifiedRecords = verifiedRecords;
        this.firstBreak = firstBreak;
    }

    public static ChainVerification valid(long verifiedRecords) {
        return new ChainVerification(verifiedRecords, null);
    }

    public static ChainVerification broken(long verifiedRecords, ChainBreak firstBreak) {
        return new ChainVerification(verifiedRecords, Objects.requireNonNull(firstBreak, "firstBreak"));
    }

    public boolean isValid() {
        return firstBreak == null;
    }

    /** Records confirmed from the start of the chain, up to the first break. */
    public long verifiedRecords() {
        return verifiedRecords;
    }

    public Optional<ChainBreak> firstBreak() {
        return Optional.ofNullable(firstBreak);
    }

    @Override
    public String toString() {
        return isValid() ? "VALID (" + verifiedRecords + " records)"
                : "BROKEN at " + firstBreak.sequenceNumber() + ": " + firstBreak.reason();
    }
}
