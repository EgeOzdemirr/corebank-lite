package io.github.egeozdemirr.corebank.aml.application;

import io.github.egeozdemirr.corebank.aml.domain.sanctions.ListedEntries;
import io.github.egeozdemirr.corebank.aml.domain.whitelist.StaffAction;
import io.github.egeozdemirr.corebank.aml.domain.whitelist.WhitelistConflictException;
import io.github.egeozdemirr.corebank.aml.domain.whitelist.WhitelistEntry;
import io.github.egeozdemirr.corebank.aml.domain.whitelist.WhitelistEntryId;
import io.github.egeozdemirr.corebank.aml.domain.whitelist.WhitelistNotFoundException;
import io.github.egeozdemirr.corebank.aml.domain.whitelist.WhitelistRules;
import io.github.egeozdemirr.corebank.aml.domain.whitelist.WhitelistSubject;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * An analyst proposes that a sanctions alert is a false match (ADR-0031, K15). The proposal starts from a stored alert,
 * so the account and listed entry are what screening found, not what someone typed. It is refused while the match has
 * an open entry, and when the list has changed the entry since the alert: the analyst judged an old description.
 */
@Service
public class ProposeWhitelistEntryService {

    private final WhitelistSubjects subjects;
    private final WhitelistProposals proposals;
    private final WhitelistEvents events;
    private final ListedEntries listedEntries;
    private final WhitelistRules rules;
    private final Clock clock;

    public ProposeWhitelistEntryService(WhitelistSubjects subjects, WhitelistProposals proposals,
                                        WhitelistEvents events, ListedEntries listedEntries, WhitelistRules rules,
                                        Clock clock) {
        this.subjects = subjects;
        this.proposals = proposals;
        this.events = events;
        this.listedEntries = listedEntries;
        this.rules = rules;
        this.clock = clock;
    }

    @Transactional
    public WhitelistEntry propose(ProposeWhitelistEntryCommand command) {
        rules.requireAllowed(command.validity());
        WhitelistSubject subject = subjects.ofAlert(command.alert())
                .orElseThrow(() -> WhitelistNotFoundException.sanctionsAlert(command.alert()));
        if (!listedEntries.isStillAs(subject.match(), subject.listedEntry())) {
            throw WhitelistConflictException.listedEntryChanged();
        }
        Instant now = clock.instant();
        if (proposals.hasOpenEntry(subject.match(), now)) {
            throw WhitelistConflictException.alreadyOpen();
        }
        WhitelistEntry proposal = WhitelistEntry.propose(new WhitelistEntryId(UUID.randomUUID()), subject,
                command.reason(), command.validity(), new StaffAction(command.analyst(), now));
        proposals.add(proposal, command.note());
        events.changed(proposal);
        return proposal;
    }
}
