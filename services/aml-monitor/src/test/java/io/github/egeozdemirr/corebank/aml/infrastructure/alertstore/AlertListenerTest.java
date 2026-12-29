package io.github.egeozdemirr.corebank.aml.infrastructure.alertstore;

import static io.github.egeozdemirr.corebank.aml.support.TestAlerts.alertRaised;
import static io.github.egeozdemirr.corebank.aml.support.TestAlerts.payload;
import static io.github.egeozdemirr.corebank.aml.support.TestAlerts.sanctionsPayload;
import static io.github.egeozdemirr.corebank.aml.support.TestRules.dormantAccount;
import static io.github.egeozdemirr.corebank.aml.support.TestRules.ruleSet;
import static io.github.egeozdemirr.corebank.aml.support.TestRules.sanctionsScreening;
import static io.github.egeozdemirr.corebank.aml.support.TestRules.structuring;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

import io.github.egeozdemirr.corebank.aml.application.StoreAlertService;
import io.github.egeozdemirr.corebank.aml.domain.alert.Alert;
import io.github.egeozdemirr.corebank.aml.domain.rule.RuleDefinition;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.SanctionsAlert;
import io.github.egeozdemirr.corebank.contracts.EventCatalog;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.util.UUID;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class AlertListenerTest {

    private static final RuleDefinition STRUCTURING = structuring(1, "1");
    private static final RuleDefinition SCREENING = sanctionsScreening(1);
    private static final RuleDefinition NOT_IN_FORCE = dormantAccount(1);

    private final SimpleMeterRegistry meters = new SimpleMeterRegistry();
    private final StoreAlertService store = mock(StoreAlertService.class);
    private final AlertListener listener = new AlertListener(new AlertReader(JsonMapper.builder().build()), store,
            new StoredAlertMetrics(ruleSet(STRUCTURING, SCREENING), meters));

    @Test
    void itListensToTheTopicOfTheContract() {
        assertThat(AlertListener.TOPIC).isEqualTo(EventCatalog.AML_ALERT_RAISED_V1.topic());
    }

    @Test
    void everyRuleInForceIsThereAtZeroFromTheStart() {
        assertThat(stored(STRUCTURING)).isZero();
        assertThat(stored(SCREENING)).isZero();
        assertThat(meters.find(StoredAlertMetrics.STORED_METER).counters()).hasSize(2);
    }

    @Test
    void aNewAlertCountsForItsRule_andARepeatedOneDoesNot() {
        given(store.store(any(), any(Alert.class))).willReturn(true, false);
        given(store.store(any(), any(SanctionsAlert.class))).willReturn(true);

        receive(alert(STRUCTURING));
        receive(alert(STRUCTURING));
        receive(alertRaised(UUID.randomUUID(), sanctionsPayload(SCREENING, UUID.randomUUID(), UUID.randomUUID())));

        assertThat(stored(STRUCTURING)).isOne();
        assertThat(stored(SCREENING)).isOne();
    }

    @Test
    void anAlertOfARuleNoLongerInForce_countsToo() {
        given(store.store(any(), any(Alert.class))).willReturn(true);

        receive(alert(NOT_IN_FORCE));

        assertThat(stored(NOT_IN_FORCE)).isOne();
    }

    @Test
    void anAlertThatIsNotStored_doesNotCount() {
        given(store.store(any(), any(Alert.class))).willThrow(new IllegalStateException("no database"));
        String alert = alert(STRUCTURING);

        assertThatThrownBy(() -> receive(alert)).isInstanceOf(IllegalStateException.class);

        assertThat(stored(STRUCTURING)).isZero();
    }

    private static String alert(RuleDefinition rule) {
        return alertRaised(UUID.randomUUID(), payload(rule, UUID.randomUUID(), UUID.randomUUID()));
    }

    private void receive(String message) {
        listener.onAlert(new ConsumerRecord<>(AlertListener.TOPIC, 0, 0, "account", message));
    }

    private long stored(RuleDefinition rule) {
        return Math.round(meters.get(StoredAlertMetrics.STORED_METER)
                .tag(StoredAlertMetrics.RULE_TAG, rule.ruleId().value()).counter().count());
    }
}
