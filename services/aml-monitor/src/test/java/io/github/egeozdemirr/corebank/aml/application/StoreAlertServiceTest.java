package io.github.egeozdemirr.corebank.aml.application;

import static io.github.egeozdemirr.corebank.aml.support.TestRules.lira;
import static io.github.egeozdemirr.corebank.aml.support.TestRules.sanctionsScreening;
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
import io.github.egeozdemirr.corebank.aml.domain.sanctions.ListEntryId;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.SanctionsAlert;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.SanctionsListVersionId;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.SanctionsMatch;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.SanctionsSource;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.Similarity;
import io.github.egeozdemirr.corebank.aml.support.InMemoryCasework;
import io.github.egeozdemirr.corebank.aml.support.InMemoryProcessedEvents;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.junit.jupiter.api.Test;

class StoreAlertServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-18T09:00:00Z");
    private static final RuleDefinition RULE = structuring(1, "1");
    private static final RuleDefinition SCREENING = sanctionsScreening(1);
    private static final SanctionsMatch MATCH = new SanctionsMatch(SanctionsSource.OFAC_SDN,
            new SanctionsListVersionId(UUID.randomUUID()),
            new ListEntryId("SDN-1001"), new Similarity(new BigDecimal("0.9312")));

    private final InMemoryAlerts alerts = new InMemoryAlerts();
    private final InMemoryProcessedEvents processed = new InMemoryProcessedEvents();
    private final InMemoryRuleVersions ruleVersions = new InMemoryRuleVersions();
    private final Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
    private final InMemoryCasework casework = new InMemoryCasework();
    private final StoreAlertService service = new StoreAlertService(alerts, processed, ruleVersions, alerts,
            new CollectRepeatsService(casework, casework, casework, casework, clock), clock);

    @Test
    void storesAnAlertOfARegisteredRuleVersionAndRemembersItsEvent() {
        ruleVersions.register(RULE);
        EventId eventId = new EventId(UUID.randomUUID());

        assertThat(service.store(eventId, alert(UUID.randomUUID(), RULE.digest()))).isTrue();

        assertThat(alerts.stored).hasSize(1);
        assertThat(processed.ids()).containsExactly(eventId);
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
        assertThat(processed.ids()).contains(second);
    }

    @Test
    void anAlertOfAVersionNotRegisteredYetIsRetried() {
        EventId eventId = new EventId(UUID.randomUUID());

        assertThatThrownBy(() -> service.store(eventId, alert(UUID.randomUUID(), RULE.digest())))
                .isInstanceOf(RuleVersionNotRegisteredException.class);
        assertThat(processed.ids()).isEmpty();
    }

    @Test
    void anAlertWithAnotherParameterDigestIsInvalid() {
        ruleVersions.register(RULE);

        assertThatThrownBy(() -> service.store(new EventId(UUID.randomUUID()),
                alert(UUID.randomUUID(), ParameterDigest.of("other parameters"))))
                .isInstanceOf(InvalidAlertException.class);
        assertThat(alerts.stored).isEmpty();
    }

    @Test
    void aSanctionsAlert_isStoredWithTheEntryItMatched() {
        ruleVersions.register(SCREENING);
        UUID alertId = UUID.randomUUID();

        assertThat(service.store(new EventId(UUID.randomUUID()),
                new SanctionsAlert(alert(alertId, SCREENING), MATCH))).isTrue();

        assertThat(alerts.matches).containsExactly(Map.entry(new AlertId(alertId), MATCH));
    }

    @Test
    void aSanctionsAlertRaisedTwice_keepsTheFirstMatchOnly() {
        ruleVersions.register(SCREENING);
        UUID alertId = UUID.randomUUID();
        service.store(new EventId(UUID.randomUUID()), new SanctionsAlert(alert(alertId, SCREENING), MATCH));

        assertThat(service.store(new EventId(UUID.randomUUID()),
                new SanctionsAlert(alert(alertId, SCREENING), MATCH))).isFalse();
        assertThat(alerts.matches).hasSize(1);
    }

    @Test
    void anR05AlertWithoutItsMatch_andAMatchOnAnotherRule_areInvalid() {
        ruleVersions.register(SCREENING);
        ruleVersions.register(RULE);

        assertThatThrownBy(() -> service.store(new EventId(UUID.randomUUID()), alert(UUID.randomUUID(), SCREENING)))
                .isInstanceOf(InvalidAlertException.class);
        assertThatThrownBy(() -> service.store(new EventId(UUID.randomUUID()),
                new SanctionsAlert(alert(UUID.randomUUID(), RULE.digest()), MATCH)))
                .isInstanceOf(InvalidAlertException.class);
        assertThat(alerts.stored).isEmpty();
    }

    private static Alert alert(UUID alertId, RuleDefinition rule) {
        return new Alert(new AlertId(alertId), rule.reference(), rule.digest(), new AccountId(UUID.randomUUID()),
                List.of(new EventId(UUID.randomUUID())), List.of(), new DetectionWindow(NOW, NOW), 0, lira("0"),
                lira("0"), rule.weight(), NOW);
    }

    private static Alert alert(UUID alertId, ParameterDigest digest) {
        return new Alert(new AlertId(alertId), RULE.reference(), digest, new AccountId(UUID.randomUUID()),
                List.of(new EventId(UUID.randomUUID())), List.of(), new DetectionWindow(NOW.minusSeconds(60), NOW),
                0, lira("0"), lira("50000"), RULE.weight(), NOW);
    }

    private static final class InMemoryAlerts implements AlertStore, SanctionsMatches {

        private final Map<AlertId, Alert> stored = new ConcurrentHashMap<>();
        private final Map<AlertId, SanctionsMatch> matches = new ConcurrentHashMap<>();

        @Override
        public void add(SanctionsAlert alert) {
            matches.put(alert.alert().alertId(), alert.match());
        }

        @Override
        public boolean addIfAbsent(Alert alert, EventId raisedBy, Instant recordedAt) {
            return stored.putIfAbsent(alert.alertId(), alert) == null;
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
