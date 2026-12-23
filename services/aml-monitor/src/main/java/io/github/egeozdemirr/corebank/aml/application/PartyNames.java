package io.github.egeozdemirr.corebank.aml.application;

import io.github.egeozdemirr.corebank.aml.domain.alert.AlertId;
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseId;
import io.github.egeozdemirr.corebank.aml.domain.party.PartyName;
import java.util.Set;

/**
 * The names an alert or a case is about, decrypted to compare a note with them and for nothing else (ADR-0034): the
 * beneficiaries of the transfers, kept or still held, and the holders of the accounts. A name that is erased or has
 * not arrived yet is missing.
 */
public interface PartyNames {

    Set<PartyName> ofPartiesOf(AlertId alert);

    /** Those of every alert in the case. */
    Set<PartyName> ofPartiesOf(CaseId examined);
}
