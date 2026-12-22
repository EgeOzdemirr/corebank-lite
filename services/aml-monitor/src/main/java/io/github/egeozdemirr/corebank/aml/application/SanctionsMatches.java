package io.github.egeozdemirr.corebank.aml.application;

import io.github.egeozdemirr.corebank.aml.domain.sanctions.SanctionsAlert;

/** The listed entries R05 alerts matched, kept with the alerts for good (ADR-0031). */
public interface SanctionsMatches {

    /** Adds the match and the grouping key of an alert just stored. */
    void add(SanctionsAlert alert);
}
