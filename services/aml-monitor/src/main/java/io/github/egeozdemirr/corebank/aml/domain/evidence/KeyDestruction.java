package io.github.egeozdemirr.corebank.aml.domain.evidence;

import io.github.egeozdemirr.corebank.aml.domain.alert.AccountId;
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseId;
import io.github.egeozdemirr.corebank.aml.domain.casework.ClosureOutcome;
import java.time.Instant;
import java.util.Objects;

/**
 * That a case's evidence key was destroyed (crypto-shredding, ADR-0034), with what decides whether it was time: how the
 * case ended and when.
 */
public record KeyDestruction(CaseId caseId, AccountId account, ClosureOutcome outcome, Instant closedAt,
                             Instant destroyedAt) {

    public KeyDestruction {
        Objects.requireNonNull(caseId, "caseId");
        Objects.requireNonNull(account, "account");
        Objects.requireNonNull(outcome, "outcome");
        Objects.requireNonNull(closedAt, "closedAt");
        Objects.requireNonNull(destroyedAt, "destroyedAt");
        if (destroyedAt.isBefore(closedAt)) {
            throw new IllegalArgumentException("a key is destroyed after its case was closed");
        }
    }
}
