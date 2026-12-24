package io.github.egeozdemirr.corebank.aml.application;

import io.github.egeozdemirr.corebank.aml.domain.whitelist.WhitelistEntryId;
import java.util.Set;

/** What detection reads of the whitelist (ADR-0031), to compare with the database, the source of truth. */
public interface PublishedWhitelist {

    /** The entries whose match was last announced as approved. */
    Set<WhitelistEntryId> approvals();
}
