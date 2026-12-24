package io.github.egeozdemirr.corebank.aml.infrastructure.scheduling;

import static io.github.egeozdemirr.corebank.aml.support.TestAlerts.alertRaised;
import static io.github.egeozdemirr.corebank.aml.support.TestAlerts.sanctionsPayload;
import static io.github.egeozdemirr.corebank.aml.support.TestWhitelist.ANALYST;
import static io.github.egeozdemirr.corebank.aml.support.TestWhitelist.NOTE;
import static io.github.egeozdemirr.corebank.aml.support.TestWhitelist.SUPERVISOR;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import io.github.egeozdemirr.corebank.aml.application.DecideWhitelistEntryService;
import io.github.egeozdemirr.corebank.aml.application.ProposeWhitelistEntryCommand;
import io.github.egeozdemirr.corebank.aml.application.ProposeWhitelistEntryService;
import io.github.egeozdemirr.corebank.aml.domain.alert.AlertId;
import io.github.egeozdemirr.corebank.aml.domain.rule.RuleSet;
import io.github.egeozdemirr.corebank.aml.domain.rule.SanctionsScreeningParameters;
import io.github.egeozdemirr.corebank.aml.domain.staff.JustificationNote;
import io.github.egeozdemirr.corebank.aml.domain.whitelist.WhitelistEntry;
import io.github.egeozdemirr.corebank.aml.domain.whitelist.WhitelistReason;
import io.github.egeozdemirr.corebank.aml.domain.whitelist.WhitelistValidity;
import io.github.egeozdemirr.corebank.aml.support.KafkaContainerConfiguration;
import io.github.egeozdemirr.corebank.aml.support.PostgresContainerConfiguration;
import io.github.egeozdemirr.corebank.aml.support.TestWhitelist;
import io.github.egeozdemirr.corebank.aml.support.TopicClient;
import io.github.egeozdemirr.corebank.contracts.ContractSchemaValidator;
import io.github.egeozdemirr.corebank.contracts.EventCatalog;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.testcontainers.kafka.KafkaContainer;

/**
 * The whitelist topic is put right from the database, with a real database and broker (ADR-0031). A lost state is
 * played by one that cannot be read, which detection treats as none. The job runs only when the test calls it.
 */
@SpringBootTest(properties = {"corebank.aml.whitelist-restatement.settle-time=0s",
    "corebank.aml.whitelist-restatement.initial-delay=1d"})
@Import({PostgresContainerConfiguration.class, KafkaContainerConfiguration.class})
class WhitelistRestatementIT {

    private static final Duration WAIT = Duration.ofSeconds(60);
    private static final int VALIDITY_DAYS = 30;
    private static final String WHITELIST = EventCatalog.AML_WHITELIST_ENTRY_CHANGED_V1.topic();
    private static final String LOST = "{}";

    @Autowired
    private KafkaContainer kafka;
    @Autowired
    private JdbcClient jdbc;
    @Autowired
    private RuleSet rulesInForce;
    @Autowired
    private ProposeWhitelistEntryService proposals;
    @Autowired
    private DecideWhitelistEntryService decisions;
    @Autowired
    private WhitelistRestatementJob job;
    @Autowired
    private MeterRegistry meters;
    @Autowired
    private Clock clock;

    private final ContractSchemaValidator contracts = new ContractSchemaValidator();
    private TopicClient topics;

    @BeforeEach
    void connect() {
        topics = new TopicClient(kafka.getBootstrapServers());
    }

    @Test
    void theTopicIsPutRightFromTheDatabase_andWhatItNeverHeldIsReported() {
        WhitelistEntry approved = approvedEntry();
        WhitelistEntry revoked = approvedEntry();
        String stillApproved = states(revoked, 2).getLast();
        decisions.revoke(revoked.id(), SUPERVISOR);
        states(approved, 2);
        states(revoked, 3);

        job.run();
        assertThat(gauge(WhitelistRestatementJob.MISSING)).isZero();
        assertThat(gauge(WhitelistRestatementJob.UNFOUNDED)).isZero();

        publish(approved, LOST);
        publish(revoked, stillApproved);
        WhitelistEntry unknown = TestWhitelist.proposed().approve(TestWhitelist.bySupervisor(clock.instant()));
        publish(unknown, TestWhitelist.changedEvent(unknown));
        job.run();

        assertThat(gauge(WhitelistRestatementJob.MISSING)).isEqualTo(1);
        assertThat(gauge(WhitelistRestatementJob.UNFOUNDED)).isEqualTo(2);
        assertRestated(states(approved, 4).getLast(), "APPROVED");
        assertRestated(states(revoked, 5).getLast(), "REVOKED");

        job.run();
        assertThat(gauge(WhitelistRestatementJob.MISSING)).isZero();
        assertThat(gauge(WhitelistRestatementJob.UNFOUNDED)).as("only a new decision replaces the unknown approval")
                .isEqualTo(1);
    }

    private void assertRestated(String state, String status) {
        assertThat(contracts.validate(EventCatalog.AML_WHITELIST_ENTRY_CHANGED_V1, state)).isEmpty();
        assertThat(state).contains("\"actorUserId\":\"system:aml-whitelist-restatement\"",
                "\"status\":\"" + status + "\"", "\"decidedBy\":\"" + SUPERVISOR + "\"").doesNotContain(NOTE);
    }

    private WhitelistEntry approvedEntry() {
        WhitelistEntry proposal = proposals.propose(new ProposeWhitelistEntryCommand(storedAlert(),
                WhitelistReason.DIFFERENT_BIRTH_DATE, JustificationNote.of(NOTE),
                new WhitelistValidity(VALIDITY_DAYS), ANALYST));
        return decisions.approve(proposal.id(), SUPERVISOR);
    }

    private AlertId storedAlert() {
        UUID alert = UUID.randomUUID();
        UUID account = UUID.randomUUID();
        UUID event = UUID.randomUUID();
        topics.publish(EventCatalog.AML_ALERT_RAISED_V1.topic(), account.toString(), alertRaised(event,
                sanctionsPayload(rulesInForce.definitionOf(SanctionsScreeningParameters.RULE), alert, account)), event);
        await().atMost(WAIT).until(() -> jdbc.sql("SELECT count(*) FROM aml_alert_sanctions_match WHERE alert_id = ?")
                .param(alert).query(Long.class).single() == 1);
        return new AlertId(alert);
    }

    private void publish(WhitelistEntry entry, String state) {
        topics.publish(WHITELIST, entry.subject().match().toString(), state, UUID.randomUUID());
    }

    /** The match's states in order, once there are as many. */
    private List<String> states(WhitelistEntry entry, int count) {
        String key = entry.subject().match().toString();
        return topics.readUntil(WHITELIST, received -> received.stream()
                        .filter(message -> key.equals(TopicClient.text(message.key()))).count() >= count).stream()
                .filter(message -> key.equals(TopicClient.text(message.key())))
                .map(message -> TopicClient.text(message.value())).toList();
    }

    private int gauge(String name) {
        return (int) meters.get(name).gauge().value();
    }
}
