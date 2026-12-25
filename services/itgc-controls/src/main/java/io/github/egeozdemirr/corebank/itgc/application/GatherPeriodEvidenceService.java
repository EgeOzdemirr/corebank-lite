package io.github.egeozdemirr.corebank.itgc.application;

import io.github.egeozdemirr.corebank.itgc.domain.acceptance.RiskAcceptances;
import io.github.egeozdemirr.corebank.itgc.domain.control.ControlRun;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Reads everything an evidence pack holds about the audit period. */
@Service
public class GatherPeriodEvidenceService {

    private final ControlOverviewService controls;
    private final ControlRuns runs;
    private final AccessReviews reviews;
    private final RiskAcceptances acceptances;

    public GatherPeriodEvidenceService(ControlOverviewService controls, ControlRuns runs, AccessReviews reviews,
                                       RiskAcceptances acceptances) {
        this.controls = controls;
        this.runs = runs;
        this.reviews = reviews;
        this.acceptances = acceptances;
    }

    @Transactional(readOnly = true)
    public PeriodEvidence gather(UUID packId, String createdBy, Instant now) {
        ControlOverview overview = controls.overviewAt(now);
        Instant start = overview.period().startsAt();
        return new PeriodEvidence(packId, createdBy, now, overview, runs.finishedSince(start),
                findingsSince(start, now), latestConcludedOf(overview, start), reviews.activeSince(start));
    }

    private List<TrackedFinding> findingsSince(Instant start, Instant now) {
        return runs.trackedFindings(acceptances.idsInForceOn(LocalDate.ofInstant(now, ZoneOffset.UTC))).stream()
                .filter(finding -> finding.resolvedAt() == null || !finding.resolvedAt().isBefore(start)).toList();
    }

    private List<ControlRun> latestConcludedOf(ControlOverview overview, Instant start) {
        return overview.controls().stream()
                .map(line -> runs.latestConcluded(line.control().definition().id(), start))
                .flatMap(Optional::stream).toList();
    }
}
