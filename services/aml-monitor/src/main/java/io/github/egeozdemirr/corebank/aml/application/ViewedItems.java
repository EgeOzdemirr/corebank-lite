package io.github.egeozdemirr.corebank.aml.application;

import io.github.egeozdemirr.corebank.aml.domain.alert.AccountId;
import io.github.egeozdemirr.corebank.aml.domain.alert.AlertId;
import io.github.egeozdemirr.corebank.aml.domain.casework.AmlCase;
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseId;
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseStep;
import io.github.egeozdemirr.corebank.aml.domain.casework.ReportDraft;
import io.github.egeozdemirr.corebank.aml.domain.casework.ReportDraft.ReportedAlert;
import io.github.egeozdemirr.corebank.aml.domain.casework.TriagedAlert;
import io.github.egeozdemirr.corebank.aml.domain.evidence.EvidencePack;
import io.github.egeozdemirr.corebank.aml.domain.risk.CustomerId;
import io.github.egeozdemirr.corebank.aml.domain.risk.RiskScore;
import io.github.egeozdemirr.corebank.aml.domain.whitelist.WhitelistEntry;
import io.github.egeozdemirr.corebank.aml.domain.whitelist.WhitelistEntryId;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * What somebody was shown (ADR-0038): identifiers only, nothing of what the answer held.
 *
 * @param customers those of the accounts, as far as they are known
 */
public record ViewedItems(Resource resource, List<AlertId> alerts, List<CaseId> cases, List<AccountId> accounts,
                          List<CustomerId> customers, List<WhitelistEntryId> whitelistEntries) {

    public ViewedItems {
        Objects.requireNonNull(resource, "resource");
        alerts = List.copyOf(new LinkedHashSet<>(alerts));
        cases = List.copyOf(new LinkedHashSet<>(cases));
        accounts = List.copyOf(new LinkedHashSet<>(accounts));
        customers = List.copyOf(new LinkedHashSet<>(customers));
        whitelistEntries = List.copyOf(whitelistEntries);
    }

    static ViewedItems of(TriagedAlert alert) {
        return ofAlerts(Resource.ALERT, List.of(alert));
    }

    /** A page of alerts, with the cases they are in. */
    static ViewedItems ofAlerts(Resource resource, List<TriagedAlert> alerts) {
        return new ViewedItems(resource, idsOf(alerts), alerts.stream().map(TriagedAlert::inCase)
                .flatMap(Optional::stream).toList(), accountsOf(alerts), customersOf(alerts), List.of());
    }

    static ViewedItems ofCases(List<AmlCase> page) {
        return new ViewedItems(Resource.CASE_LIST, List.of(), page.stream().map(AmlCase::id).toList(),
                page.stream().map(AmlCase::account).toList(),
                page.stream().map(AmlCase::customer).flatMap(Optional::stream).toList(), List.of());
    }

    static ViewedItems ofCaseFile(AmlCase amlCase, List<CaseStep> steps) {
        return ofCase(Resource.CASE, amlCase, steps.stream().map(CaseStep::alerts).flatMap(List::stream).toList(),
                List.of());
    }

    static ViewedItems ofUndecided(AmlCase amlCase, List<TriagedAlert> page) {
        return ofCase(Resource.UNDECIDED_ALERT_LIST, amlCase, idsOf(page), accountsOf(page));
    }

    static ViewedItems of(ReportDraft draft) {
        List<TriagedAlert> alerts = draft.alerts().stream().map(ReportedAlert::alert).toList();
        return ofCase(Resource.REPORT_DRAFT, draft.reported(), idsOf(alerts), accountsOf(alerts));
    }

    static ViewedItems of(EvidencePack pack) {
        return new ViewedItems(Resource.EVIDENCE_PACK, List.of(), List.of(pack.caseId()), List.of(pack.account()),
                List.of(), List.of());
    }

    static ViewedItems of(RiskScore score) {
        return new ViewedItems(Resource.RISK_SCORE, score.contributions().stream()
                .map(contribution -> contribution.alert().alertId()).toList(), List.of(), List.of(),
                List.of(score.customer()), List.of());
    }

    static ViewedItems ofWhitelist(Resource resource, List<WhitelistEntry> entries) {
        return new ViewedItems(resource, entries.stream().map(entry -> entry.subject().alert()).toList(), List.of(),
                entries.stream().map(entry -> entry.subject().match().account()).toList(), List.of(),
                entries.stream().map(WhitelistEntry::id).toList());
    }

    private static ViewedItems ofCase(Resource resource, AmlCase amlCase, List<AlertId> alerts,
                                      List<AccountId> accounts) {
        return new ViewedItems(resource, alerts, List.of(amlCase.id()),
                Stream.concat(Stream.of(amlCase.account()), accounts.stream()).toList(),
                amlCase.customer().stream().toList(), List.of());
    }

    private static List<AlertId> idsOf(List<TriagedAlert> alerts) {
        return alerts.stream().map(TriagedAlert::id).toList();
    }

    private static List<AccountId> accountsOf(List<TriagedAlert> alerts) {
        return alerts.stream().map(alert -> alert.alert().accountId()).toList();
    }

    private static List<CustomerId> customersOf(List<TriagedAlert> alerts) {
        return alerts.stream().map(TriagedAlert::customer).flatMap(Optional::stream).toList();
    }

    /** The names are part of the published event. */
    public enum Resource {
        ALERT_LIST, ALERT, DISMISSAL_REVIEW_LIST, CASE_LIST, CASE, UNDECIDED_ALERT_LIST, REPORT_DRAFT, EVIDENCE_PACK,
        RISK_SCORE, WHITELIST, WHITELIST_ENTRY
    }
}
