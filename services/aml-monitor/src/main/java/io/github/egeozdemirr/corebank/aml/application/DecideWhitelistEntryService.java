package io.github.egeozdemirr.corebank.aml.application;

import io.github.egeozdemirr.corebank.aml.domain.sanctions.ListedEntries;
import io.github.egeozdemirr.corebank.aml.domain.whitelist.StaffAction;
import io.github.egeozdemirr.corebank.aml.domain.whitelist.StaffId;
import io.github.egeozdemirr.corebank.aml.domain.whitelist.WhitelistConflictException;
import io.github.egeozdemirr.corebank.aml.domain.whitelist.WhitelistEntry;
import io.github.egeozdemirr.corebank.aml.domain.whitelist.WhitelistEntryId;
import io.github.egeozdemirr.corebank.aml.domain.whitelist.WhitelistNotFoundException;
import java.time.Clock;
import java.util.function.BiFunction;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * A supervisor's decisions on the whitelist (ADR-0031, K15): approve or reject what somebody else proposed, or revoke
 * what applies. An entry the list has changed since cannot be approved, because it would cover nothing.
 */
@Service
public class DecideWhitelistEntryService {

    private final WhitelistEntries entries;
    private final WhitelistEvents events;
    private final ListedEntries listedEntries;
    private final Clock clock;

    public DecideWhitelistEntryService(WhitelistEntries entries, WhitelistEvents events, ListedEntries listedEntries,
                                       Clock clock) {
        this.entries = entries;
        this.events = events;
        this.listedEntries = listedEntries;
        this.clock = clock;
    }

    @Transactional
    public WhitelistEntry approve(WhitelistEntryId id, StaffId supervisor) {
        return change(id, supervisor, (entry, approval) -> {
            WhitelistEntry approved = entry.approve(approval);
            if (!listedEntries.isStillAs(entry.subject().match(), entry.subject().listedEntry())) {
                throw WhitelistConflictException.listedEntryChanged();
            }
            return approved;
        });
    }

    @Transactional
    public WhitelistEntry reject(WhitelistEntryId id, StaffId supervisor) {
        return change(id, supervisor, WhitelistEntry::reject);
    }

    @Transactional
    public WhitelistEntry revoke(WhitelistEntryId id, StaffId supervisor) {
        return change(id, supervisor, WhitelistEntry::revoke);
    }

    private WhitelistEntry change(WhitelistEntryId id, StaffId supervisor,
                                  BiFunction<WhitelistEntry, StaffAction, WhitelistEntry> decision) {
        WhitelistEntry entry = entries.findForChange(id).orElseThrow(() -> WhitelistNotFoundException.entry(id));
        WhitelistEntry decided = decision.apply(entry, new StaffAction(supervisor, clock.instant()));
        entries.update(decided);
        events.changed(decided);
        return decided;
    }
}
