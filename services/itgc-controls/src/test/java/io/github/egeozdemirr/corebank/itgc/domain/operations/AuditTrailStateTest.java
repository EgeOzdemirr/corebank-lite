package io.github.egeozdemirr.corebank.itgc.domain.operations;

import static io.github.egeozdemirr.corebank.itgc.domain.control.ControlOutcome.EFFECTIVE;
import static io.github.egeozdemirr.corebank.itgc.domain.control.ControlOutcome.NOT_EFFECTIVE;
import static io.github.egeozdemirr.corebank.itgc.domain.control.ControlOutcome.SOURCE_UNAVAILABLE;
import static org.assertj.core.api.Assertions.assertThat;

import io.github.egeozdemirr.corebank.itgc.domain.control.BeforePeriod;
import io.github.egeozdemirr.corebank.itgc.domain.control.ControlDefinition;
import io.github.egeozdemirr.corebank.itgc.domain.control.ControlId;
import io.github.egeozdemirr.corebank.itgc.domain.control.ControlOutcome;
import io.github.egeozdemirr.corebank.itgc.domain.control.ControlResult;
import io.github.egeozdemirr.corebank.itgc.domain.control.ControlRun;
import io.github.egeozdemirr.corebank.itgc.domain.control.Finding;
import io.github.egeozdemirr.corebank.itgc.domain.control.Sample;
import io.github.egeozdemirr.corebank.itgc.domain.control.UnavailableReason;
import io.github.egeozdemirr.corebank.itgc.domain.control.UnavailableTest;
import io.github.egeozdemirr.corebank.itgc.support.TestRuns;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class AuditTrailStateTest {

    private static final int CURRENT_VERSION = 2;

    @Test
    void aRunWithoutFindings_clearsBoth() {
        assertState(run(CURRENT_VERSION, List.of(), List.of()), EFFECTIVE, EFFECTIVE);
    }

    @ParameterizedTest
    @ValueSource(strings = {AuditIndexCheck.INDEX_INCOMPLETE, AuditIndexCheck.INDEX_UNFOUNDED,
        AuditIndexCheck.MESSAGE_UNREADABLE})
    void whatIsWrongWithTheIndex_saysNothingAgainstTheChain(String code) {
        assertState(run(CURRENT_VERSION, List.of(new Finding(code, AuditIndexCheck.INDEX, "3 records")), List.of()),
                EFFECTIVE, NOT_EFFECTIVE);
    }

    /** The index is not checked against a chain that does not hold. */
    @Test
    void aBrokenChain_leavesTheIndexWithoutAnAnswer() {
        assertState(run(CURRENT_VERSION,
                List.of(new Finding(AuditChainCheck.BROKEN, AuditChainCheck.CHAIN, "HASH_MISMATCH at record 7")),
                AuditIndexCheck.unanswered(UnavailableReason.NOT_RECORDED)), NOT_EFFECTIVE, SOURCE_UNAVAILABLE);
    }

    @Test
    void anIndexThatDidNotAnswer_isNeverClean() {
        assertState(run(CURRENT_VERSION, List.of(), AuditIndexCheck.unanswered(UnavailableReason.NO_ANSWER)),
                EFFECTIVE, SOURCE_UNAVAILABLE);
    }

    @Test
    void theFirstVersion_didNotTestTheIndex() {
        assertState(run(1, List.of(), List.of()), EFFECTIVE, SOURCE_UNAVAILABLE);
    }

    @Test
    void withoutItsSource_theRunSaysNothingAboutEither() {
        assertState(run(CURRENT_VERSION, new ControlResult.SourceUnavailable(UnavailableReason.NO_ANSWER)),
                SOURCE_UNAVAILABLE, SOURCE_UNAVAILABLE);
    }

    private static void assertState(ControlRun run, ControlOutcome chain, ControlOutcome index) {
        assertThat(AuditTrailState.of(run)).isEqualTo(new AuditTrailState(chain, index));
    }

    private static ControlRun run(int version, List<Finding> findings, List<UnavailableTest> unavailable) {
        return run(version, new ControlResult.Concluded(1, "0".repeat(64), new Sample(TestRuns.SEED, List.of()),
                findings, List.of(), unavailable, List.of(), BeforePeriod.NOTHING));
    }

    private static ControlRun run(int version, ControlResult result) {
        return new ControlRun(UUID.randomUUID(),
                new ControlDefinition(new ControlId("ITGC-OPS-02"), version, "a definition for tests"),
                Optional.of(TestRuns.PERIOD), TestRuns.FINISHED_AT, TestRuns.FINISHED_AT, result);
    }
}
