package io.github.egeozdemirr.corebank.itgc.domain.operations;

import io.github.egeozdemirr.corebank.itgc.domain.control.EvidenceLine;
import io.github.egeozdemirr.corebank.itgc.domain.control.Examination;
import io.github.egeozdemirr.corebank.itgc.domain.control.Finding;
import io.github.egeozdemirr.corebank.itgc.domain.control.Population;
import io.github.egeozdemirr.corebank.itgc.domain.control.Subject;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * Balances and ledger are compared often enough, and the latest comparison found no difference. Both are about today:
 * a difference that a later run no longer sees was put right, which is what the comparison is for. The report still
 * lists every run that found one.
 *
 * @param within how old the latest run may be
 */
public record ReconciliationPolicy(Duration within) {

    static final String NOT_RECENT = "NO_RECENT_RECONCILIATION";
    static final String NOT_BALANCED = "LEDGER_NOT_BALANCED";
    static final String UNBALANCED_RUN = "UNBALANCED_RECONCILIATION";
    /** Not one of the runs: a run that never happened has no id. */
    static final Subject RECONCILIATION = new Subject("reconciliation", "nightly reconciliation");

    public ReconciliationPolicy {
        Objects.requireNonNull(within, "within");
        if (!within.isPositive()) {
            throw new IllegalArgumentException("the latest reconciliation needs a positive age limit");
        }
    }

    public Examination examine(List<ReconciliationRun> runs, Instant now) {
        Population population = new Population(runs.stream().map(ReconciliationRun::asItem).toList(),
                runs.stream().collect(Collectors.toMap(ReconciliationRun::subject, ReconciliationRun::finishedAt)));
        return new Examination(population, findings(runs, now), runs.stream().filter(run -> !run.balanced())
                .map(run -> new EvidenceLine(UNBALANCED_RUN, run.asItem())).toList());
    }

    private List<Finding> findings(List<ReconciliationRun> runs, Instant now) {
        Optional<ReconciliationRun> latest = runs.stream().max(Comparator.comparing(ReconciliationRun::finishedAt));
        List<Finding> findings = new ArrayList<>();
        if (latest.filter(run -> !run.finishedAt().isBefore(now.minus(within))).isEmpty()) {
            findings.add(new Finding(NOT_RECENT, RECONCILIATION, "within " + within));
        }
        if (latest.filter(run -> !run.balanced()).isPresent()) {
            findings.add(new Finding(NOT_BALANCED, RECONCILIATION, "balances and ledger"));
        }
        return findings;
    }
}
