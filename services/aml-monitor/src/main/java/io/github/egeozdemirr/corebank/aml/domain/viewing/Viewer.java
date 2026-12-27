package io.github.egeozdemirr.corebank.aml.domain.viewing;

import io.github.egeozdemirr.corebank.aml.domain.casework.AmlCase;
import io.github.egeozdemirr.corebank.aml.domain.staff.StaffId;
import java.util.Objects;
import java.util.Optional;

/**
 * Who looks at the monitoring's data, and why (ADR-0038).
 *
 * @param audits whether they are an auditor, who takes samples and does nothing else here
 * @param stated the reason they gave, if any
 */
public record Viewer(StaffId staff, boolean audits, Optional<ViewReason> stated) {

    public Viewer {
        Objects.requireNonNull(staff, "staff");
        Objects.requireNonNull(stated, "stated");
        stated.filter(reason -> reason == ViewReason.ASSIGNED_CASE || audits != (reason == ViewReason.AUDIT_SAMPLING))
                .ifPresent(reason -> {
                    throw ViewReasonException.notYours(reason);
                });
    }

    /** Whoever has the case in hand is not asked; what they stated does not count then. */
    public ViewReason reasonToSee(Optional<AmlCase> amlCase) {
        return amlCase.filter(found -> found.isInHandsOf(staff)).map(found -> ViewReason.ASSIGNED_CASE)
                .orElseGet(this::statedReason);
    }

    public ViewReason statedReason() {
        return stated.orElseThrow(ViewReasonException::required);
    }
}
