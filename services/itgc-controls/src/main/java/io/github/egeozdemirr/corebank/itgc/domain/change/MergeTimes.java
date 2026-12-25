package io.github.egeozdemirr.corebank.itgc.domain.change;

import io.github.egeozdemirr.corebank.itgc.domain.control.Subject;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.SequencedMap;

/**
 * When each change reached the branch, by GitHub's own clock. A commit's date is whatever its author wrote, so a push
 * without a pull request could be dated back to before the audit period. It is only known to be no later than the
 * next pull request merged on top of it; while there is none, it has no time and counts as happening now.
 *
 * @param newestFirst the branch's history, each commit before the ones it builds on
 */
record MergeTimes(List<Change> newestFirst) {

    MergeTimes {
        newestFirst = List.copyOf(newestFirst);
    }

    Map<Subject, Instant> bySubject() {
        SequencedMap<Subject, Instant> times = new LinkedHashMap<>();
        Instant latestPossible = null;
        for (Change change : newestFirst) {
            latestPossible = change.pullRequest().map(MergedPullRequest::mergedAt).orElse(latestPossible);
            if (latestPossible != null) {
                times.put(change.subject(), latestPossible);
            }
        }
        return times;
    }
}
