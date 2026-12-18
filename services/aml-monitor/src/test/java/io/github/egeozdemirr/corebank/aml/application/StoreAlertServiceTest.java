package io.github.egeozdemirr.corebank.aml.application;

import static io.github.egeozdemirr.corebank.aml.support.TestRules.lira;
import static io.github.egeozdemirr.corebank.aml.support.TestRules.structuring;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.egeozdemirr.corebank.aml.domain.alert.AccountId;
import io.github.egeozdemirr.corebank.aml.domain.alert.Alert;
import io.github.egeozdemirr.corebank.aml.domain.alert.AlertId;
import io.github.egeozdemirr.corebank.aml.domain.alert.DetectionWindow;
import io.github.egeozdemirr.corebank.aml.domain.alert.InvalidAlertException;
import io.github.egeozdemirr.corebank.aml.domain.event.EventId;
import io.github.egeozdemirr.corebank.aml.domain.rule.ParameterDigest;
import io.github.egeozdemirr.corebank.aml.domain.rule.RegisteredRuleVersion;
import io.github.egeozdemirr.corebank.aml.domain.rule.RuleDefinition;
import io.github.egeozdemirr.corebank.aml.domain.rule.RuleReference;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.junit.jupiter.api.Test;

class StoreAlertServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-18T09:00:00Z");
    private static final RuleDefinition RULE = structuring(1, "1");

    private final InMemoryAlerts alerts = new InMemoryAlerts();
    private final InMemoryProcessedEvents processed = new InMemoryProcessedEvents();
    private final InMemoryRuleVersions ruleVersions = new InMemoryRuleVersions();
    private final StoreAlertService service = new StoreAlertService(alerts, processed, ruleVersions,
            Clock.fixed(NOW, ZoneOffset.UTC));

    @Test
    void storesAnAlertOfARegisteredRuleVersionAndRemembersItsEvent() {
        ruleVersions.register(RULE);
        EventId eventId = new EventId(UUID.randomUUID());

        assertThat(service.store(eventId, alert(UUID.randomUUID(), RULE.digest()))).isTrue();

        assertThat(alerts.stored).hasSize(1);
        assertThat(processed.ids).containsExactly(eventId);
    }

    @Test
    void aRedeliveredEventIsSkipped() {
        ruleVersions.register(RULE);
        EventId eventId = new EventId(UUID.randomUUID());
        service.store(eventId, alert(UUID.randomUUID(), RULE.digest()));

        assertThat(service.store(eventId, alert(UUID.randomUUID(), RULE.digest()))).isFalse();
        assertThat(alerts.stored).hasSize(1);
    }

    @Test
    void theSameMatchRaisedTwiceIsOneAlert() {
        ruleVersions.register(RULE);
        UUID alertId = UUID.randomUUID();
        EventId second = new EventId(UUID.randomUUID());
        service.store(new EventId(UUID.randomUUID()), alert(alertId, RULE.digest()));

        assertThat(service.store(second, alert(alertId, RULE.digest()))).isFalse();

        assertThat(alerts.stored).hasSize(1);
        assertThat(processed.ids).contains(second);
    }

    @Test
    void anAlertOfAVersionNotRegisteredYetIsRetried() {
        EventId eventId = new EventId(UUID.randomUUID());

        assertThatThrownBy(() -> service.store(eventId, alert(UUID.randomUUID(), RULE.digest())))
                .isInstanceOf(RuleVersionNotRegisteredException.class);
        assertThat(processed.ids).isEmpty();
    }

    @Test
    void anAlertWithAnotherParameterDigestIsInvalid() {
        ruleVersions.register(RULE);

        assertThatThrownBy(() -> service.store(new EventId(UUID.randomUUID()),
                alert(UUID.randomUUID(), ParameterDigest.of("other parameters"))))
                .isInstanceOf(InvalidAlertException.class);
        assertThat(alerts.stored).isEmpty();
    }

    private static Alert alert(UUID alertId, ParameterDigest digest) {
        return new Alert(new AlertId(alertId), RULE.reference(), digest, new AccountId(UUID.randomUUID()),
                List.of(new EventId(UUID.randomUUID())), List.of(), new DetectionWindow(NOW.minusSeconds(60), NOW),
                0, lira("0"), lira("50000"), RULE.weight(), NOW);
    }

    private static final class InMemoryAlerts implements AlertStore {

        private final Map<AlertId, Alert> stored = new ConcurrentHashMap<>();

        @Override
        public boolean addIfAbsent(Alert alert, EventId raisedBy, Instant recordedAt) {
            return stored.putIfAbsent(alert.alertId(), alert) == null;
        }
    }

    private static final class InMemoryProcessedEvents implements ProcessedEvents {

        private final Set<EventId> ids = ConcurrentHashMap.newKeySet();

        @Override
        public boolean isProcessed(EventId eventId) {
            return ids.contains(eventId);
        }

        @Override
        public void markProcessed(EventId eventId, Instant processedAt) {
            ids.add(eventId);
        }
    }

    private static final class InMemoryRuleVersions implements RuleVersionStore {

        private final Map<RuleReference, RegisteredRuleVersion> versions = new ConcurrentHashMap<>();

        void register(RuleDefinition definition) {
            addIfAbsent(RegisteredRuleVersion.of(definition, NOW));
        }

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
