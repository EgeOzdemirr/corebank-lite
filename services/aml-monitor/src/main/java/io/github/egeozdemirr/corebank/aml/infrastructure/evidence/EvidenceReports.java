package io.github.egeozdemirr.corebank.aml.infrastructure.evidence;

import io.github.egeozdemirr.corebank.aml.domain.alert.Alert;
import io.github.egeozdemirr.corebank.aml.domain.casework.AmlCase;
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseReason;
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseStep;
import io.github.egeozdemirr.corebank.aml.domain.casework.ClosureProposal;
import io.github.egeozdemirr.corebank.aml.domain.casework.ReportDraft.ReportedAlert;
import io.github.egeozdemirr.corebank.aml.domain.casework.ReportDraft;
import io.github.egeozdemirr.corebank.aml.domain.casework.TriagedAlert;
import io.github.egeozdemirr.corebank.aml.domain.evidence.CaseEvidence;
import io.github.egeozdemirr.corebank.aml.domain.rule.RegisteredRuleVersion;
import io.github.egeozdemirr.corebank.evidence.PackFile;
import io.github.egeozdemirr.corebank.evidence.PdfReport;
import java.util.List;

/**
 * The case record for a person to read, and the draft of a suspicious transaction report if the case ended in one. The
 * tables beside them hold the same facts for a program.
 */
final class EvidenceReports {

    private static final String ENCRYPTED = "The notes are in " + EncryptedFiles.NOTES + ", the names and IBANs in "
            + EncryptedFiles.PARTIES + ". Each file opens with a key of its own only, which is destroyed when the"
            + " retention period of the file ends.";

    private EvidenceReports() {
    }

    static PackFile caseReport(CaseEvidence evidence) {
        PdfReport report = new PdfReport().heading("Case evidence").line(ENCRYPTED);
        conclusion(report, evidence);
        report.heading("Record");
        evidence.steps().forEach(step -> addStep(report, step));
        addAlerts(report, evidence.alerts());
        report.heading("Rule versions");
        evidence.rules().forEach(rule -> addRule(report, rule));
        return report.as("report.pdf", evidence.approval().at());
    }

    static PackFile reportDraft(CaseEvidence evidence) {
        ReportDraft draft = new ReportDraft(evidence.closedCase(), evidence.alerts().stream()
                .map(alert -> new ReportedAlert(alert, List.of())).toList());
        PdfReport report = new PdfReport().heading("Suspicious transaction report")
                .line(ReportDraft.NOTICE).line(ENCRYPTED);
        conclusion(report, evidence);
        report.fact("Activity", draft.activityFrom() + " to " + draft.activityUntil());
        addAlerts(report, evidence.alerts());
        return report.as("report-draft.pdf", evidence.approval().at());
    }

    private static void conclusion(PdfReport report, CaseEvidence evidence) {
        AmlCase closed = evidence.closedCase();
        ClosureProposal conclusion = evidence.conclusion();
        report.heading("Conclusion")
                .fact("Case", closed.id() + ", version " + closed.version())
                .fact("Customer", closed.customer().map(Object::toString).orElse("not known"))
                .fact("Outcome", conclusion.outcome() + ", " + conclusion.reason())
                .fact("Proposed", conclusion.proposed().at() + " by " + conclusion.proposed().by().value())
                .fact("Approved", evidence.approval().at() + " by " + evidence.approval().by().value());
    }

    private static void addStep(PdfReport report, CaseStep step) {
        report.line("%d. %s %s by %s%s".formatted(step.number(), step.at(), step.action(), step.actor().value(),
                step.reason().map(CaseReason::name).map(reason -> ", " + reason).orElse("")));
        step.alerts().forEach(alert -> report.line("    alert " + alert));
    }

    private static void addAlerts(PdfReport report, List<TriagedAlert> alerts) {
        report.heading("Alerts");
        alerts.forEach(triaged -> {
            Alert alert = triaged.alert();
            report.line("%s: %s, detected %s".formatted(alert.alertId(), alert.rule(), alert.detectedAt()))
                    .line("    account " + alert.accountId())
                    .line("    activity %s to %s".formatted(alert.window().from(), alert.window().until()))
                    .line("    transfers %d, total %s, threshold %s, score %s".formatted(alert.transferCount(),
                            alert.totalAmount(), alert.thresholdAmount(), alert.score().value().toPlainString()));
            triaged.match().ifPresent(match -> report.line("    list %s, entry %s, similarity %s".formatted(
                    match.source(), match.entry().value(), match.similarity().value().toPlainString())));
            alert.transfers().forEach(transfer -> report.line("    transfer " + transfer));
        });
    }

    private static void addRule(PdfReport report, RegisteredRuleVersion rule) {
        report.line(rule.reference() + ", parameter digest " + rule.digest());
        rule.parameters().lines().forEach(parameter -> report.line("    " + parameter));
    }
}
