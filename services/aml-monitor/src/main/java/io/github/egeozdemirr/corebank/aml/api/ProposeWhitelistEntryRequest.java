package io.github.egeozdemirr.corebank.aml.api;

import io.github.egeozdemirr.corebank.aml.domain.whitelist.JustificationNote;
import io.github.egeozdemirr.corebank.aml.domain.whitelist.WhitelistReason;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.util.UUID;

/**
 * An analyst's proposal: the alert they examined, why the party is not the listed one, as a code and in words, and for
 * how many days repeats of the match should raise no alert. The note never appears in {@link #toString()}.
 */
public record ProposeWhitelistEntryRequest(
        @NotNull UUID alertId,
        @NotNull WhitelistReason reasonCode,
        @NotBlank @Size(min = JustificationNote.MINIMUM_LENGTH, max = JustificationNote.MAXIMUM_LENGTH) String note,
        @NotNull @Positive Integer validityDays) {

    @Override
    public String toString() {
        return "ProposeWhitelistEntryRequest[alertId=" + alertId + ", reasonCode=" + reasonCode + ", validityDays="
                + validityDays + "]";
    }
}
