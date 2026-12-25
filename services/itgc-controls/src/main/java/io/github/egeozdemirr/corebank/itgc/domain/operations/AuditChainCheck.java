package io.github.egeozdemirr.corebank.itgc.domain.operations;

import io.github.egeozdemirr.corebank.itgc.domain.control.ExaminedItem;
import io.github.egeozdemirr.corebank.itgc.domain.control.Examination;
import io.github.egeozdemirr.corebank.itgc.domain.control.Finding;
import io.github.egeozdemirr.corebank.itgc.domain.control.Population;
import io.github.egeozdemirr.corebank.itgc.domain.control.SourceUnavailableException;
import io.github.egeozdemirr.corebank.itgc.domain.control.Subject;
import io.github.egeozdemirr.corebank.itgc.domain.control.UnavailableReason;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * What walking the whole hash chain of the audit trail found (ADR-0011): how many records hold, and where it breaks.
 */
public record AuditChainCheck(long verifiedRecords, Optional<Break> firstBreak) {

    static final String BROKEN = "AUDIT_CHAIN_BROKEN";
    static final Subject CHAIN = new Subject("audit-chain", "hash chain of the audit trail");

    public AuditChainCheck {
        Objects.requireNonNull(firstBreak, "firstBreak");
    }

    /**
     * The trail holds this very control's earlier results, so one without any record was emptied, or never written.
     * Nothing in it is wrong, which is no proof of anything.
     */
    public Examination examine() {
        if (verifiedRecords == 0 && firstBreak.isEmpty()) {
            throw new SourceUnavailableException(UnavailableReason.NOT_RECORDED);
        }
        return new Examination(new Population(List.of(new ExaminedItem(CHAIN, Map.of(
                "verifiedRecords", Long.toString(verifiedRecords),
                "firstBreak", firstBreak.map(Break::toString).orElse("none"))))),
                firstBreak.map(found -> new Finding(BROKEN, CHAIN, found.toString())).stream().toList());
    }

    /** The first record that does not hold. */
    public record Break(long sequenceNumber, String reason) {

        public Break {
            Objects.requireNonNull(reason, "reason");
        }

        @Override
        public String toString() {
            return reason + " at record " + sequenceNumber;
        }
    }
}
