package io.github.egeozdemirr.corebank.aml.domain.evidence;

import io.github.egeozdemirr.corebank.aml.domain.alert.AccountId;
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseId;
import io.github.egeozdemirr.corebank.aml.domain.staff.RevealReason;
import io.github.egeozdemirr.corebank.aml.domain.staff.StaffAction;
import java.util.Objects;

/** That someone was given a case's evidence key, and why; never the key. */
public record KeyReveal(CaseId caseId, AccountId account, RevealReason reason, StaffAction opened) {

    public KeyReveal {
        Objects.requireNonNull(caseId, "caseId");
        Objects.requireNonNull(account, "account");
        Objects.requireNonNull(reason, "reason");
        Objects.requireNonNull(opened, "opened");
    }
}
