package io.github.egeozdemirr.corebank.itgc.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

import io.github.egeozdemirr.corebank.itgc.domain.control.Conclusion;
import io.github.egeozdemirr.corebank.itgc.domain.control.ControlDefinition;
import io.github.egeozdemirr.corebank.itgc.domain.control.ControlId;
import io.github.egeozdemirr.corebank.itgc.domain.control.Examination;
import io.github.egeozdemirr.corebank.itgc.domain.control.RunSpan;
import io.github.egeozdemirr.corebank.itgc.support.TestRuns;
import java.time.Clock;
import java.time.Duration;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.Test;

class ControlOverviewServiceTest {

    private static final Duration INTERVAL = Duration.ofHours(6);
    private static final ControlId NEVER_RAN = new ControlId("ITGC-ZZ-01");

    /** A control that has never run is listed as well: leaving it out would hide that it does not run. */
    @Test
    void everyControlIsListed_alsoOneThatNeverRan() {
        ControlRuns runs = mock(ControlRuns.class);
        given(runs.latest(any(), anyInt())).willReturn(List.of());
        RunSpan run = new RunSpan(TestRuns.FINISHED_AT.minusSeconds(3), TestRuns.FINISHED_AT,
                Conclusion.VERDICT);
        ControlOverviewService service = new ControlOverviewService(List.of(control(NEVER_RAN), control(TestRuns.SOD)),
                runs, control -> control.equals(TestRuns.SOD) ? List.of(run) : List.of(), TestRuns.PERIOD,
                new RunSchedule(INTERVAL), Clock.fixed(TestRuns.FINISHED_AT.plus(INTERVAL), ZoneOffset.UTC));

        ControlOverview overview = service.overview();

        assertThat(overview.period()).isEqualTo(TestRuns.PERIOD);
        assertThat(overview.expectedInterval()).isEqualTo(INTERVAL);
        assertThat(overview.controls()).extracting(line -> line.control().definition().id())
                .containsExactly(TestRuns.SOD, NEVER_RAN);
        assertThat(overview.controls().getFirst().continuity())
                .hasValueSatisfying(continuity -> assertThat(continuity.runs()).isOne());
        assertThat(overview.controls().getLast().continuity()).isEmpty();
    }

    @Test
    void theIntervalIsPositive() {
        assertThatThrownBy(() -> new RunSchedule(Duration.ZERO)).isInstanceOf(IllegalArgumentException.class);
    }

    private static ItgcControl control(ControlId id) {
        return new ItgcControl() {
            @Override
            public ControlDefinition definition() {
                return new ControlDefinition(id, 1, "a basis");
            }

            @Override
            public String title() {
                return "a control for tests";
            }

            @Override
            public Examination examine() {
                throw new UnsupportedOperationException("the overview runs no control");
            }
        };
    }
}
