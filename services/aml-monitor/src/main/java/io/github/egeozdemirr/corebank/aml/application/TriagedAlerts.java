package io.github.egeozdemirr.corebank.aml.application;

import io.github.egeozdemirr.corebank.aml.domain.alert.AccountId;
import io.github.egeozdemirr.corebank.aml.domain.alert.AlertId;
import io.github.egeozdemirr.corebank.aml.domain.casework.AlertStatus;
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseId;
import io.github.egeozdemirr.corebank.aml.domain.casework.TriagedAlert;
import java.util.List;
import java.util.Optional;

/** The stored alerts with what became of them (ADR-0032). */
public interface TriagedAlerts {

    Optional<TriagedAlert> find(AlertId id);

    /** Locks the alert until the transaction ends, so that it is not dismissed and put into a case at once. */
    Optional<TriagedAlert> findForChange(AlertId id);

    /** The alerts of the case, the one detected first at the top. */
    List<TriagedAlert> examinedIn(CaseId id);

    /**
     * New alerts on the account and on every other account of its customer, the one detected first at the top. While
     * the customer is not known, on the account alone.
     */
    Page<TriagedAlert> undecidedOfHolderOf(AccountId account, PageQuery page);

    /** Alerts with the status, the one detected first at the top. */
    Page<TriagedAlert> withStatus(AlertStatus status, PageQuery page);

    /** Dismissed alerts in the sample that no supervisor has reviewed yet, the one dismissed first at the top. */
    Page<TriagedAlert> awaitingReview(PageQuery page);
}
