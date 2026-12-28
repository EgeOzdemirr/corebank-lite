package io.github.egeozdemirr.corebank.aml.infrastructure.alertstore;

import static io.github.egeozdemirr.corebank.aml.support.TestAlerts.alertRaised;
import static io.github.egeozdemirr.corebank.aml.support.TestAlerts.payload;
import static io.github.egeozdemirr.corebank.aml.support.TestAlerts.with;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import io.github.egeozdemirr.corebank.aml.domain.rule.RuleDefinition;
import io.github.egeozdemirr.corebank.aml.domain.rule.RuleSet;
import io.github.egeozdemirr.corebank.aml.infrastructure.messaging.GroupProgress;
import io.github.egeozdemirr.corebank.aml.infrastructure.messaging.PartitionProgress;
import io.github.egeozdemirr.corebank.aml.support.KafkaContainerConfiguration;
import io.github.egeozdemirr.corebank.aml.support.PostgresContainerConfiguration;
import io.github.egeozdemirr.corebank.aml.support.TopicClient;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.testcontainers.kafka.KafkaContainer;

/**
 * How far the alert store has come, measured from outside it against a real broker (alarm CorebankAmlAlertStoreBehind,
 * ADR-0028). The alerts are published in transactions, as detection publishes them.
 */
@SpringBootTest
@Import({PostgresContainerConfiguration.class, KafkaContainerConfiguration.class})
class AlertStoreProgressIT {

    private static final String GROUP = "corebank.aml-monitor.alert-store";
    /** No rule version of the service, now or soon. */
    private static final int UNREGISTERED_VERSION = 999;
    private static final Duration WAIT = Duration.ofSeconds(60);
    /** Longer than the store's first two retries (1 and 2 seconds). */
    private static final Duration SEVERAL_ATTEMPTS = Duration.ofSeconds(4);

    @Autowired
    private KafkaContainer kafka;
    @Autowired
    private RuleSet rulesInForce;
    @Autowired
    private JdbcClient jdbc;
    @Autowired
    private MeterRegistry meters;
    @Autowired
    private GroupProgress groupProgress;
    @Autowired
    private AlertStoreProgressJob progress;

    private TopicClient topics;
    private RuleDefinition rule;

    @BeforeEach
    void startWithNothingWaiting() {
        topics = new TopicClient(kafka.getBootstrapServers());
        rule = rulesInForce.definitions().getFirst();
        await().atMost(WAIT).untilAsserted(() -> assertThat(waiting()).isZero());
    }

    /** The marker behind the last alert takes an offset the store never commits; it is no alert that waits. */
    @Test
    void whatIsStored_doesNotWait_althoughTheMarkerOfItsTransactionFollows() {
        UUID alertId = UUID.randomUUID();

        publish(alertId, UUID.randomUUID(), payload(rule, alertId, UUID.randomUUID()));

        await().atMost(WAIT).until(() -> alerts(alertId) == 1);
        await().atMost(WAIT).untilAsserted(() -> assertThat(waiting()).isZero());
        assertThat(groupProgress.read(GROUP, List.of(AlertListener.TOPIC))).anyMatch(PartitionProgress::isBehind);
    }

    /** The store tries it again and again; every alert behind it in the partition waits too. */
    @Test
    void anAlertTheStoreCannotStoreYet_waitsWithTheAlertsBehindIt_untilItIsStored() {
        UUID accountId = UUID.randomUUID();
        UUID stuck = UUID.randomUUID();
        UUID behind = UUID.randomUUID();

        publish(stuck, accountId, with(payload(rule, stuck, accountId), "ruleVersion", UNREGISTERED_VERSION));
        publish(behind, accountId, payload(rule, behind, accountId));

        // Two alerts and the marker of each.
        await().during(SEVERAL_ATTEMPTS).atMost(WAIT).untilAsserted(() -> assertThat(waiting()).isEqualTo(4));
        assertThat(alerts(behind)).isZero();

        register(UNREGISTERED_VERSION);

        await().atMost(WAIT).until(() -> alerts(stuck) == 1 && alerts(behind) == 1);
        await().atMost(WAIT).untilAsserted(() -> assertThat(waiting()).isZero());
    }

    private void publish(UUID eventId, UUID accountId, Map<String, Object> payload) {
        topics.publishInTransaction(AlertListener.TOPIC, accountId.toString(), alertRaised(eventId, payload), eventId);
    }

    private void register(int version) {
        jdbc.sql("""
                INSERT INTO rule_version (rule_id, version, weight, parameters, parameter_digest, registered_at)
                SELECT rule_id, ?, weight, parameters, parameter_digest, registered_at
                FROM rule_version WHERE rule_id = ? AND version = ?""")
                .params(version, rule.ruleId().value(), rule.version().number()).update();
    }

    private long waiting() {
        progress.run();
        return sumOf(AlertStoreProgressJob.END_OFFSET) - sumOf(AlertStoreProgressJob.PROCESSED_OFFSET);
    }

    private long sumOf(String meter) {
        return meters.get(meter).tag("topic", AlertListener.TOPIC).gauges().stream()
                .mapToLong(gauge -> Math.round(gauge.value())).sum();
    }

    private long alerts(UUID alertId) {
        return jdbc.sql("SELECT count(*) FROM aml_alert WHERE alert_id = ?").param(alertId).query(Long.class).single();
    }
}
