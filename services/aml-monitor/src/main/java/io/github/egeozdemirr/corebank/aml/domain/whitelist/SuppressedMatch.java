package io.github.egeozdemirr.corebank.aml.domain.whitelist;

import io.github.egeozdemirr.corebank.aml.domain.sanctions.SanctionsAlert;
import java.util.Objects;

/** A match that raised no alert, and the approval that covered it: evidence that the suppression was decided. */
public record SuppressedMatch(SanctionsAlert alert, WhitelistApproval approval) {

    public SuppressedMatch {
        Objects.requireNonNull(alert, "alert");
        Objects.requireNonNull(approval, "approval");
    }
}
