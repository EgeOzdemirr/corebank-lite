package io.github.egeozdemirr.corebank.audit.domain.verification;

import io.github.egeozdemirr.corebank.audit.domain.trail.AuditRecord;
import io.github.egeozdemirr.corebank.audit.domain.trail.ChainHead;

/**
 * Walks the audit chain record by record, in sequence order, and stops at the first record that does not hold
 * (ADR-0011). Records are fed one page at a time, so the chain never has to fit in memory.
 *
 * <p>Each record must follow the last confirmed one without a gap, point to its hash, and still match its own hash.
 * At the end, the last confirmed record must be the stored chain head: otherwise records were cut from the end, which
 * the links alone cannot show.
 */
public final class ChainVerifier {

    private ChainHead confirmed = ChainHead.GENESIS;
    private ChainBreak firstBreak;

    /** Checks the next record; returns whether the walk may go on. */
    public boolean accept(AuditRecord record) {
        if (firstBreak != null) {
            return false;
        }
        firstBreak = check(record);
        if (firstBreak == null) {
            confirmed = record.asHead();
        }
        return firstBreak == null;
    }

    /** The verdict once every record was fed (or the walk stopped), compared against the stored chain head. */
    public ChainVerification finish(ChainHead storedHead) {
        if (firstBreak != null) {
            return ChainVerification.broken(confirmed.sequenceNumber(), firstBreak);
        }
        if (!confirmed.equals(storedHead)) {
            long firstUnconfirmed = Math.min(confirmed.sequenceNumber(), storedHead.sequenceNumber()) + 1;
            return ChainVerification.broken(confirmed.sequenceNumber(),
                    new ChainBreak(firstUnconfirmed, BreakReason.HEAD_MISMATCH));
        }
        return ChainVerification.valid(confirmed.sequenceNumber());
    }

    private ChainBreak check(AuditRecord record) {
        if (record.sequenceNumber() != confirmed.nextSequenceNumber()) {
            return new ChainBreak(confirmed.nextSequenceNumber(), BreakReason.SEQUENCE_GAP);
        }
        BreakReason linkBreak = linkBreak(record);
        return linkBreak == null ? null : new ChainBreak(record.sequenceNumber(), linkBreak);
    }

    private BreakReason linkBreak(AuditRecord record) {
        if (!record.previousHash().equals(confirmed.hash())) {
            return BreakReason.PREVIOUS_HASH_MISMATCH;
        }
        return record.hashMatchesContent() ? null : BreakReason.RECORD_HASH_MISMATCH;
    }
}
