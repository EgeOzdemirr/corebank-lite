package io.github.egeozdemirr.corebank.audit.domain.subject;

import java.util.OptionalLong;
import java.util.Set;

/**
 * How often something does not hold, and the first audit record it does not hold for.
 *
 * @param firstRecord a sequence number; empty if the count is 0
 */
public record Deviation(long count, OptionalLong firstRecord) {

    public static final Deviation NONE = new Deviation(0, OptionalLong.empty());

    /** One more for each of these entries, which are in the order of the chain. */
    Deviation andAtEach(Set<IndexEntry> entries) {
        Deviation sum = this;
        for (IndexEntry entry : entries) {
            sum = sum.andAt(entry.sequenceNumber());
        }
        return sum;
    }

    /** One more; records are looked at in the order of the chain, so the first one stays. */
    Deviation andAt(long sequenceNumber) {
        return new Deviation(count + 1, firstRecord.isPresent() ? firstRecord : OptionalLong.of(sequenceNumber));
    }
}
