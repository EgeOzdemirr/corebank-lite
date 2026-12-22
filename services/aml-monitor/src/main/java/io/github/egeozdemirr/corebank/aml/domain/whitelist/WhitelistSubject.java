package io.github.egeozdemirr.corebank.aml.domain.whitelist;

import io.github.egeozdemirr.corebank.aml.domain.alert.AlertId;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.ListEntryDigest;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.MatchGroupingKey;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.SanctionsListVersionId;
import java.util.Objects;

/**
 * What a whitelist entry decides about (ADR-0031): the match of one account and one listed entry, and the evidence the
 * analyst examined, which is an alert on that match, the list version it matched and the listed entry's content then.
 */
public record WhitelistSubject(MatchGroupingKey match, AlertId alert, SanctionsListVersionId listVersion,
                               ListEntryDigest listedEntry) {

    public WhitelistSubject {
        Objects.requireNonNull(match, "match");
        Objects.requireNonNull(alert, "alert");
        Objects.requireNonNull(listVersion, "listVersion");
        Objects.requireNonNull(listedEntry, "listedEntry");
    }
}
