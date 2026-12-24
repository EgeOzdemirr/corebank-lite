package io.github.egeozdemirr.corebank.aml.application;

import io.github.egeozdemirr.corebank.aml.domain.whitelist.WhitelistEntry;
import io.github.egeozdemirr.corebank.aml.domain.whitelist.WhitelistEntryId;
import io.github.egeozdemirr.corebank.aml.domain.whitelist.WhitelistStatus;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/** The sanctions whitelist's entries (ADR-0031), without their notes. */
public interface WhitelistEntries {

    Optional<WhitelistEntry> find(WhitelistEntryId id);

    /** Locks the entry until the transaction ends, so that two decisions on it cannot both succeed. */
    Optional<WhitelistEntry> findForChange(WhitelistEntryId id);

    /** Stores a decision or a revocation. */
    void update(WhitelistEntry entry);

    /** Entries with the status, the one proposed first at the top. */
    List<WhitelistEntry> withStatus(WhitelistStatus status, PageQuery page);

    long countWithStatus(WhitelistStatus status);

    /** Every approved entry that applies at the time. */
    List<WhitelistEntry> inForce(Instant now);
}
