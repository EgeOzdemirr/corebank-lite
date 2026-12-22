package io.github.egeozdemirr.corebank.aml.application;

import io.github.egeozdemirr.corebank.aml.domain.alert.AlertId;
import io.github.egeozdemirr.corebank.aml.domain.whitelist.JustificationNote;
import io.github.egeozdemirr.corebank.aml.domain.whitelist.StaffId;
import io.github.egeozdemirr.corebank.aml.domain.whitelist.WhitelistReason;
import io.github.egeozdemirr.corebank.aml.domain.whitelist.WhitelistValidity;

/** An analyst's proposal: the alert they examined, why it is a false match, and for how long to stop its repeats. */
public record ProposeWhitelistEntryCommand(AlertId alert, WhitelistReason reason, JustificationNote note,
                                           WhitelistValidity validity, StaffId analyst) {
}
