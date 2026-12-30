package io.github.egeozdemirr.corebank.itgc.domain.control;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

class ContinuityTest {

    private static final Duration INTERVAL = Duration.ofHours(6);
    private static final Instant PERIOD_START = Instant.parse("2026-12-08T21:00:00Z");
    private static final Instant FIRST = Instant.parse("2026-12-24T06:00:00Z");

    @Test
    void aControlThatRanEveryTime_missedNothing() {
        List<RunSpan> runs = IntStream.range(0, 8).mapToObj(run -> run(run * 6, true)).toList();

        assertThat(of(runs, 43)).isEqualTo(new Continuity(FIRST, 8, 0, 0, 0, 0, pause(0, 6), pause(0, 6)));
    }

    /** Six hours after a run the next one is due: 24 hours without one are three missed and the one that came. */
    @Test
    void aPause_countsTheRunsThatWereDueInIt() {
        assertThat(of(List.of(run(0, true), run(24, true), run(30, true)), 31))
                .isEqualTo(new Continuity(FIRST, 3, 0, 0, 0, 3, pause(0, 24), pause(0, 24)));
    }

    @Test
    void aLateRun_isNotAMissedOne() {
        assertThat(of(List.of(run(0, true), run(11, true)), 12).missedRuns()).isZero();
    }

    /** A control that stands still shows it now, and not when it runs again. */
    @Test
    void theTimeSinceTheLastRun_countsToo() {
        assertThat(of(List.of(run(0, true), run(6, true)), 30))
                .isEqualTo(new Continuity(FIRST, 2, 0, 0, 0, 3, pause(6, 30), pause(6, 30)));
    }

    /** It ran, so no run is missed; and nobody knew for eighteen hours whether the control held. */
    @Test
    void aRunWithoutAVerdict_isARunAndNoAnswer() {
        assertThat(of(List.of(run(0, true), run(6, false), run(12, false), run(18, true)), 19))
                .isEqualTo(new Continuity(FIRST, 4, 2, 0, 0, 0, pause(0, 6), pause(0, 18)));
    }

    /** Nothing to test is no verdict; an old EFFECTIVE about nothing stays the verdict it was, and is counted. */
    @Test
    void runsThatTestedNothing_areCountedApart() {
        assertThat(of(List.of(run(0, Conclusion.VERDICT_ON_NOTHING), run(6, Conclusion.NOTHING_TO_TEST),
                run(12, Conclusion.NO_ANSWER), run(18, Conclusion.VERDICT)), 19))
                .isEqualTo(new Continuity(FIRST, 4, 2, 1, 1, 0, pause(0, 6), pause(0, 18)));
    }

    @Test
    void aControlOlderThanThePeriod_isObservedFromItsStart() {
        Instant beforePeriod = PERIOD_START.minus(INTERVAL.multipliedBy(2));
        RunSpan early = new RunSpan(beforePeriod, beforePeriod, Conclusion.VERDICT);

        Continuity continuity = Continuity.of(List.of(early, run(0, true)), PERIOD_START, FIRST, INTERVAL)
                .orElseThrow();

        assertThat(continuity.observedFrom()).isEqualTo(PERIOD_START);
        assertThat(continuity.runs()).isOne();
        assertThat(continuity.longestPause()).isEqualTo(new Pause(PERIOD_START, FIRST));
        assertThat(continuity.missedRuns()).isEqualTo(Duration.between(PERIOD_START, FIRST).dividedBy(INTERVAL) - 1);
    }

    @Test
    void aControlThatNeverRan_hasNoContinuity() {
        assertThat(Continuity.of(List.of(), PERIOD_START, FIRST, INTERVAL)).isEmpty();
    }

    private static Continuity of(List<RunSpan> runs, int nowAfterHours) {
        return Continuity.of(runs, PERIOD_START, at(nowAfterHours), INTERVAL).orElseThrow();
    }

    private static RunSpan run(int afterHours, boolean verdict) {
        return run(afterHours, verdict ? Conclusion.VERDICT : Conclusion.NO_ANSWER);
    }

    private static RunSpan run(int afterHours, Conclusion conclusion) {
        return new RunSpan(at(afterHours), at(afterHours), conclusion);
    }

    private static Pause pause(int fromHours, int toHours) {
        return new Pause(at(fromHours), at(toHours));
    }

    private static Instant at(int hours) {
        return FIRST.plus(Duration.ofHours(hours));
    }
}
