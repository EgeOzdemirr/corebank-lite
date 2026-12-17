package io.github.egeozdemirr.corebank.aml.application;

import static io.github.egeozdemirr.corebank.aml.support.TestRules.lockOf;
import static io.github.egeozdemirr.corebank.aml.support.TestRules.newAccount;
import static io.github.egeozdemirr.corebank.aml.support.TestRules.ruleSet;
import static io.github.egeozdemirr.corebank.aml.support.TestRules.structuring;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.egeozdemirr.corebank.aml.domain.rule.RegisteredRuleVersion;
import io.github.egeozdemirr.corebank.aml.domain.rule.RuleDefinition;
import io.github.egeozdemirr.corebank.aml.domain.rule.RuleReference;
import io.github.egeozdemirr.corebank.aml.domain.rule.RuleVersionConflictException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import org.junit.jupiter.api.Test;

class RuleVersionServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-18T09:00:00Z");

    private final InMemoryRuleVersions store = new InMemoryRuleVersions();
    private final RuleVersionService service = new RuleVersionService(store, Clock.fixed(NOW, ZoneOffset.UTC));

    @Test
    void registersEveryVersionInForce() {
        RuleDefinition structuring = structuring(1, "1");
        RuleDefinition newAccount = newAccount(1);

        service.register(ruleSet(structuring, newAccount), lockOf(structuring, newAccount));

        assertThat(store.versions).containsOnlyKeys(structuring.reference(), newAccount.reference());
        assertThat(store.versions.get(structuring.reference()))
                .isEqualTo(RegisteredRuleVersion.of(structuring, NOW));
    }

    @Test
    void aRegisteredVersionWithTheSameParametersStaysAsItWas() {
        RuleDefinition structuring = structuring(1, "1");
        store.addIfAbsent(RegisteredRuleVersion.of(structuring, NOW.minusSeconds(60)));

        service.register(ruleSet(structuring), lockOf(structuring));

        assertThat(store.versions.get(structuring.reference()).registeredAt()).isEqualTo(NOW.minusSeconds(60));
    }

    @Test
    void refusesAVersionRegisteredWithOtherParameters() {
        store.addIfAbsent(RegisteredRuleVersion.of(structuring(1, "2"), NOW));
        RuleDefinition changed = structuring(1, "1");

        assertThatThrownBy(() -> service.register(ruleSet(changed), lockOf(changed)))
                .isInstanceOf(RuleVersionConflictException.class)
                .hasMessageContaining("R01 v1 was registered with other parameters");
    }

    @Test
    void registersNothingWhenOneVersionDiffersFromTheLock() {
        RuleDefinition newAccount = newAccount(1);

        assertThatThrownBy(() -> service.register(ruleSet(newAccount, structuring(1, "2")),
                lockOf(newAccount, structuring(1, "1"))))
                .isInstanceOf(RuleVersionConflictException.class);
        assertThat(store.versions).isEmpty();
    }

    private static final class InMemoryRuleVersions implements RuleVersionStore {

        private final Map<RuleReference, RegisteredRuleVersion> versions = new ConcurrentHashMap<>();

        @Override
        public void addIfAbsent(RegisteredRuleVersion version) {
            versions.putIfAbsent(version.reference(), version);
        }

        @Override
        public Optional<RegisteredRuleVersion> find(RuleReference reference) {
            return Optional.ofNullable(versions.get(reference));
        }
    }
}
