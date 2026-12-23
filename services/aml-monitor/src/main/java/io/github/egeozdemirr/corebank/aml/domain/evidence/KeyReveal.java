package io.github.egeozdemirr.corebank.aml.domain.evidence;

import io.github.egeozdemirr.corebank.aml.domain.alert.AccountId;
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseId;
import io.github.egeozdemirr.corebank.aml.domain.staff.RevealReason;
import io.github.egeozdemirr.corebank.aml.domain.staff.StaffAction;
import java.util.Objects;

/** That someone was given the key of one part of a case's evidence, and why; never the key. */
public record KeyReveal(CaseId caseId, AccountId account, EvidencePart part, RevealReason reason, StaffAction opened) {

    public KeyReveal {
        Objects.requireNonNull(caseId, "caseId");
        Objects.requireNonNull(account, "account");
        Objects.requireNonNull(part, "part");
        Objects.requireNonNull(reason, "reason");
        Objects.requireNonNull(opened, "opened");
    }
}
