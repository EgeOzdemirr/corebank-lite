package io.github.egeozdemirr.corebank.aml.application;

import io.github.egeozdemirr.corebank.aml.domain.alert.AlertId;
import io.github.egeozdemirr.corebank.aml.domain.alert.TransferId;
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseId;
import io.github.egeozdemirr.corebank.aml.domain.party.AlertedParties;
import java.util.List;
import java.util.Optional;

/** The parties of transfers alerts name, decrypted: masked in every view, in full only when opened (ADR-0030). */
public interface AlertedPartyReader {

    /** One element per transfer the alert names, in the alert's order. */
    List<AlertedParties> ofAlert(AlertId alert);

    /**
     * One element per transfer the case's alerts name. Parties the hold job has not kept yet are read from the hold, so
     * a case closed within that minute has them too.
     */
    List<AlertedParties> partiesExaminedIn(CaseId caseId);

    /** @return empty if no alert of the case names the transfer */
    Optional<AlertedParties> inCase(CaseId caseId, TransferId transfer);
}
