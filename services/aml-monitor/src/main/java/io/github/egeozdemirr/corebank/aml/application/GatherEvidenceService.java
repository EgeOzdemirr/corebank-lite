package io.github.egeozdemirr.corebank.aml.application;

import io.github.egeozdemirr.corebank.aml.domain.casework.AmlCase;
import io.github.egeozdemirr.corebank.aml.domain.casework.TriagedAlert;
import io.github.egeozdemirr.corebank.aml.domain.evidence.CaseEvidence;
import io.github.egeozdemirr.corebank.aml.domain.evidence.ConfidentialEvidence;
import io.github.egeozdemirr.corebank.aml.domain.rule.RegisteredRuleVersion;
import io.github.egeozdemirr.corebank.aml.domain.rule.RuleReference;
import java.util.Comparator;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Reads everything the evidence of a closed case consists of (ADR-0034). */
@Service
public class GatherEvidenceService {

    private final Cases cases;
    private final TriagedAlerts alerts;
    private final RuleVersionStore rules;
    private final CaseworkNotes notes;
    private final AlertedPartyReader parties;

    public GatherEvidenceService(Cases cases, TriagedAlerts alerts, RuleVersionStore rules, CaseworkNotes notes,
                                 AlertedPartyReader parties) {
        this.cases = cases;
        this.alerts = alerts;
        this.rules = rules;
        this.notes = notes;
        this.parties = parties;
    }

    /** Called in the transaction that stores the closure. */
    @Transactional
    public CaseEvidence of(AmlCase closed) {
        List<TriagedAlert> examined = alerts.examinedIn(closed.id());
        return new CaseEvidence(closed, cases.stepsOf(closed.id()), examined, versionsOf(examined),
                new ConfidentialEvidence(notes.ofCase(closed.id()), parties.partiesExaminedIn(closed.id())));
    }

    private List<RegisteredRuleVersion> versionsOf(List<TriagedAlert> examined) {
        return examined.stream().map(alert -> alert.alert().rule()).distinct()
                .sorted(Comparator.comparing((RuleReference rule) -> rule.ruleId().value())
                        .thenComparing(rule -> rule.version().number()))
                .map(this::registered).toList();
    }

    private RegisteredRuleVersion registered(RuleReference rule) {
        return rules.find(rule).orElseThrow(() -> new RuleVersionNotRegisteredException(rule));
    }
}
