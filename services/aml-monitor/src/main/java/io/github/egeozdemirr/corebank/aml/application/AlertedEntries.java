package io.github.egeozdemirr.corebank.aml.application;

import io.github.egeozdemirr.corebank.aml.domain.sanctions.ListEntryDigest;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.MatchGroupingKey;
import java.util.List;

/** What the lists said about an entry whenever an alert was raised on a match with it (ADR-0031). */
public interface AlertedEntries {

    /** One digest per list version the match was alerted with; empty if it never was. */
    List<ListEntryDigest> digestsOf(MatchGroupingKey match);
}
