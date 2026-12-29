package io.github.egeozdemirr.corebank.itgc.domain.operations;

import io.github.egeozdemirr.corebank.itgc.domain.control.ControlOutcome;
import io.github.egeozdemirr.corebank.itgc.domain.control.ControlResult.Concluded;
import io.github.egeozdemirr.corebank.itgc.domain.control.ControlResult.SourceUnavailable;
import io.github.egeozdemirr.corebank.itgc.domain.control.ControlRun;
import io.github.egeozdemirr.corebank.itgc.domain.control.Finding;
import io.github.egeozdemirr.corebank.itgc.domain.control.UnavailableTest;
import java.util.Objects;
import java.util.Set;

/**
 * What one run of ITGC-OPS-02 says about the hash chain of the audit trail and about its index by subject, each for
 * itself: the run has one outcome for both, which does not say which of them does not hold.
 */
public record AuditTrailState(ControlOutcome chain, ControlOutcome index) {

    /** Version 1 tested the chain only, and what was not tested is never clean. */
    private static final int INDEX_TESTED_SINCE = 2;
    private static final Set<String> CHAIN_TESTS = Set.of(AuditChainCheck.BROKEN);
    private static final Set<String> INDEX_TESTS = Set.of(AuditIndexCheck.INDEX_INCOMPLETE,
            AuditIndexCheck.INDEX_UNFOUNDED, AuditIndexCheck.MESSAGE_UNREADABLE);

    public AuditTrailState {
        Objects.requireNonNull(chain, "chain");
        Objects.requireNonNull(index, "index");
    }

    public static AuditTrailState of(ControlRun run) {
        return switch (run.result()) {
            case SourceUnavailable withoutSource -> new AuditTrailState(withoutSource.outcome(),
                    withoutSource.outcome());
            case Concluded concluded -> new AuditTrailState(outcomeOf(CHAIN_TESTS, concluded),
                    run.control().version() < INDEX_TESTED_SINCE
                            ? ControlOutcome.SOURCE_UNAVAILABLE : outcomeOf(INDEX_TESTS, concluded));
        };
    }

    private static ControlOutcome outcomeOf(Set<String> tests, Concluded concluded) {
        if (concluded.findings().stream().map(Finding::code).anyMatch(tests::contains)) {
            return ControlOutcome.NOT_EFFECTIVE;
        }
        return concluded.unavailableTests().stream().map(UnavailableTest::test).anyMatch(tests::contains)
                ? ControlOutcome.SOURCE_UNAVAILABLE : ControlOutcome.EFFECTIVE;
    }
}
