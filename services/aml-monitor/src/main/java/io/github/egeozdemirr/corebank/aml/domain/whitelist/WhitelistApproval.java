package io.github.egeozdemirr.corebank.aml.domain.whitelist;

import io.github.egeozdemirr.corebank.aml.domain.sanctions.ListEntryDigest;
import io.github.egeozdemirr.corebank.aml.domain.staff.StaffId;
import java.time.Instant;
import java.util.Objects;

/**
 * What detection knows of an approved whitelist entry (ADR-0031): who approved it, the listed entry's content the
 * decision was about, and from when until when it applies.
 */
public record WhitelistApproval(WhitelistEntryId entry, StaffId approvedBy, ListEntryDigest listedEntry,
                                Instant from, Instant until) {

    public WhitelistApproval {
        Objects.requireNonNull(entry, "entry");
        Objects.requireNonNull(approvedBy, "approvedBy");
        Objects.requireNonNull(listedEntry, "listedEntry");
        Objects.requireNonNull(from, "from");
        Objects.requireNonNull(until, "until");
        if (until.isBefore(from)) {
            throw new IllegalArgumentException("A whitelist entry cannot end before it applies");
        }
    }

    /** Judged by when the event occurred, so an event read late, or again, is judged the same. */
    boolean appliesAt(Instant occurredAt) {
        return !occurredAt.isBefore(from) && occurredAt.isBefore(until);
    }
}
