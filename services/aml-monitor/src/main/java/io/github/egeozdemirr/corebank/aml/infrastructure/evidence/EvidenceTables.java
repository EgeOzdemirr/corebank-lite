package io.github.egeozdemirr.corebank.aml.infrastructure.evidence;

import io.github.egeozdemirr.corebank.aml.domain.alert.Alert;
import io.github.egeozdemirr.corebank.aml.domain.casework.AmlCase;
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseReason;
import io.github.egeozdemirr.corebank.aml.domain.casework.ClosureProposal;
import io.github.egeozdemirr.corebank.aml.domain.casework.TriagedAlert;
import io.github.egeozdemirr.corebank.aml.domain.evidence.CaseEvidence;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.SanctionsMatch;
import io.github.egeozdemirr.corebank.aml.domain.staff.StaffId;
import io.github.egeozdemirr.corebank.evidence.CsvTable;
import io.github.egeozdemirr.corebank.evidence.PackFile;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

/** The case record as tables. Ids, codes, amounts and times only; a missing value is an empty cell. */
final class EvidenceTables {

    private static final String CASE_ID = "case_id";
    private static final String ALERT_ID = "alert_id";

    private EvidenceTables() {
    }

    static List<PackFile> of(CaseEvidence evidence) {
        return List.of(caseTable(evidence), steps(evidence), alerts(evidence), triggers(evidence), rules(evidence));
    }

    private static PackFile caseTable(CaseEvidence evidence) {
        AmlCase closed = evidence.closedCase();
        ClosureProposal conclusion = evidence.conclusion();
        return new CsvTable(CASE_ID, "version", "account_id", "customer_id", "status", "opened_by", "opened_at",
                "assigned_to", "outcome", "reason_code", "proposed_by", "proposed_at", "approved_by", "approved_at")
                .row(closed.id(), closed.version(), closed.account(), orEmpty(closed.customer()), closed.status(),
                        closed.opened().by().value(), closed.opened().at(),
                        orEmpty(closed.assignee(), StaffId::value), conclusion.outcome(), conclusion.reason(),
                        conclusion.proposed().by().value(), conclusion.proposed().at(),
                        evidence.approval().by().value(), evidence.approval().at())
                .as("case.csv");
    }

    /** A step's alerts are separated by spaces. */
    private static PackFile steps(CaseEvidence evidence) {
        CsvTable table = new CsvTable("number", "action", "actor", "occurred_at", "reason_code", "alert_ids");
        evidence.steps().forEach(step -> table.row(step.number(), step.action(), step.actor().value(), step.at(),
                orEmpty(step.reason(), CaseReason::name),
                step.alerts().stream().map(Object::toString).collect(Collectors.joining(" "))));
        return table.as("steps.csv");
    }

    private static PackFile alerts(CaseEvidence evidence) {
        CsvTable table = new CsvTable(ALERT_ID, "rule_id", "rule_version", "parameter_digest", "account_id",
                "window_from", "window_until", "transfer_count", "total_amount", "threshold_amount", "currency",
                "score", "detected_at", "list_source", "list_version_id", "list_entry_id", "similarity");
        evidence.alerts().forEach(triaged -> addAlert(table, triaged));
        return table.as("alerts.csv");
    }

    private static void addAlert(CsvTable table, TriagedAlert triaged) {
        Alert alert = triaged.alert();
        Optional<SanctionsMatch> match = triaged.match();
        table.row(alert.alertId(), alert.rule().ruleId().value(), alert.rule().version().number(),
                alert.parameterDigest(), alert.accountId(), alert.window().from(), alert.window().until(),
                alert.transferCount(), alert.totalAmount().amount().toPlainString(),
                alert.thresholdAmount().amount().toPlainString(), alert.totalAmount().currency().getCurrencyCode(),
                alert.score().value().toPlainString(), alert.detectedAt(), orEmpty(match, SanctionsMatch::source),
                orEmpty(match, matched -> matched.listVersion().value()),
                orEmpty(match, matched -> matched.entry().value()),
                orEmpty(match, matched -> matched.similarity().value().toPlainString()));
    }

    /** What raised each alert: the event ids are those of the audit trail, the transfer ids those of the bank. */
    private static PackFile triggers(CaseEvidence evidence) {
        CsvTable table = new CsvTable(ALERT_ID, "kind", "id");
        evidence.alerts().stream().map(TriagedAlert::alert).forEach(alert -> {
            alert.triggeringEvents().forEach(event -> table.row(alert.alertId(), "EVENT", event));
            alert.transfers().forEach(transfer -> table.row(alert.alertId(), "TRANSFER", transfer));
        });
        return table.as("alert-triggers.csv");
    }

    private static PackFile rules(CaseEvidence evidence) {
        CsvTable table = new CsvTable("rule_id", "version", "weight", "parameters", "parameter_digest",
                "registered_at");
        evidence.rules().forEach(rule -> table.row(rule.reference().ruleId().value(),
                rule.reference().version().number(), rule.weight().value().toPlainString(), rule.parameters(),
                rule.digest(), rule.registeredAt()));
        return table.as("rule-versions.csv");
    }

    private static Object orEmpty(Optional<?> value) {
        return orEmpty(value, Function.identity());
    }

    private static <T> Object orEmpty(Optional<T> value, Function<? super T, ?> toCell) {
        return value.<Object>map(toCell).orElse("");
    }
}
