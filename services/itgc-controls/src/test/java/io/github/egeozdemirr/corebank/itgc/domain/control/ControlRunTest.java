package io.github.egeozdemirr.corebank.itgc.domain.control;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.egeozdemirr.corebank.itgc.support.TestRuns;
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

    @Test
    void aRunDoesNotEndBeforeItStarts() {
        ControlRun run = TestRuns.withoutSource(TestRuns.SOD, TestRuns.FINISHED_AT);
        UUID id = UUID.randomUUID();

        assertThatThrownBy(() -> new ControlRun(id, run.control(), run.finishedAt(), run.startedAt(), run.result()))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
