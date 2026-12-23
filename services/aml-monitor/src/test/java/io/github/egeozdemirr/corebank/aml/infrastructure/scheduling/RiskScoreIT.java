package io.github.egeozdemirr.corebank.aml.infrastructure.scheduling;

import static io.github.egeozdemirr.corebank.aml.support.TestAlerts.alertRaised;
import static io.github.egeozdemirr.corebank.aml.support.TestAlerts.payload;
import static io.github.egeozdemirr.corebank.aml.support.TestAlerts.sanctionsPayload;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import io.github.egeozdemirr.corebank.aml.application.RiskScoreReader;
import io.github.egeozdemirr.corebank.aml.domain.risk.CustomerId;
import io.github.egeozdemirr.corebank.aml.domain.risk.RiskContribution;
import io.github.egeozdemirr.corebank.aml.domain.risk.RiskScore;
import io.github.egeozdemirr.corebank.aml.domain.rule.RuleDefinition;
import io.github.egeozdemirr.corebank.aml.domain.rule.RuleSet;
import io.github.egeozdemirr.corebank.aml.domain.rule.SanctionsScreeningParameters;
import io.github.egeozdemirr.corebank.aml.support.KafkaContainerConfiguration;
import io.github.egeozdemirr.corebank.aml.support.PostgresContainerConfiguration;
import io.github.egeozdemirr.corebank.aml.support.TestAlerts;
import io.github.egeozdemirr.corebank.aml.support.TestMessages;
import io.github.egeozdemirr.corebank.aml.support.TopicClient;
import io.github.egeozdemirr.corebank.contracts.EventCatalog;
import io.micrometer.core.instrument.MeterRegistry;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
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
import org.testcontainers.kafka.KafkaContainer;

/**
 * Customer risk scores against a real broker and database (ADR-0028, K20): an opening records its account's customer,
 * the score job adds up the customer's alerts with their decay and stores the breakdown, an alert whose account's
 * opening is unknown counts towards no score until it arrives, and the database keeps the model and accounts as they
 * were registered.
 */
@SpringBootTest
@Import({PostgresContainerConfiguration.class, KafkaContainerConfiguration.class})
class RiskScoreIT {

    private static final int MODEL_VERSION = 2;
    private static final Duration STORED = Duration.ofSeconds(60);
    private static final String ALERTS = EventCatalog.AML_ALERT_RAISED_V1.topic();
    private static final String OPENINGS = EventCatalog.ACCOUNT_OPENED_V1.topic();

    @Autowired
    private KafkaContainer kafka;

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private RiskScoreJob riskScoreJob;

    @Autowired
    private MeterRegistry meters;

    @Autowired
    private RuleSet rulesInForce;

    @Autowired
    private RiskScoreReader riskScores;

    private TopicClient topics;

    @BeforeEach
    void connect() {
        topics = new TopicClient(kafka.getBootstrapServers());
    }

    @Test
    void aCustomersAlertsOnAllTheirAccounts_makeTheirScore_withABreakdown() {
        UUID customer = UUID.randomUUID();
        UUID firstAccount = open(customer);
        UUID secondAccount = open(customer);
        RuleDefinition first = rulesInForce.definitions().getFirst();
        RuleDefinition last = rulesInForce.definitions().getLast();
        UUID firstAlert = raise(first, firstAccount);
        UUID secondAlert = raise(last, secondAccount);

        riskScoreJob.run();

        List<Map<String, Object>> breakdown = jdbc.sql("""
                        SELECT alert_id, rule_id, weight, decay, contribution FROM customer_risk_contribution
                        WHERE customer_id = ? ORDER BY position""")
                .param(customer).query().listOfRows();
        assertThat(breakdown).extracting(row -> row.get("alert_id")).containsExactlyInAnyOrder(firstAlert, secondAlert);
        assertThat(breakdown).allSatisfy(row -> assertThat((BigDecimal) row.get("contribution")).isEqualByComparingTo(
                ((BigDecimal) row.get("weight")).multiply((BigDecimal) row.get("decay"))
                        .setScale(4, RoundingMode.HALF_EVEN)));
        BigDecimal sum = breakdown.stream().map(row -> (BigDecimal) row.get("contribution"))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        assertThat(score(customer)).isEqualByComparingTo(sum.setScale(2, RoundingMode.HALF_EVEN));
        assertThat(jdbc.sql("SELECT model_version FROM customer_risk_score WHERE customer_id = ?").param(customer)
                .query(Integer.class).single()).isEqualTo(MODEL_VERSION);
    }

    /** What the AML API answers: the stored score and its breakdown, in the order they were stored. */
    @Test
    void aStoredScore_isReadBackWithItsBreakdownInOrder() {
        UUID customer = UUID.randomUUID();
        UUID account = open(customer);
        UUID firstAlert = raise(rulesInForce.definitions().getFirst(), account);
        UUID secondAlert = raise(rulesInForce.definitions().getLast(), account);
        riskScoreJob.run();

        RiskScore read = riskScores.find(new CustomerId(customer)).orElseThrow();

        assertThat(read.score()).isEqualByComparingTo(score(customer));
        assertThat(read.modelVersion()).isEqualTo(MODEL_VERSION);
        assertThat(read.contributions()).extracting(contribution -> contribution.alert().alertId().value())
                .containsExactlyInAnyOrder(firstAlert, secondAlert);
        assertThat(read.contributions()).extracting(RiskContribution::contribution)
                .isSortedAccordingTo((left, right) -> right.compareTo(left));
        assertThat(riskScores.find(new CustomerId(UUID.randomUUID()))).isEmpty();
    }

    /** The latest repeat counts, whichever is stored last; the same entry on another account is another match. */
    @Test
    void repeatsOfASanctionsMatch_countOnceByTheirLatest() {
        UUID customer = UUID.randomUUID();
        UUID account = open(customer);
        UUID otherAccount = open(customer);
        Instant latest = TestAlerts.DETECTED_AT;
        raiseMatch(account, latest.minus(Duration.ofDays(200)));
        UUID counted = raiseMatch(account, latest);
        raiseMatch(account, latest.minus(Duration.ofDays(100)));
        UUID onOtherAccount = raiseMatch(otherAccount, latest);

        riskScoreJob.run();

        RiskScore score = riskScores.find(new CustomerId(customer)).orElseThrow();
        assertThat(score.contributions()).extracting(contribution -> contribution.alert().alertId().value())
                .containsExactlyInAnyOrder(counted, onOtherAccount);
        assertThat(score.contributions()).extracting(contribution -> contribution.alert().detectedAt())
                .containsOnly(latest);
        assertThat(score.score()).isEqualByComparingTo(score.contributions().getFirst().contribution()
                .add(score.contributions().getLast().contribution()).setScale(2, RoundingMode.HALF_EVEN));
    }

    /** An opening that arrives after its account's alerts: the alerts count from the next run on. */
    @Test
    void anAlertCountsOnceItsAccountsOpeningIsKnown() {
        UUID customer = UUID.randomUUID();
        UUID account = UUID.randomUUID();
        raise(rulesInForce.definitions().getFirst(), account);

        riskScoreJob.run();
        assertThat(meters.get("aml.alerts.without.customer").gauge().value()).isPositive();
        assertThat(scores(customer)).isZero();

        open(customer, account);
        riskScoreJob.run();
        assertThat(score(customer)).isPositive();
    }

    @Test
    void theDatabaseRefusesToChangeAModelOrAnAccountsCustomer() {
        UUID account = open(UUID.randomUUID());

        assertThatThrownBy(() -> jdbc.sql("UPDATE risk_score_model SET half_life = INTERVAL '1 day'").update())
                .isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> jdbc.sql("UPDATE aml_account SET customer_id = ? WHERE account_id = ?")
                .param(UUID.randomUUID()).param(account).update()).isInstanceOf(DataAccessException.class);
        assertThat(jdbc.sql("SELECT CAST(EXTRACT(EPOCH FROM half_life) AS BIGINT) FROM risk_score_model")
                .query(Long.class).single()).isEqualTo(Duration.ofDays(90).toSeconds());
    }

    private UUID open(UUID customer) {
        return open(customer, UUID.randomUUID());
    }

    private UUID open(UUID customer, UUID account) {
        UUID eventId = UUID.randomUUID();
        topics.publish(OPENINGS, account.toString(),
                TestMessages.accountOpened(eventId, account, customer, TestMessages.OCCURRED_AT), eventId);
        await().atMost(STORED).until(() -> jdbc.sql("SELECT count(*) FROM aml_account WHERE account_id = ?")
                .param(account).query(Long.class).single() == 1);
        return account;
    }

    private UUID raise(RuleDefinition rule, UUID account) {
        UUID alertId = UUID.randomUUID();
        UUID eventId = UUID.randomUUID();
        return store(account, alertId, eventId, alertRaised(eventId, payload(rule, alertId, account)));
    }

    /** An R05 alert on the account, always for the same listed entry. */
    private UUID raiseMatch(UUID account, Instant detectedAt) {
        UUID alertId = UUID.randomUUID();
        UUID eventId = UUID.randomUUID();
        return store(account, alertId, eventId, alertRaised(eventId, sanctionsPayload(
                rulesInForce.definitionOf(SanctionsScreeningParameters.RULE), alertId, account), detectedAt));
    }

    private UUID store(UUID account, UUID alertId, UUID eventId, String alert) {
        topics.publish(ALERTS, account.toString(), alert, eventId);
        await().atMost(STORED).until(() -> jdbc.sql("SELECT count(*) FROM aml_alert WHERE alert_id = ?")
                .param(alertId).query(Long.class).single() == 1);
        return alertId;
    }

    private BigDecimal score(UUID customer) {
        return jdbc.sql("SELECT score FROM customer_risk_score WHERE customer_id = ?").param(customer)
                .query(BigDecimal.class).single();
    }

    private long scores(UUID customer) {
        return jdbc.sql("SELECT count(*) FROM customer_risk_score WHERE customer_id = ?").param(customer)
                .query(Long.class).single();
    }
}
