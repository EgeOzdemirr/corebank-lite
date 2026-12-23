package io.github.egeozdemirr.corebank.aml.application;

import io.github.egeozdemirr.corebank.aml.domain.casework.AmlCase;
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseId;
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseRefusedException;
import io.github.egeozdemirr.corebank.aml.domain.casework.TriagedAlert;
import io.github.egeozdemirr.corebank.aml.domain.evidence.CaseEvidence;
import io.github.egeozdemirr.corebank.aml.domain.evidence.EvidencePack;
import io.github.egeozdemirr.corebank.aml.domain.rule.RegisteredRuleVersion;
import io.github.egeozdemirr.corebank.aml.domain.rule.RuleReference;
import java.util.Comparator;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Keeps the evidence of every closed case (ADR-0034). The pack is made in the transaction that closes the case: there
 * is no closed case without one, and nobody chooses which cases get one.
 */
@Service
public class KeepEvidenceService {

    private final Cases cases;
    private final TriagedAlerts alerts;
    private final RuleVersionStore rules;
    private final EvidencePackFormat format;
    private final EvidencePacks packs;
    private final EvidenceEvents events;

    public KeepEvidenceService(Cases cases, TriagedAlerts alerts, RuleVersionStore rules, EvidencePackFormat format,
                               EvidencePacks packs, EvidenceEvents events) {
        this.cases = cases;
        this.alerts = alerts;
        this.rules = rules;
        this.format = format;
        this.packs = packs;
        this.events = events;
    }

    /** Called in the transaction that stores the closure. */
    @Transactional
    public void keep(AmlCase closed) {
        List<TriagedAlert> examined = alerts.examinedIn(closed.id());
        EvidencePack pack = format.pack(new CaseEvidence(closed, cases.stepsOf(closed.id()), examined,
                versionsOf(examined)));
        packs.add(pack);
        events.generated(pack);
    }

    @Transactional(readOnly = true)
    public EvidencePack packOf(CaseId id) {
        return packs.find(id).orElseThrow(CaseRefusedException::noEvidencePack);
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
