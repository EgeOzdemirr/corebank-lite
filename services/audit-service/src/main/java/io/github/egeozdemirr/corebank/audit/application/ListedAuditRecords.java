package io.github.egeozdemirr.corebank.audit.application;

import io.github.egeozdemirr.corebank.audit.domain.trail.AuditRecord;
import java.util.Objects;
import java.util.OptionalLong;

/**
 * A page of audit records as stored.
 *
 * @param upTo             the highest sequence number of the list the page was cut from
 * @param unindexedRecords for a search by subject, how many records up to there it may have missed, because what they
 *                         are about is not, or not all, known; empty for any other list
 */
public record ListedAuditRecords(PageResult<AuditRecord> page, long upTo, OptionalLong unindexedRecords) {

    public ListedAuditRecords {
        Objects.requireNonNull(page, "page");
        Objects.requireNonNull(unindexedRecords, "unindexedRecords");
    }
}
