package io.github.egeozdemirr.corebank.itgc.domain.control;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.egeozdemirr.corebank.itgc.support.TestRuns;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ControlRunTest {

    /** The outcome is what the findings say; there is no other way to set it. */
    @Test
    void theOutcomeFollowsFromTheFindings() {
        assertThat(TestRuns.concluded(TestRuns.SOD, TestRuns.FINISHED_AT).outcome())
                .isEqualTo(ControlOutcome.EFFECTIVE);
        assertThat(TestRuns.concluded(TestRuns.SOD, TestRuns.FINISHED_AT, TestRuns.conflict(1)).outcome())
                .isEqualTo(ControlOutcome.NOT_EFFECTIVE);
        assertThat(TestRuns.withoutSource(TestRuns.SOD, TestRuns.FINISHED_AT).outcome())
                .isEqualTo(ControlOutcome.SOURCE_UNAVAILABLE);
    }

    /** A test without an answer never makes a clean control, and never hides what the others found. */
    @Test
    void aTestWithoutAnAnswer_isNeverClean() {
        ControlRun nothingFound = TestRuns.withoutLogins(TestRuns.SOD, TestRuns.FINISHED_AT);
        ControlRun found = TestRuns.withoutLogins(TestRuns.SOD, TestRuns.FINISHED_AT, TestRuns.conflict(1));

        assertThat(nothingFound.outcome()).isEqualTo(ControlOutcome.SOURCE_UNAVAILABLE);
        assertThat(nothingFound.result().unavailableReason()).hasValue(UnavailableReason.OBSERVED_TOO_SHORT);
        assertThat(found.outcome()).isEqualTo(ControlOutcome.NOT_EFFECTIVE);
        assertThat(found.result().unavailableReason()).isEmpty();
    }

    /** The record is not rewritten: a run that called nothing EFFECTIVE stays so, and says what that is worth. */
    @Test
    void whatAnOutcomeIsWorth_isSaidApart() {
        assertThat(TestRuns.concluded(TestRuns.SOD, TestRuns.FINISHED_AT).conclusion()).isEqualTo(Conclusion.VERDICT);
        assertThat(TestRuns.withoutSource(TestRuns.SOD, TestRuns.FINISHED_AT).conclusion())
                .isEqualTo(Conclusion.NO_ANSWER);
        assertThat(TestRuns.nothingToTest(TestRuns.SOD, TestRuns.FINISHED_AT)).satisfies(run -> {
            assertThat(run.outcome()).isEqualTo(ControlOutcome.SOURCE_UNAVAILABLE);
            assertThat(run.conclusion()).isEqualTo(Conclusion.NOTHING_TO_TEST);
        });
        assertThat(TestRuns.effectiveOnNothing(TestRuns.SOD, TestRuns.FINISHED_AT)).satisfies(run -> {
            assertThat(run.outcome()).isEqualTo(ControlOutcome.EFFECTIVE);
            assertThat(run.conclusion()).isEqualTo(Conclusion.VERDICT_ON_NOTHING);
        });
        assertThat(Conclusion.of(ControlOutcome.NOT_EFFECTIVE, null, 0)).as("a finding stands without a population")
                .isEqualTo(Conclusion.VERDICT);
    }

    /** An acceptance hides nothing: with nothing but accepted findings the control is still not effective. */
    @Test
    void anAcceptedFinding_isStillAFinding() {
        Finding accepted = TestRuns.conflict(1);
        List<AcceptedFinding> acceptances = List.of(new AcceptedFinding(accepted, TestRuns.ACCEPTANCE));
        Sample sample = new Sample(TestRuns.SEED, List.of());
        ControlResult.Concluded run = new ControlResult.Concluded(1, "sha", sample, List.of(accepted), acceptances,
                List.of(), List.of(), BeforePeriod.NOTHING);

        assertThat(run.outcome()).isEqualTo(ControlOutcome.NOT_EFFECTIVE);
        assertThat(run.acceptanceOf(accepted)).hasValue(TestRuns.ACCEPTANCE);
        assertThat(run.acceptanceOf(TestRuns.conflict(2))).isEmpty();
        List<Finding> nothingFound = List.of();
        assertThatThrownBy(() -> new ControlResult.Concluded(1, "sha", sample, nothingFound, acceptances, List.of(),
                List.of(), BeforePeriod.NOTHING)).isInstanceOf(IllegalArgumentException.class);
    }

    /** What happened before the period is on record and no part of the verdict; a missing answer still is. */
    @Test
    void aFindingFromBeforeThePeriod_leavesTheOutcomeAlone() {
        ControlRun run = TestRuns.cleanSinceThePeriod(TestRuns.SOD, TestRuns.FINISHED_AT, TestRuns.conflict(1),
                TestRuns.conflict(2));

        assertThat(run.outcome()).isEqualTo(ControlOutcome.EFFECTIVE);
        assertThat(run.result()).isInstanceOfSatisfying(ControlResult.Concluded.class, concluded -> {
            assertThat(concluded.findings()).isEmpty();
            assertThat(concluded.beforePeriod().findings()).hasSize(2);
            assertThat(concluded.beforePeriod().acceptanceOf(TestRuns.conflict(1))).hasValue(TestRuns.ACCEPTANCE);
            assertThat(concluded.beforePeriod().acceptanceOf(TestRuns.conflict(2))).isEmpty();
        });
    }

    @Test
    void aRunDoesNotEndBeforeItStarts() {
        ControlRun run = TestRuns.withoutSource(TestRuns.SOD, TestRuns.FINISHED_AT);
        UUID id = UUID.randomUUID();

        assertThatThrownBy(() -> new ControlRun(id, run.control(), run.period(), run.finishedAt(), run.startedAt(),
                run.result())).isInstanceOf(IllegalArgumentException.class);
    }
}
