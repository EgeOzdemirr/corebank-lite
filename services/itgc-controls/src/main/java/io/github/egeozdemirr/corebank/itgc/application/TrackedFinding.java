package io.github.egeozdemirr.corebank.itgc.application;

import io.github.egeozdemirr.corebank.itgc.domain.control.ControlId;
import io.github.egeozdemirr.corebank.itgc.domain.control.Finding;
import java.time.Instant;

/**
 * One breach across a control's runs, from the run that found it to the first one that no longer did. A breach that
 * comes back is a new line with a time of its own, so that the first line's time to resolve stays what it was.
 *
 * @param beforePeriod     whether the latest run that found it put it before its audit period
 * @param riskAcceptanceId the acceptance that covers it; {@code null} unless its state is RISK_ACCEPTED
 * @param resolvedAt       when a run first no longer found it; {@code null} while it is still found
 */
public record TrackedFinding(ControlId control, Finding finding, FindingState state, boolean beforePeriod,
                             String riskAcceptanceId, Instant firstFoundAt, Instant lastFoundAt,
                             Instant resolvedAt) {
}
