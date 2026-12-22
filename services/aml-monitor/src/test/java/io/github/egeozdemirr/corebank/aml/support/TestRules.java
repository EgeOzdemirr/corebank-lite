package io.github.egeozdemirr.corebank.aml.support;

import io.github.egeozdemirr.corebank.aml.domain.rule.DormantAccountParameters;
import io.github.egeozdemirr.corebank.aml.domain.rule.Money;
import io.github.egeozdemirr.corebank.aml.domain.rule.NewAccountParameters;
import io.github.egeozdemirr.corebank.aml.domain.rule.PassThroughParameters;
import io.github.egeozdemirr.corebank.aml.domain.rule.RoundTripParameters;
import io.github.egeozdemirr.corebank.aml.domain.rule.Ratio;
import io.github.egeozdemirr.corebank.aml.domain.rule.RuleDefinition;
import io.github.egeozdemirr.corebank.aml.domain.rule.RuleSet;
import io.github.egeozdemirr.corebank.aml.domain.rule.RuleVersion;
import io.github.egeozdemirr.corebank.aml.domain.rule.RuleWeight;
import io.github.egeozdemirr.corebank.aml.domain.rule.RulesLock;
import io.github.egeozdemirr.corebank.aml.domain.rule.SanctionsScreeningParameters;
import io.github.egeozdemirr.corebank.aml.domain.rule.StructuringParameters;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.MatchThreshold;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.Currency;
import java.util.List;
import java.util.stream.Collectors;

/** Rule definitions for tests, independent of aml-rules.yml. */
public final class TestRules {

    public static final Currency LIRA = Currency.getInstance("TRY");

    private TestRules() {
    }

    public static Money lira(String amount) {
        return new Money(new BigDecimal(amount), LIRA);
    }

    public static Ratio ratio(String value) {
        return new Ratio(new BigDecimal(value));
    }

    public static RuleDefinition structuring(int version, String weight) {
        return new RuleDefinition(new RuleVersion(version), new RuleWeight(new BigDecimal(weight)),
                new StructuringParameters(lira("50000"), ratio("0.9"), ratio("1"), Duration.ofHours(24), 3));
    }

    public static RuleDefinition passThrough(int version) {
        return new RuleDefinition(new RuleVersion(version), new RuleWeight(new BigDecimal("1.50")),
                new PassThroughParameters(Duration.ofHours(24), ratio("0.9"), lira("25000")));
    }

    /** The rules as aml-rules.yml's first versions hold them. */
    public static RuleSet firstVersions() {
        return ruleSet(structuring(1, "1.00"), passThrough(1), dormantAccount(1), newAccount(1),
                sanctionsScreening(1), roundTrip(1));
    }

    public static RuleDefinition roundTrip(int version) {
        return new RuleDefinition(new RuleVersion(version), new RuleWeight(new BigDecimal("1.50")),
                new RoundTripParameters(Duration.ofHours(72), ratio("0.8"), lira("25000")));
    }

    /** R05 with the calibrated threshold (ADR-0031). */
    public static RuleDefinition sanctionsScreening(int version) {
        return new RuleDefinition(new RuleVersion(version), new RuleWeight(new BigDecimal("2.00")),
                new SanctionsScreeningParameters(new MatchThreshold(new BigDecimal("0.85"))));
    }

    public static RuleDefinition newAccount(int version) {
        return new RuleDefinition(new RuleVersion(version), new RuleWeight(BigDecimal.ONE),
                new NewAccountParameters(Duration.ofDays(7), lira("35000")));
    }

    public static RuleDefinition dormantAccount(int version) {
        return new RuleDefinition(new RuleVersion(version), new RuleWeight(BigDecimal.ONE),
                new DormantAccountParameters(Duration.ofDays(90), lira("35000")));
    }

    public static RuleSet ruleSet(RuleDefinition... definitions) {
        return new RuleSet(List.of(definitions));
    }

    /** A lock that holds exactly the given definitions as they are. */
    public static RulesLock lockOf(RuleDefinition... definitions) {
        return new RulesLock(List.of(definitions).stream()
                .collect(Collectors.toMap(RuleDefinition::reference, RuleDefinition::digest,
                        (first, second) -> first)));
    }
}
