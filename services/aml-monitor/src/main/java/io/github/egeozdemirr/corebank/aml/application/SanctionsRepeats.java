package io.github.egeozdemirr.corebank.aml.application;

import io.github.egeozdemirr.corebank.aml.domain.alert.AlertId;
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseId;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.MatchGroupingKey;
import java.util.List;
import java.util.Optional;

/** Which alerts and which case share a sanctions match (ADR-0031, ADR-0032). */
public interface SanctionsRepeats {

    /**
     * Lets one transaction at a time decide where alerts on the match belong. Taken before any alert or case is locked,
     * so that an alert arriving while its case is opened always meets that case.
     */
    void lock(MatchGroupingKey match);

    /** Alerts on the match that are in no case, the one detected first at the top. */
    List<AlertId> outsideCases(MatchGroupingKey match);

    /** The case that examines the match and is not closed. */
    Optional<CaseId> unclosedCaseOf(MatchGroupingKey match);

    /** The matches a case examines, always in the same order. */
    List<MatchGroupingKey> examinedBy(CaseId id);
}
