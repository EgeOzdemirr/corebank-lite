package io.github.egeozdemirr.corebank.itgc.application;

import io.github.egeozdemirr.corebank.itgc.domain.control.ControlId;
import io.github.egeozdemirr.corebank.itgc.domain.control.Finding;
import java.time.Instant;

/**
 * One breach across a control's runs: when it was first and last found, and whether it still is.
 *
 * @param beforePeriod     whether the latest run that found it put it before its audit period
 * @param riskAcceptanceId the acceptance that covers it; {@code null} unless its state is RISK_ACCEPTED
 */
public record TrackedFinding(ControlId control, Finding finding, FindingState state, boolean beforePeriod,
                             String riskAcceptanceId, Instant firstFoundAt, Instant lastFoundAt) {
}
