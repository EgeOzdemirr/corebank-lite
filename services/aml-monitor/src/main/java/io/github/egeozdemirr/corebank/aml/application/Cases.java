package io.github.egeozdemirr.corebank.aml.application;

import io.github.egeozdemirr.corebank.aml.domain.casework.AmlCase;
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseId;
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseStatus;
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseStep;
import java.util.List;
import java.util.Optional;

/** The cases and their steps, without the steps' notes (ADR-0032). */
public interface Cases {

    Optional<AmlCase> find(CaseId id);

    /** Locks the case until the transaction ends, so that two steps never build on the same version. */
    Optional<AmlCase> findForChange(CaseId id);

    /** Cases with the status, the one opened first at the top. */
    Page<AmlCase> withStatus(CaseStatus status, PageQuery page);

    /** The case's whole record, first step first. */
    List<CaseStep> stepsOf(CaseId id);
}
