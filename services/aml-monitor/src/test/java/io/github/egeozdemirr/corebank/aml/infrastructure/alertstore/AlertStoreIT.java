package io.github.egeozdemirr.corebank.aml.infrastructure.alertstore;

import static io.github.egeozdemirr.corebank.aml.support.TestAlerts.alertRaised;
import static io.github.egeozdemirr.corebank.aml.support.TestAlerts.payload;
import static io.github.egeozdemirr.corebank.aml.support.TestAlerts.with;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import io.github.egeozdemirr.corebank.aml.domain.rule.RuleDefinition;
import io.github.egeozdemirr.corebank.aml.domain.rule.RuleSet;
import io.github.egeozdemirr.corebank.aml.domain.rule.SanctionsScreeningParameters;
import io.github.egeozdemirr.corebank.aml.support.KafkaContainerConfiguration;
import io.github.egeozdemirr.corebank.aml.support.PostgresContainerConfiguration;
import io.github.egeozdemirr.corebank.aml.support.TopicClient;
import io.github.egeozdemirr.corebank.contracts.EventCatalog;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.support.KafkaHeaders;
import org.testcontainers.kafka.KafkaContainer;

/**
 * The alert store against a real broker and database (ADR-0010, ADR-0028): an alert is stored once with its triggering
 * events in order, a match raised twice is one alert, and an invalid alert reaches the dead-letter topic.
 */
@SpringBootTest
@Import({PostgresContainerConfiguration.class, KafkaContainerConfiguration.class})
class AlertStoreIT {

    private static final String ALERTS = EventCatalog.AML_ALERT_RAISED_V1.topic();
    private static final Duration STORED = Duration.ofSeconds(60);

    @Autowired
    private KafkaContainer kafka;

    @Autowired
    private RuleSet rulesInForce;

    @Autowired
    private JdbcClient jdbc;

    private TopicClient topics;
    private RuleDefinition rule;

    @BeforeEach
    void connect() {
        topics = new TopicClient(kafka.getBootstrapServers());
        rule = rulesInForce.definitions().getFirst();
    }

    @Test
    void storesAnAlertWithItsTriggeringEventsInOrder() {
        UUID alertId = UUID.randomUUID();
        UUID accountId = UUID.randomUUID();
        Map<String, Object> payload = payload(rule, alertId, accountId);

        publish(UUID.randomUUID(), accountId, payload);

        await().atMost(STORED).until(() -> alerts(alertId) == 1);
        assertThat(jdbc.sql("SELECT event_id::text FROM aml_alert_trigger WHERE alert_id = ? ORDER BY position")
                .param(alertId).query(String.class).list()).isEqualTo(payload.get("triggeringEventIds"));
        assertThat(jdbc.sql("SELECT rule_version FROM aml_alert WHERE alert_id = ?").param(alertId)
                .query(Integer.class).single()).isEqualTo(rule.version().number());
    }

    @Test
    void storesTheListedEntryOfAnR05Alert_andTheGroupingKeyItSharesWithTheNextAlertOnTheSameMatch() {
        RuleDefinition screening = rulesInForce.definitionOf(SanctionsScreeningParameters.RULE);
        UUID accountId = UUID.randomUUID();
        Map<String, Object> match = matchOfAListedEntry(accountId);
        UUID opening = UUID.randomUUID();
        UUID payment = UUID.randomUUID();

        publish(UUID.randomUUID(), accountId, with(payload(screening, opening, accountId), "sanctionsMatch", match));
        publish(UUID.randomUUID(), accountId, with(payload(screening, payment, accountId), "sanctionsMatch", match));

        await().atMost(STORED).until(() -> alerts(opening) == 1 && alerts(payment) == 1);
        assertThat(jdbc.sql("SELECT alert_id FROM aml_alert_sanctions_match WHERE grouping_key = ?")
                .param(match.get("groupingKey")).query(UUID.class).list())
                .containsExactlyInAnyOrder(opening, payment);
        assertThatThrownBy(() -> jdbc.sql("DELETE FROM aml_alert_sanctions_match").update())
                .isInstanceOf(DataAccessException.class);
    }

    /** One of the entries the service recorded when it started. */
    private Map<String, Object> matchOfAListedEntry(UUID accountId) {
        return jdbc.sql("""
                SELECT version.source, version.version_id, entry.entry_id
                FROM sanctions_list_entry entry JOIN sanctions_list_version version USING (version_id)
                LIMIT 1""").query((row, number) -> Map.<String, Object>of(
                        "groupingKey", accountId + "/" + row.getString("source") + "/" + row.getString("entry_id"),
                        "listSource", row.getString("source"), "listVersionId", row.getString("version_id"),
                        "listEntryId", row.getString("entry_id"), "similarity", "0.9312")).single();
    }

    @Test
    void theSameMatchRaisedTwiceIsOneAlert() {
        UUID alertId = UUID.randomUUID();
        UUID accountId = UUID.randomUUID();
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        Map<String, Object> payload = payload(rule, alertId, accountId);

        publish(first, accountId, payload);
        publish(first, accountId, payload);
        publish(second, accountId, payload);

        await().atMost(STORED).until(() -> processed(second));
        assertThat(alerts(alertId)).isOne();
        assertThat(jdbc.sql("SELECT raised_by_event_id FROM aml_alert WHERE alert_id = ?").param(alertId)
                .query(UUID.class).single()).isEqualTo(first);
    }

    @Test
    void anAlertWithAnotherParameterDigestReachesTheDeadLetterTopic() {
        UUID accountId = UUID.randomUUID();
        UUID alertId = UUID.randomUUID();
        String message = alertRaised(UUID.randomUUID(), with(payload(rule, alertId, accountId), "parameterDigest",
                "0".repeat(64)));

        topics.publish(ALERTS, accountId.toString(), message, UUID.randomUUID());

        var deadLetter = topics.readUntil(KafkaContainerConfiguration.DEAD_LETTER_TOPIC, received -> received.stream()
                        .anyMatch(record -> accountId.toString().equals(TopicClient.text(record.key())))).stream()
                .filter(record -> accountId.toString().equals(TopicClient.text(record.key())))
                .findFirst().orElseThrow();
        assertThat(TopicClient.text(deadLetter.headers().lastHeader(KafkaHeaders.DLT_ORIGINAL_TOPIC).value()))
                .isEqualTo(ALERTS);
        assertThat(alerts(alertId)).isZero();
    }

    @Test
    void theDatabaseRefusesToChangeOrRemoveAnAlert() {
        List<String> statements = List.of("UPDATE aml_alert SET score = score + 1", "DELETE FROM aml_alert",
                "TRUNCATE aml_alert CASCADE", "DELETE FROM aml_alert_trigger",
                "UPDATE aml_alert_transfer SET position = 9");

        for (String statement : statements) {
            assertThatThrownBy(() -> jdbc.sql(statement).update()).isInstanceOf(DataAccessException.class);
        }
    }

    private void publish(UUID eventId, UUID accountId, Map<String, Object> payload) {
        topics.publish(ALERTS, accountId.toString(), alertRaised(eventId, payload), eventId);
    }

    private long alerts(UUID alertId) {
        return jdbc.sql("SELECT count(*) FROM aml_alert WHERE alert_id = ?").param(alertId).query(Long.class).single();
    }

    private boolean processed(UUID eventId) {
        return jdbc.sql("SELECT count(*) FROM processed_events WHERE event_id = ?").param(eventId)
                .query(Long.class).single() == 1;
    }
}
