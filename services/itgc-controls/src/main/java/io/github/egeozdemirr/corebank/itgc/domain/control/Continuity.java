package io.github.egeozdemirr.corebank.itgc.domain.control;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * Whether a control ran regularly in the audit period, which its verdicts alone do not say: a control that found
 * nothing may also have stood still.
 *
 * @param observedFrom           the period's start, or the control's first run if that came later: before it there was
 *                               no control, which is a fact of its own and no pause
 * @param runs                   the runs since then
 * @param runsWithoutVerdict     those among them that could not read their source, or answer one of their tests, or
 *                               had nothing to test
 * @param runsWithNothingToTest  those without a verdict because their source held nothing to test
 * @param verdictsOnNothing      the runs that said EFFECTIVE about an empty population, before that was no verdict
 * @param missedRuns             the runs that were due and did not start
 * @param longestPause           the longest time without a run, up to now
 * @param longestWithoutVerdict  the longest time without a run that came to a verdict, up to now
 */
public record Continuity(Instant observedFrom, int runs, int runsWithoutVerdict, int runsWithNothingToTest,
                         int verdictsOnNothing, long missedRuns, Pause longestPause, Pause longestWithoutVerdict) {

    /**
     * @param history  every run of the control, the earliest first
     * @param interval time between the end of a run and the start of the next
     * @return empty for a control that has never run
     */
    public static Optional<Continuity> of(List<RunSpan> history, Instant periodStart, Instant now, Duration interval) {
        if (history.isEmpty()) {
            return Optional.empty();
        }
        Instant observedFrom = later(periodStart, history.getFirst().startedAt());
        List<RunSpan> runs = history.stream().filter(run -> !run.finishedAt().isBefore(observedFrom)).toList();
        List<RunSpan> verdicts = runs.stream().filter(run -> run.conclusion().isVerdict()).toList();
        List<Pause> pauses = pauses(runs, observedFrom, now);
        return Optional.of(new Continuity(observedFrom, runs.size(), runs.size() - verdicts.size(),
                count(runs, Conclusion.NOTHING_TO_TEST), count(runs, Conclusion.VERDICT_ON_NOTHING),
                pauses.stream().mapToLong(pause -> pause.missedRuns(interval)).sum(), longest(pauses),
                longest(pauses(verdicts, observedFrom, now))));
    }

    private static int count(List<RunSpan> runs, Conclusion conclusion) {
        return Math.toIntExact(runs.stream().filter(run -> run.conclusion() == conclusion).count());
    }

    /** Never empty: the last pause is the one that still lasts. */
    private static List<Pause> pauses(List<RunSpan> runs, Instant from, Instant now) {
        List<Pause> pauses = new ArrayList<>();
        Instant lastEnd = from;
        for (RunSpan run : runs) {
            pauses.add(new Pause(lastEnd, later(lastEnd, run.startedAt())));
            lastEnd = later(lastEnd, run.finishedAt());
        }
        pauses.add(new Pause(lastEnd, later(lastEnd, now)));
        return pauses;
    }

    private static Pause longest(List<Pause> pauses) {
        return pauses.stream().max(Comparator.comparing(Pause::length)).orElseThrow();
    }

    private static Instant later(Instant one, Instant other) {
        return one.isAfter(other) ? one : other;
    }
}
