package io.github.egeozdemirr.corebank.aml.domain.detection;

import io.github.egeozdemirr.corebank.aml.domain.rule.DormantAccountParameters;
import io.github.egeozdemirr.corebank.aml.domain.rule.NewAccountParameters;
import io.github.egeozdemirr.corebank.aml.domain.rule.PassThroughParameters;
import io.github.egeozdemirr.corebank.aml.domain.rule.RoundTripParameters;
import io.github.egeozdemirr.corebank.aml.domain.rule.RuleDefinition;
import io.github.egeozdemirr.corebank.aml.domain.rule.RuleSet;
import io.github.egeozdemirr.corebank.aml.domain.rule.SanctionsScreeningParameters;
import io.github.egeozdemirr.corebank.aml.domain.rule.StructuringParameters;
import java.util.List;

/**
 * The list of rules: each rule version in force becomes its rule (ADR-0028). A new rule adds its parameter type to
 * {@code RuleParameters} and a line here; the compiler then refuses a parameter type without a rule. R05, sanctions
 * screening, judges a name at a time, not an account's history, so it is screened apart ({@code PartyScreening},
 * ADR-0031) and left out here.
 */
public final class TransactionRules {

    private TransactionRules() {
    }

    public static List<TransactionRule> inForce(RuleSet rules) {
        return rules.definitions().stream()
                .filter(definition -> !(definition.parameters() instanceof SanctionsScreeningParameters))
                .map(TransactionRules::of)
                .toList();
    }

    public static TransactionRule of(RuleDefinition definition) {
        return switch (definition.parameters()) {
            case StructuringParameters structuring -> new StructuringRule(definition, structuring);
            case PassThroughParameters passThrough -> new PassThroughRule(definition, passThrough);
            case DormantAccountParameters dormantAccount -> new DormantAccountRule(definition, dormantAccount);
            case NewAccountParameters newAccount -> new NewAccountRule(definition, newAccount);
            case RoundTripParameters roundTrip -> new RoundTripRule(definition, roundTrip);
            case SanctionsScreeningParameters screening -> throw new IllegalArgumentException(
                    screening.ruleId() + " screens names one at a time; it judges no account's history");
        };
    }
}
