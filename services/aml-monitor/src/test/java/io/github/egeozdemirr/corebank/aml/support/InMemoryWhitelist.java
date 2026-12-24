package io.github.egeozdemirr.corebank.aml.support;

import io.github.egeozdemirr.corebank.aml.application.PageQuery;
import io.github.egeozdemirr.corebank.aml.application.PartyNames;
import io.github.egeozdemirr.corebank.aml.application.WhitelistEntries;
import io.github.egeozdemirr.corebank.aml.application.WhitelistEvents;
import io.github.egeozdemirr.corebank.aml.application.WhitelistNotes;
import io.github.egeozdemirr.corebank.aml.application.WhitelistProposals;
import io.github.egeozdemirr.corebank.aml.application.WhitelistSubjects;
import io.github.egeozdemirr.corebank.aml.domain.alert.AlertId;
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseId;
import io.github.egeozdemirr.corebank.aml.domain.party.PartyName;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.MatchGroupingKey;
import io.github.egeozdemirr.corebank.aml.domain.staff.JustificationNote;
import io.github.egeozdemirr.corebank.aml.domain.whitelist.NoteReveal;
import io.github.egeozdemirr.corebank.aml.domain.whitelist.WhitelistEntry;
import io.github.egeozdemirr.corebank.aml.domain.whitelist.WhitelistEntryId;
import io.github.egeozdemirr.corebank.aml.domain.whitelist.WhitelistStatus;
import io.github.egeozdemirr.corebank.aml.domain.whitelist.WhitelistSubject;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** The whitelist's ports in memory, with every announced event. */
public final class InMemoryWhitelist implements WhitelistEntries, WhitelistProposals, WhitelistNotes,
        WhitelistSubjects, WhitelistEvents, PartyNames {

    private final Map<AlertId, WhitelistSubject> subjects = new LinkedHashMap<>();
    private final Map<WhitelistEntryId, WhitelistEntry> entries = new LinkedHashMap<>();
    private final Map<WhitelistEntryId, JustificationNote> notes = new LinkedHashMap<>();
    private final Map<AlertId, PartyName> parties = new LinkedHashMap<>();
    private final List<WhitelistEntry> changes = new ArrayList<>();
    private final List<WhitelistEntry> restatements = new ArrayList<>();
    private final List<NoteReveal> reveals = new ArrayList<>();

    public void clear() {
        subjects.clear();
        entries.clear();
        notes.clear();
        parties.clear();
        changes.clear();
        restatements.clear();
        reveals.clear();
    }

    /** Stores the sanctions alert a proposal can start from. */
    public AlertId alertOn(WhitelistSubject subject) {
        subjects.put(subject.alert(), subject);
        return subject.alert();
    }

    public void nameParty(AlertId alert, PartyName party) {
        parties.put(alert, party);
    }

    @Override
    public Set<PartyName> ofPartiesOf(AlertId alert) {
        return Optional.ofNullable(parties.get(alert)).map(Set::of).orElseGet(Set::of);
    }

    @Override
    public Set<PartyName> ofPartiesOf(CaseId examined) {
        return Set.of();
    }

    public List<WhitelistEntry> changes() {
        return List.copyOf(changes);
    }

    public List<WhitelistEntry> restatements() {
        return List.copyOf(restatements);
    }

    public List<NoteReveal> reveals() {
        return List.copyOf(reveals);
    }

    @Override
    public Optional<WhitelistSubject> ofAlert(AlertId alert) {
        return Optional.ofNullable(subjects.get(alert));
    }

    @Override
    public boolean hasOpenEntry(MatchGroupingKey match, Instant now) {
        return entries.values().stream().filter(entry -> entry.subject().match().equals(match))
                .anyMatch(entry -> entry.status() == WhitelistStatus.PROPOSED || entry.isInForce(now));
    }

    @Override
    public void add(WhitelistEntry proposal, JustificationNote note) {
        entries.put(proposal.id(), proposal);
        notes.put(proposal.id(), note);
    }

    @Override
    public Optional<WhitelistEntry> findForChange(WhitelistEntryId id) {
        return Optional.ofNullable(entries.get(id));
    }

    @Override
    public void update(WhitelistEntry entry) {
        entries.put(entry.id(), entry);
    }

    @Override
    public List<WhitelistEntry> withStatus(WhitelistStatus status, PageQuery page) {
        return entries.values().stream().filter(entry -> entry.status() == status).skip(page.offset())
                .limit(page.size()).toList();
    }

    @Override
    public long countWithStatus(WhitelistStatus status) {
        return entries.values().stream().filter(entry -> entry.status() == status).count();
    }

    @Override
    public List<WhitelistEntry> inForce(Instant now) {
        return entries.values().stream().filter(entry -> entry.isInForce(now)).toList();
    }

    @Override
    public Optional<JustificationNote> findNote(WhitelistEntryId id) {
        return Optional.ofNullable(notes.get(id));
    }

    @Override
    public Optional<WhitelistEntry> find(WhitelistEntryId id) {
        return Optional.ofNullable(entries.get(id));
    }

    @Override
    public int erase(Instant endedBy, Instant erasedAt, int limit) {
        List<WhitelistEntryId> due = entries.values().stream()
                .filter(entry -> notes.containsKey(entry.id()))
                .filter(entry -> entry.endsAt().filter(end -> !end.isAfter(endedBy)).isPresent())
                .limit(limit).map(WhitelistEntry::id).toList();
        due.forEach(notes::remove);
        return due.size();
    }

    @Override
    public void changed(WhitelistEntry entry) {
        changes.add(entry);
    }

    @Override
    public void restated(WhitelistEntry entry, Instant at) {
        restatements.add(entry);
    }

    @Override
    public void noteRevealed(NoteReveal reveal) {
        reveals.add(reveal);
    }
}
