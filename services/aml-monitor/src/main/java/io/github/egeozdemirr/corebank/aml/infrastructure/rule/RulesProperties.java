package io.github.egeozdemirr.corebank.aml.infrastructure.rule;

import io.github.egeozdemirr.corebank.aml.domain.rule.DormantAccountParameters;
import io.github.egeozdemirr.corebank.aml.domain.rule.Money;
import io.github.egeozdemirr.corebank.aml.domain.rule.NewAccountParameters;
import io.github.egeozdemirr.corebank.aml.domain.rule.PassThroughParameters;
import io.github.egeozdemirr.corebank.aml.domain.rule.Ratio;
import io.github.egeozdemirr.corebank.aml.domain.rule.RoundTripParameters;
import io.github.egeozdemirr.corebank.aml.domain.rule.RuleDefinition;
import io.github.egeozdemirr.corebank.aml.domain.rule.RuleParameters;
import io.github.egeozdemirr.corebank.aml.domain.rule.RuleSet;
import io.github.egeozdemirr.corebank.aml.domain.rule.RuleVersion;
import io.github.egeozdemirr.corebank.aml.domain.rule.RuleWeight;
import io.github.egeozdemirr.corebank.aml.domain.rule.SanctionsScreeningParameters;
import io.github.egeozdemirr.corebank.aml.domain.rule.StructuringParameters;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.MatchThreshold;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.Currency;
import java.util.List;
import java.util.Objects;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * {@code corebank.aml.rules} from aml-rules.yml: one version of each rule, with its weight and parameters. A missing or
 * invalid value stops the start, as the domain's value objects refuse it (ADR-0028).
 */
@ConfigurationProperties("corebank.aml.rules")
public record RulesProperties(
        Currency currency, Structuring structuring, PassThrough passThrough, DormantAccount dormantAccount,
        NewAccount newAccount, RoundTrip roundTrip, SanctionsScreening sanctionsScreening) {

    public RulesProperties {
        Objects.requireNonNull(currency, "corebank.aml.rules.currency");
        Objects.requireNonNull(structuring, "corebank.aml.rules.structuring");
        Objects.requireNonNull(passThrough, "corebank.aml.rules.pass-through");
        Objects.requireNonNull(dormantAccount, "corebank.aml.rules.dormant-account");
        Objects.requireNonNull(newAccount, "corebank.aml.rules.new-account");
        Objects.requireNonNull(roundTrip, "corebank.aml.rules.round-trip");
        Objects.requireNonNull(sanctionsScreening, "corebank.aml.rules.sanctions-screening");
    }

    public RuleSet toRuleSet() {
        return new RuleSet(List.of(structuringDefinition(), passThroughDefinition(), dormantAccountDefinition(),
                newAccountDefinition(), sanctionsScreeningDefinition(), roundTripDefinition()));
    }

    private RuleDefinition structuringDefinition() {
        return definition(structuring.version(), structuring.weight(), new StructuringParameters(
                money(structuring.threshold()), ratio(structuring.bandFrom()), ratio(structuring.bandUntil()),
                structuring.window(), structuring.minimumTransfers()));
    }

    private RuleDefinition passThroughDefinition() {
        return definition(passThrough.version(), passThrough.weight(), new PassThroughParameters(
                passThrough.window(), ratio(passThrough.minimumOutgoingShare()), money(passThrough.minimumIncoming())));
    }

    private RuleDefinition dormantAccountDefinition() {
        return definition(dormantAccount.version(), dormantAccount.weight(), new DormantAccountParameters(
                dormantAccount.quietPeriod(), money(dormantAccount.minimumAmount())));
    }

    private RuleDefinition newAccountDefinition() {
        return definition(newAccount.version(), newAccount.weight(), new NewAccountParameters(
                newAccount.periodAfterOpening(), money(newAccount.minimumAmount())));
    }

    private RuleDefinition roundTripDefinition() {
        return definition(roundTrip.version(), roundTrip.weight(), new RoundTripParameters(
                roundTrip.window(), ratio(roundTrip.minimumReturnedShare()), money(roundTrip.minimumAmount())));
    }

    private RuleDefinition sanctionsScreeningDefinition() {
        return definition(sanctionsScreening.version(), sanctionsScreening.weight(),
                new SanctionsScreeningParameters(new MatchThreshold(sanctionsScreening.matchThreshold())));
    }

    private static RuleDefinition definition(int version, BigDecimal weight, RuleParameters parameters) {
        return new RuleDefinition(new RuleVersion(version), new RuleWeight(weight), parameters);
    }

    private Money money(BigDecimal amount) {
        return new Money(amount, currency);
    }

    private static Ratio ratio(BigDecimal value) {
        return new Ratio(value);
    }

    /** R01. */
    public record Structuring(int version, BigDecimal weight, BigDecimal threshold, BigDecimal bandFrom,
            BigDecimal bandUntil, Duration window, int minimumTransfers) {
    }

    /** R02. */
    public record PassThrough(int version, BigDecimal weight, Duration window, BigDecimal minimumOutgoingShare,
            BigDecimal minimumIncoming) {
    }

    /** R03. */
    public record DormantAccount(int version, BigDecimal weight, Duration quietPeriod, BigDecimal minimumAmount) {
    }

    /** R04. */
    public record NewAccount(int version, BigDecimal weight, Duration periodAfterOpening, BigDecimal minimumAmount) {
    }

    /** R05. */
    public record SanctionsScreening(int version, BigDecimal weight, BigDecimal matchThreshold) {
    }

    /** R06. */
    public record RoundTrip(int version, BigDecimal weight, Duration window, BigDecimal minimumReturnedShare,
            BigDecimal minimumAmount) {
    }
}
