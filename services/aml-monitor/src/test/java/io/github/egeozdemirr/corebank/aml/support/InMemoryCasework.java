package io.github.egeozdemirr.corebank.aml.support;

import io.github.egeozdemirr.corebank.aml.application.AlertedPartyReader;
import io.github.egeozdemirr.corebank.aml.application.CaseRecord;
import io.github.egeozdemirr.corebank.aml.application.Cases;
import io.github.egeozdemirr.corebank.aml.application.CaseworkEvents;
import io.github.egeozdemirr.corebank.aml.application.CaseworkNotes;
import io.github.egeozdemirr.corebank.aml.application.Dismissals;
import io.github.egeozdemirr.corebank.aml.application.Page;
import io.github.egeozdemirr.corebank.aml.application.PageQuery;
import io.github.egeozdemirr.corebank.aml.application.PartyNames;
import io.github.egeozdemirr.corebank.aml.application.ReviewSample;
import io.github.egeozdemirr.corebank.aml.application.SanctionsRepeats;
import io.github.egeozdemirr.corebank.aml.application.TriagedAlerts;
import io.github.egeozdemirr.corebank.aml.domain.alert.AccountId;
import io.github.egeozdemirr.corebank.aml.domain.alert.AlertId;
import io.github.egeozdemirr.corebank.aml.domain.alert.TransferId;
import io.github.egeozdemirr.corebank.aml.domain.casework.AlertStatus;
import io.github.egeozdemirr.corebank.aml.domain.casework.AmlCase;
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseChange;
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseId;
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseStatus;
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseStep;
import io.github.egeozdemirr.corebank.aml.domain.casework.DataReveal;
import io.github.egeozdemirr.corebank.aml.domain.casework.Dismissal;
import io.github.egeozdemirr.corebank.aml.domain.casework.StepNote;
import io.github.egeozdemirr.corebank.aml.domain.casework.TriagedAlert;
import io.github.egeozdemirr.corebank.aml.domain.party.AlertPartyState;
import io.github.egeozdemirr.corebank.aml.domain.party.AlertedParties;
import io.github.egeozdemirr.corebank.aml.domain.party.PartyDetails;
import io.github.egeozdemirr.corebank.aml.domain.party.PartyName;
import io.github.egeozdemirr.corebank.aml.domain.risk.CustomerId;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.MatchGroupingKey;
import io.github.egeozdemirr.corebank.aml.domain.staff.JustificationNote;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** Every port of triage and cases in memory, with every announced event. */
public final class InMemoryCasework implements TriagedAlerts, Dismissals, Cases, CaseRecord, SanctionsRepeats,
        CaseworkEvents, ReviewSample, AlertedPartyReader, CaseworkNotes, PartyNames {

    private final Map<AlertId, TriagedAlert> alerts = new LinkedHashMap<>();
    private final Map<CaseId, AmlCase> cases = new LinkedHashMap<>();
    private final Map<CaseId, List<CaseStep>> steps = new LinkedHashMap<>();
    private final List<JustificationNote> notes = new ArrayList<>();
    private final List<Dismissal> decisions = new ArrayList<>();
    private final List<CaseChange> changes = new ArrayList<>();
    private final Map<TransferId, AlertedParties> parties = new LinkedHashMap<>();
    private final Map<AccountId, PartyName> holders = new LinkedHashMap<>();
    private final Map<AlertId, JustificationNote> dismissalNotes = new LinkedHashMap<>();
    private final Map<CaseId, List<StepNote>> stepNotes = new LinkedHashMap<>();
    private final List<DataReveal> reveals = new ArrayList<>();
    private boolean nextIsSampled;

    public void clear() {
        alerts.clear();
        cases.clear();
        steps.clear();
        notes.clear();
        decisions.clear();
        changes.clear();
        parties.clear();
        holders.clear();
        dismissalNotes.clear();
        stepNotes.clear();
        reveals.clear();
        nextIsSampled = false;
    }

    public AlertId store(TriagedAlert alert) {
        alerts.put(alert.id(), alert);
        return alert.id();
    }

    public void sampleNext(boolean sampled) {
        nextIsSampled = sampled;
    }

    public List<JustificationNote> notes() {
        return List.copyOf(notes);
    }

    public List<Dismissal> decisions() {
        return List.copyOf(decisions);
    }

    public List<CaseChange> changes() {
        return List.copyOf(changes);
    }

    public List<DataReveal> reveals() {
        return List.copyOf(reveals);
    }

    public void keepParties(AlertedParties known) {
        parties.put(known.transfer(), known);
    }

    public AlertStatus statusOf(AlertId id) {
        return alerts.get(id).status();
    }

    @Override
    public Optional<TriagedAlert> find(AlertId id) {
        return Optional.ofNullable(alerts.get(id));
    }

    @Override
    public Optional<TriagedAlert> findForChange(AlertId id) {
        return find(id);
    }

    @Override
    public List<TriagedAlert> examinedIn(CaseId id) {
        return alerts.values().stream().filter(alert -> alert.inCase().filter(id::equals).isPresent()).toList();
    }

    @Override
    public Page<TriagedAlert> undecidedOfHolderOf(AccountId account, PageQuery page) {
        Optional<CustomerId> holder = alerts.values().stream()
                .filter(alert -> alert.alert().accountId().equals(account))
                .flatMap(alert -> alert.customer().stream()).findFirst();
        return page(alerts.values(), alert -> alert.status() == AlertStatus.NEW
                && (alert.alert().accountId().equals(account)
                    || holder.isPresent() && holder.equals(alert.customer())), page);
    }

    @Override
    public Page<TriagedAlert> withStatus(AlertStatus status, PageQuery page) {
        return page(alerts.values(), alert -> alert.status() == status, page);
    }

    @Override
    public Page<TriagedAlert> awaitingReview(PageQuery page) {
        return page(alerts.values(), alert -> alert.dismissal()
                .filter(dismissal -> dismissal.sampled() && dismissal.review().isEmpty()).isPresent(), page);
    }

    @Override
    public void add(Dismissal dismissal, JustificationNote note) {
        notes.add(note);
        dismissalNotes.put(dismissal.alert(), note);
        addReview(dismissal);
    }

    @Override
    public void addReview(Dismissal reviewed) {
        alerts.computeIfPresent(reviewed.alert(), (id, alert) -> new TriagedAlert(alert.alert(), alert.customer(),
                alert.match(),
                Optional.of(reviewed), alert.inCase()));
    }

    @Override
    public Optional<AmlCase> find(CaseId id) {
        return Optional.ofNullable(cases.get(id));
    }

    @Override
    public Optional<AmlCase> findForChange(CaseId id) {
        return find(id);
    }

    @Override
    public Page<AmlCase> withStatus(CaseStatus status, PageQuery page) {
        return page(cases.values(), found -> found.status() == status, page);
    }

    @Override
    public List<CaseStep> stepsOf(CaseId id) {
        return List.copyOf(steps.getOrDefault(id, List.of()));
    }

    @Override
    public void add(CaseChange change, Optional<JustificationNote> note) {
        CaseId id = change.after().id();
        cases.put(id, change.after());
        steps.computeIfAbsent(id, first -> new ArrayList<>()).add(change.step());
        note.ifPresent(written -> {
            notes.add(written);
            stepNotes.computeIfAbsent(id, first -> new ArrayList<>())
                    .add(new StepNote(change.step().number(), written));
        });
        change.step().alerts().forEach(joining -> alerts.computeIfPresent(joining, (alertId, alert) ->
                new TriagedAlert(alert.alert(), alert.customer(), alert.match(), alert.dismissal(), Optional.of(id))));
    }

    @Override
    public void lock(MatchGroupingKey match) {
        // One thread: nothing to wait for. CaseworkIT shows the lock against a real database.
    }

    @Override
    public List<AlertId> outsideCases(MatchGroupingKey match) {
        return onMatch(match).filter(alert -> alert.inCase().isEmpty()).map(TriagedAlert::id).toList();
    }

    @Override
    public Optional<CaseId> unclosedCaseOf(MatchGroupingKey match) {
        return onMatch(match).flatMap(alert -> alert.inCase().stream())
                .filter(id -> cases.get(id).status() != CaseStatus.CLOSED).findFirst();
    }

    @Override
    public void decided(Dismissal dismissal) {
        decisions.add(dismissal);
    }

    @Override
    public void changed(CaseChange change) {
        changes.add(change);
    }

    @Override
    public void revealed(DataReveal reveal) {
        reveals.add(reveal);
    }

    @Override
    public List<AlertedParties> ofAlert(AlertId alert) {
        return alerts.get(alert).alert().transfers().stream().map(this::partiesOf).toList();
    }

    @Override
    public List<AlertedParties> partiesExaminedIn(CaseId caseId) {
        return examinedIn(caseId).stream().flatMap(alert -> alert.alert().transfers().stream()).distinct()
                .map(this::partiesOf).toList();
    }

    @Override
    public Optional<AlertedParties> inCase(CaseId caseId, TransferId transfer) {
        return alerts.values().stream().filter(alert -> alert.inCase().filter(caseId::equals).isPresent())
                .filter(alert -> alert.alert().transfers().contains(transfer)).findFirst()
                .map(alert -> partiesOf(transfer));
    }

    @Override
    public Optional<JustificationNote> ofDismissal(AlertId alert) {
        return Optional.ofNullable(dismissalNotes.get(alert));
    }

    @Override
    public List<StepNote> ofCase(CaseId id) {
        return List.copyOf(stepNotes.getOrDefault(id, List.of()));
    }

    public void holdBy(AccountId account, PartyName holder) {
        holders.put(account, holder);
    }

    @Override
    public Set<PartyName> ofPartiesOf(AlertId alert) {
        return namesIn(List.of(alerts.get(alert)));
    }

    @Override
    public Set<PartyName> ofPartiesOf(CaseId examined) {
        return namesIn(examinedIn(examined));
    }

    private Set<PartyName> namesIn(List<TriagedAlert> examined) {
        Stream<PartyName> beneficiaries = examined.stream().flatMap(alert -> alert.alert().transfers().stream())
                .flatMap(transfer -> partiesOf(transfer).parties().stream()).map(PartyDetails::beneficiaryName);
        Stream<PartyName> accountHolders = examined.stream()
                .flatMap(alert -> Optional.ofNullable(holders.get(alert.alert().accountId())).stream());
        return Stream.concat(beneficiaries, accountHolders).collect(Collectors.toSet());
    }

    private AlertedParties partiesOf(TransferId transfer) {
        return parties.getOrDefault(transfer, AlertedParties.without(transfer, AlertPartyState.PENDING));
    }

    @Override
    public boolean drawNext() {
        return nextIsSampled;
    }

    private Stream<TriagedAlert> onMatch(MatchGroupingKey match) {
        return alerts.values().stream().filter(alert -> alert.groupingKey().filter(match::equals).isPresent());
    }

    private static <T> Page<T> page(Collection<T> all, Predicate<T> condition, PageQuery query) {
        List<T> matching = all.stream().filter(condition).toList();
        return new Page<>(matching.stream().skip(query.offset()).limit(query.size()).toList(), query,
                matching.size());
    }
}
