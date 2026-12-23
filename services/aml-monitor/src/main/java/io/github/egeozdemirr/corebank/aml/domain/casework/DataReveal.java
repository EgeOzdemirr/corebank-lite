package io.github.egeozdemirr.corebank.aml.domain.casework;

import io.github.egeozdemirr.corebank.aml.domain.alert.AccountId;
import io.github.egeozdemirr.corebank.aml.domain.staff.RevealReason;
import io.github.egeozdemirr.corebank.aml.domain.staff.StaffAction;
import java.util.Objects;

/** That someone opened a note or a transfer's parties, and why; never what they read. */
public record DataReveal(AccountId account, RevealSubject subject, RevealReason reason, StaffAction opened) {

    public DataReveal {
        Objects.requireNonNull(account, "account");
        Objects.requireNonNull(subject, "subject");
        Objects.requireNonNull(reason, "reason");
        Objects.requireNonNull(opened, "opened");
    }
}
