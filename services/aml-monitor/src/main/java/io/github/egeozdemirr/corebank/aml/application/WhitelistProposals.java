package io.github.egeozdemirr.corebank.aml.application;

import io.github.egeozdemirr.corebank.aml.domain.sanctions.MatchGroupingKey;
import io.github.egeozdemirr.corebank.aml.domain.whitelist.JustificationNote;
import io.github.egeozdemirr.corebank.aml.domain.whitelist.WhitelistEntry;
import java.time.Instant;

/** Where proposals are stored, each together with its note: neither exists without the other. */
public interface WhitelistProposals {

    /** Whether the match has an entry that waits for a decision or still applies. */
    boolean hasOpenEntry(MatchGroupingKey match, Instant now);

    /** Refused as a conflict if the match got another proposal meanwhile. */
    void add(WhitelistEntry proposal, JustificationNote note);
}
