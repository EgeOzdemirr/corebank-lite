package io.github.egeozdemirr.corebank.aml.domain.rule;

import static io.github.egeozdemirr.corebank.aml.support.TestRules.dormantAccount;
import static io.github.egeozdemirr.corebank.aml.support.TestRules.lira;
import static io.github.egeozdemirr.corebank.aml.support.TestRules.lockOf;
import static io.github.egeozdemirr.corebank.aml.support.TestRules.ratio;
import static io.github.egeozdemirr.corebank.aml.support.TestRules.ruleSet;
import static io.github.egeozdemirr.corebank.aml.support.TestRules.structuring;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.util.Map;
import org.junit.jupiter.api.Test;

class RuleDefinitionTest {

    @Test
    void theCanonicalTextNamesTheRuleTheVersionTheWeightAndEveryParameterInOrder() {
        assertThat(structuring(1, "1").canonicalText()).isEqualTo("""
                rule=R01
                version=1
                weight=1.00
                threshold=50000.00 TRY
                band-from=0.900
                band-until=1.000
                window=PT24H
                minimum-transfers=3
                """);
    }

    @Test
    void aChangedWeightChangesTheDigest() {
        assertThat(structuring(1, "1.5").digest()).isNotEqualTo(structuring(1, "1").digest());
    }

    @Test
    void theSameParametersGiveTheSameDigest() {
        assertThat(structuring(1, "1.00").digest()).isEqualTo(structuring(1, "1").digest());
    }

    @Test
    void structuringNeedsABandBelowItsUpperEndAtLeastTwoTransfersAndAWindow() {
        assertThatThrownBy(() -> new StructuringParameters(lira("1"), ratio("1"), ratio("0.9"), Duration.ofHours(1), 3))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new StructuringParameters(lira("1"), ratio("0.9"), ratio("1"), Duration.ZERO, 3))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new StructuringParameters(lira("1"), ratio("0.9"), ratio("1"), Duration.ofHours(1), 1))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void theOtherRulesNeedAPositivePeriod() {
        assertThatThrownBy(() -> new PassThroughParameters(Duration.ofHours(-1), ratio("0.9"), lira("1")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new DormantAccountParameters(Duration.ZERO, lira("1")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new NewAccountParameters(Duration.ZERO, lira("1")))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void eachParameterObjectNamesItsRule() {
        assertThat(new PassThroughParameters(Duration.ofHours(1), ratio("0.9"), lira("1")).ruleId())
                .isEqualTo(new RuleId("R02"));
        assertThat(dormantAccount(1).ruleId()).isEqualTo(new RuleId("R03"));
    }

    @Test
    void aRuleIsInForceOnlyOnce() {
        assertThatThrownBy(() -> ruleSet(structuring(1, "1"), structuring(2, "1")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("R01");
    }

    @Test
    void theLockAcceptsALockedVersionWithItsParameters() {
        assertThatCode(() -> lockOf(structuring(1, "1")).check(structuring(1, "1"))).doesNotThrowAnyException();
    }

    @Test
    void theLockRefusesAVersionWhoseParametersChanged() {
        RulesLock lock = lockOf(structuring(1, "1"));

        assertThatThrownBy(() -> lock.check(structuring(1, "2")))
                .isInstanceOf(RuleVersionConflictException.class)
                .hasMessageContaining("R01 v1's parameters differ from rules.lock");
    }

    @Test
    void theLockRefusesAnUnlockedVersionAndNamesTheLineToAdd() {
        RuleDefinition next = structuring(2, "2");

        assertThatThrownBy(() -> new RulesLock(Map.of()).check(next))
                .isInstanceOf(RuleVersionConflictException.class)
                .hasMessageContaining("R01 2 " + next.digest().hex());
    }
}
