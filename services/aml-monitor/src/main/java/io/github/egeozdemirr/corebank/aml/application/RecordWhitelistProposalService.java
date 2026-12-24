package io.github.egeozdemirr.corebank.aml.application;

import io.github.egeozdemirr.corebank.aml.domain.casework.NoteSubject;
import io.github.egeozdemirr.corebank.aml.domain.staff.ActorId;
import io.github.egeozdemirr.corebank.aml.domain.staff.JustificationNote;
import io.github.egeozdemirr.corebank.aml.domain.whitelist.WhitelistEntry;
import io.github.egeozdemirr.corebank.aml.domain.whitelist.WhitelistSubject;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Records a whitelist proposal with its note and announces it: the only way an entry gets a note. */
@Service
public class RecordWhitelistProposalService {

    private final WhitelistProposals proposals;
    private final CheckNoteService noteCheck;
    private final WhitelistEvents events;

    public RecordWhitelistProposalService(WhitelistProposals proposals, CheckNoteService noteCheck,
                                          WhitelistEvents events) {
        this.proposals = proposals;
        this.noteCheck = noteCheck;
        this.events = events;
    }

    @Transactional
    public WhitelistEntry record(WhitelistEntry proposal, JustificationNote note) {
        WhitelistSubject subject = proposal.subject();
        noteCheck.requireNoPartyOf(new NoteSubject.OfAlert(subject.alert(), subject.match().account()), note,
                ActorId.of(proposal.proposed().by()), proposal.proposed().at());
        proposals.add(proposal, note);
        events.changed(proposal);
        return proposal;
    }
}
