package io.github.egeozdemirr.corebank.itgc.application;

import io.github.egeozdemirr.corebank.itgc.domain.control.ControlRun;
import io.github.egeozdemirr.corebank.itgc.domain.review.AccessReview;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * What an evidence pack is made from: everything the controls have on record about the audit period, read in one
 * moment.
 *
 * @param packId          the pack to be made
 * @param createdBy       who asked for it
 * @param createdAt       that moment
 * @param overview        the controls, the period and how regularly each control ran in it
 * @param runs            every run that ended in the period, the earliest first
 * @param findings        every finding that was open at any time in the period
 * @param latestConcluded each control's latest run that could read its source, with its sample and evidence
 * @param accessReviews   the access reviews opened, or decided in, during the period, the earliest first
 */
public record PeriodEvidence(UUID packId, String createdBy, Instant createdAt, ControlOverview overview,
                             List<ControlRunSummary> runs, List<TrackedFinding> findings,
                             List<ControlRun> latestConcluded, List<AccessReview> accessReviews) {

    public PeriodEvidence {
        runs = List.copyOf(runs);
        findings = List.copyOf(findings);
        latestConcluded = List.copyOf(latestConcluded);
        accessReviews = List.copyOf(accessReviews);
    }
}
