package io.github.egeozdemirr.corebank.transfer.domain.policy;

import java.util.Objects;
import java.util.Optional;

/**
 * Whether a transfer needs a checker, decided once, when it is requested.
 *
 * @param policyVersion the version of the thresholds it was decided with; empty for a transfer from before they had one
 */
public record ApprovalDecision(boolean required, Optional<Integer> policyVersion) {

    public ApprovalDecision {
        Objects.requireNonNull(policyVersion, "policyVersion");
    }
}
