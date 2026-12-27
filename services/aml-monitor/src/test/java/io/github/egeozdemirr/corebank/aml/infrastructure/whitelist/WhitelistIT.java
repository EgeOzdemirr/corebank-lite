package io.github.egeozdemirr.corebank.aml.infrastructure.whitelist;

import static io.github.egeozdemirr.corebank.aml.support.TestAlerts.alertRaised;
import static io.github.egeozdemirr.corebank.aml.support.TestAlerts.sanctionsPayload;
import static io.github.egeozdemirr.corebank.aml.support.TestWhitelist.ANALYST;
import static io.github.egeozdemirr.corebank.aml.support.TestWhitelist.NOTE;
import static io.github.egeozdemirr.corebank.aml.support.TestWhitelist.SUPERVISOR;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import io.github.egeozdemirr.corebank.aml.application.AccountHolders;
import io.github.egeozdemirr.corebank.aml.application.DecideWhitelistEntryService;
import io.github.egeozdemirr.corebank.aml.application.EraseWhitelistNotesService;
import io.github.egeozdemirr.corebank.aml.application.PageQuery;
import io.github.egeozdemirr.corebank.aml.application.ProposeWhitelistEntryCommand;
import io.github.egeozdemirr.corebank.aml.application.ProposeWhitelistEntryService;
import io.github.egeozdemirr.corebank.aml.application.ReadWhitelistService;
import io.github.egeozdemirr.corebank.aml.application.RevealWhitelistNoteService;
import io.github.egeozdemirr.corebank.aml.application.WhitelistNotes;
import io.github.egeozdemirr.corebank.aml.domain.alert.AccountId;
import io.github.egeozdemirr.corebank.aml.domain.alert.AlertId;
import io.github.egeozdemirr.corebank.aml.domain.event.EventId;
import io.github.egeozdemirr.corebank.aml.domain.party.PartyName;
import io.github.egeozdemirr.corebank.aml.domain.rule.RuleSet;
import io.github.egeozdemirr.corebank.aml.domain.rule.SanctionsScreeningParameters;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.AccountHolder;
import io.github.egeozdemirr.corebank.aml.domain.staff.DataReader;
import io.github.egeozdemirr.corebank.aml.domain.staff.InvalidNoteException;
import io.github.egeozdemirr.corebank.aml.domain.staff.JustificationNote;
import io.github.egeozdemirr.corebank.aml.domain.staff.RevealReason;
import io.github.egeozdemirr.corebank.aml.domain.viewing.Viewer;
import io.github.egeozdemirr.corebank.aml.domain.whitelist.WhitelistConflictException;
import io.github.egeozdemirr.corebank.aml.domain.whitelist.WhitelistEntry;
import io.github.egeozdemirr.corebank.aml.domain.whitelist.WhitelistNotFoundException;
import io.github.egeozdemirr.corebank.aml.domain.whitelist.WhitelistReason;
import io.github.egeozdemirr.corebank.aml.domain.whitelist.WhitelistStatus;
import io.github.egeozdemirr.corebank.aml.domain.whitelist.WhitelistValidity;
import io.github.egeozdemirr.corebank.aml.infrastructure.persistence.JdbcPersonalDataKeys;
import io.github.egeozdemirr.corebank.aml.support.KafkaContainerConfiguration;
import io.github.egeozdemirr.corebank.aml.support.PostgresContainerConfiguration;
import io.github.egeozdemirr.corebank.aml.support.RecordedViews;
import io.github.egeozdemirr.corebank.aml.support.TestMessages;
import io.github.egeozdemirr.corebank.aml.support.TestWhitelist;
import io.github.egeozdemirr.corebank.aml.support.TopicClient;
import io.github.egeozdemirr.corebank.contracts.ContractSchemaValidator;
import io.github.egeozdemirr.corebank.contracts.EventCatalog;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.Currency;
import java.util.List;
import java.util.UUID;
import java.util.stream.LongStream;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.testcontainers.kafka.KafkaContainer;

/**
 * The whitelist against a real database and broker (ADR-0031): from a stored sanctions alert to a proposal, its
 * approval by somebody else, the outbox, the compacted topic and detection, which then suppresses the match. The note
 * is stored encrypted only, and the database refuses what the domain would refuse.
 */
@SpringBootTest
@Import({PostgresContainerConfiguration.class, KafkaContainerConfiguration.class})
class WhitelistIT {

    private static final Duration WAIT = Duration.ofSeconds(60);
    private static final int VALIDITY_DAYS = 30;
    private static final DataReader OVERSEER = new DataReader(SUPERVISOR, true);
    private static final PageQuery FIRST_PAGE = new PageQuery(0, 100);
    private static final Viewer VIEWER = RecordedViews.investigating(SUPERVISOR);
    private static final String ALERTS = EventCatalog.AML_ALERT_RAISED_V1.topic();
    private static final String WHITELIST = EventCatalog.AML_WHITELIST_ENTRY_CHANGED_V1.topic();
    private static final String SUPPRESSIONS = EventCatalog.AML_MATCH_SUPPRESSED_V1.topic();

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
    private ReadWhitelistService reads;
    @Autowired
    private RevealWhitelistNoteService notes;
    @Autowired
    private EraseWhitelistNotesService erasure;
    @Autowired
    private WhitelistNotes storedNotes;
    @Autowired
    private JdbcPersonalDataKeys keys;
    @Autowired
    private AccountHolders holders;
    @Autowired
    private Clock clock;

    private final ContractSchemaValidator contracts = new ContractSchemaValidator();
    private TopicClient topics;

    @BeforeEach
    void connect() {
        topics = new TopicClient(kafka.getBootstrapServers());
    }

    @Test
    void anApprovedMatch_isSuppressedByDetection_andEveryChangeIsPublished() {
        UUID account = UUID.randomUUID();
        WhitelistEntry approved = decisions.approve(propose(alertOn(account)).id(), SUPERVISOR);
        String key = approved.subject().match().toString();

        List<String> states = published(WHITELIST, key, 2);
        assertThat(states).allSatisfy(state -> assertThat(
                contracts.validate(EventCatalog.AML_WHITELIST_ENTRY_CHANGED_V1, state)).isEmpty())
                .noneSatisfy(state -> assertThat(state).contains(NOTE));
        assertThat(states.getFirst()).contains("\"status\":\"PROPOSED\"");
        assertThat(states.getLast()).contains("\"status\":\"APPROVED\"");

        // Detection reads the whitelist on its own, so payments go out until one meets the approval.
        await().atMost(WAIT).pollInterval(Duration.ofSeconds(2)).untilAsserted(() -> {
            pay(account);
            assertThat(suppressedOn(account)).isNotEmpty();
        });
        String suppression = suppressedOn(account).getFirst();
        assertThat(contracts.validate(EventCatalog.AML_MATCH_SUPPRESSED_V1, suppression)).isEmpty();
        assertThat(suppression).contains(approved.id().toString(), SUPERVISOR.value());
    }

    @Test
    void aProposal_isReadBackAsMade_withItsNoteEncryptedOnly() {
        WhitelistEntry proposed = propose(alertOn(UUID.randomUUID()));

        assertThat(reads.entry(proposed.id(), VIEWER)).isEqualTo(proposed);
        Collection<Object> row = jdbc.sql("SELECT * FROM sanctions_whitelist WHERE entry_id = ?")
                .param(proposed.id().value()).query().singleRow().values();
        assertThat(row).noneSatisfy(value -> assertThat(value instanceof byte[] bytes
                ? new String(bytes, StandardCharsets.ISO_8859_1) : String.valueOf(value)).contains("Passport"));
        assertThat(notes.reveal(proposed.id(), RevealReason.DECISION_REVIEW, OVERSEER).value()).isEqualTo(NOTE);
        assertThat(published(EventCatalog.AML_WHITELIST_NOTE_REVEALED_V1.topic(),
                proposed.subject().match().toString(), 1)).singleElement().satisfies(event -> {
                    assertThat(contracts.validate(EventCatalog.AML_WHITELIST_NOTE_REVEALED_V1, event)).isEmpty();
                    assertThat(event).contains("DECISION_REVIEW", SUPERVISOR.value()).doesNotContain("Passport");
                });
    }

    @Test
    void decisionsAreStored_andListedByStatus() {
        WhitelistEntry waiting = propose(alertOn(UUID.randomUUID()));
        WhitelistEntry rejected = decisions.reject(propose(alertOn(UUID.randomUUID())).id(), SUPERVISOR);
        WhitelistEntry revoked = decisions.revoke(
                decisions.approve(propose(alertOn(UUID.randomUUID())).id(), SUPERVISOR).id(), SUPERVISOR);

        assertThat(reads.entry(rejected.id(), VIEWER)).isEqualTo(rejected);
        assertThat(reads.entry(revoked.id(), VIEWER)).isEqualTo(revoked);
        assertThat(reads.withStatus(WhitelistStatus.PROPOSED, FIRST_PAGE, VIEWER).entries()).contains(waiting)
                .doesNotContain(rejected, revoked);
        assertThat(reads.withStatus(WhitelistStatus.REVOKED, FIRST_PAGE, VIEWER).totalEntries()).isPositive();
    }

    @Test
    void aMatchGetsOneOpenEntry_andTheDatabaseHoldsThatToo() {
        AlertId alert = alertOn(UUID.randomUUID());
        WhitelistEntry first = propose(alert);

        assertThatThrownBy(() -> propose(alert)).isInstanceOf(WhitelistConflictException.class);
        assertThatThrownBy(() -> jdbc.sql(copyOf("gen_random_uuid()", "status", "proposed_by"))
                .param(first.id().value()).update()).isInstanceOf(DataAccessException.class);
        decisions.approve(first.id(), SUPERVISOR);
        assertThatThrownBy(() -> propose(alert)).isInstanceOf(WhitelistConflictException.class);
    }

    @Test
    void theDatabaseRefusesASelfApproval_aChangedDecisionAndARemoval() {
        UUID proposed = propose(alertOn(UUID.randomUUID())).id().value();
        UUID rejected = decisions.reject(propose(alertOn(UUID.randomUUID())).id(), SUPERVISOR).id().value();

        assertRefused("UPDATE sanctions_whitelist SET status = 'APPROVED', decided_by = proposed_by, "
                + "decided_at = now(), ends_at = now() WHERE entry_id = ?", proposed);
        assertRefused("UPDATE sanctions_whitelist SET validity_days = 3650 WHERE entry_id = ?", proposed);
        assertRefused("UPDATE sanctions_whitelist SET note = '\\x00' WHERE entry_id = ?", proposed);
        assertRefused("UPDATE sanctions_whitelist SET status = 'APPROVED' WHERE entry_id = ?", rejected);
        assertRefused("UPDATE sanctions_whitelist SET decided_by = 'someone' WHERE entry_id = ?", rejected);
        assertRefused("DELETE FROM sanctions_whitelist WHERE entry_id = ?", rejected);
    }

    @Test
    void aDueNote_isErasedInPlace_andNoKeyProtectsItAnyMore() {
        WhitelistEntry rejected = decisions.reject(propose(alertOn(UUID.randomUUID())).id(), SUPERVISOR);
        long protectedBefore = protectedRows();
        assertThat(erasure.eraseDue(1)).isZero();

        Instant now = clock.instant();
        int erased = storedNotes.erase(now, now, Integer.MAX_VALUE);

        assertThat(erased).isPositive();
        assertThat(protectedRows()).isEqualTo(protectedBefore - erased);
        assertThatThrownBy(() -> notes.reveal(rejected.id(), RevealReason.AUDIT_SAMPLING, OVERSEER))
                .isInstanceOf(WhitelistNotFoundException.class);
        assertThat(reads.entry(rejected.id(), VIEWER)).isEqualTo(rejected);
    }

    @Test
    void aProposalsNote_mayNotNameTheAccountsHolder() {
        UUID account = UUID.randomUUID();
        AlertId alert = alertOn(account);
        holders.addIfAbsent(new AccountHolder(new AccountId(account), new EventId(UUID.randomUUID()),
                Currency.getInstance("TRY"), new PartyName("Passport Shows")), clock.instant());

        assertThatThrownBy(() -> propose(alert)).isInstanceOf(InvalidNoteException.class);

        assertThat(jdbc.sql("SELECT count(*) FROM sanctions_whitelist WHERE account_id = ?").param(account)
                .query(Integer.class).single()).isZero();
        assertThat(published(EventCatalog.AML_PARTY_NAME_REFUSED_V1.topic(), account.toString(), 1))
                .as("the refusal, which confirms the name, outlives the proposal it undid").singleElement()
                .satisfies(refusal -> {
                    assertThat(contracts.validate(EventCatalog.AML_PARTY_NAME_REFUSED_V1, refusal)).isEmpty();
                    assertThat(refusal).contains("\"alertId\":\"" + alert + "\"", ANALYST.value())
                            .doesNotContain("Passport");
                });
    }

    @Test
    void aProposal_needsAStoredSanctionsAlert() {
        assertThatThrownBy(() -> propose(new AlertId(UUID.randomUUID())))
                .isInstanceOf(WhitelistNotFoundException.class);
    }

    private WhitelistEntry propose(AlertId alert) {
        return proposals.propose(new ProposeWhitelistEntryCommand(alert, WhitelistReason.DIFFERENT_BIRTH_DATE,
                JustificationNote.of(NOTE), new WhitelistValidity(VALIDITY_DAYS), ANALYST));
    }

    /** A stored alert on the account and the first shipped entry, as detection raises it. */
    private AlertId alertOn(UUID account) {
        UUID alert = UUID.randomUUID();
        UUID event = UUID.randomUUID();
        topics.publish(ALERTS, account.toString(), alertRaised(event, sanctionsPayload(
                rulesInForce.definitionOf(SanctionsScreeningParameters.RULE), alert, account)), event);
        await().atMost(WAIT).until(() -> jdbc.sql("SELECT count(*) FROM aml_alert_sanctions_match WHERE alert_id = ?")
                .param(alert).query(Long.class).single() == 1);
        return new AlertId(alert);
    }

    private void pay(UUID target) {
        UUID event = UUID.randomUUID();
        UUID source = UUID.randomUUID();
        topics.publish(EventCatalog.TRANSFER_POSTED_V1.topic(), source.toString(), TestMessages.withPayloadField(
                TestMessages.transfer(event, UUID.randomUUID(), source, target, "1000.00", clock.instant()),
                "beneficiaryName", TestWhitelist.listedEntry().primaryName().value()), event);
    }

    private List<String> suppressedOn(UUID account) {
        return texts(topics.readFor(SUPPRESSIONS, Duration.ofSeconds(2)), account.toString());
    }

    private List<String> published(String topic, String key, int count) {
        return texts(topics.readUntil(topic, received -> texts(received, key).size() >= count), key);
    }

    private static List<String> texts(List<ConsumerRecord<byte[], byte[]>> messages, String key) {
        return messages.stream().filter(message -> key.equals(TopicClient.text(message.key())))
                .map(message -> TopicClient.text(message.value())).toList();
    }

    private long protectedRows() {
        return keys.rowsByKey().values().stream().flatMapToLong(LongStream::of).sum();
    }

    private void assertRefused(String change, UUID entry) {
        assertThatThrownBy(() -> jdbc.sql(change).param(entry).update()).isInstanceOf(DataAccessException.class);
    }

    /** Copies an entry under another id, as a proposal that raced it would arrive. */
    private static String copyOf(String id, String status, String proposedBy) {
        String kept = "account_id, list_source, list_entry_id, list_version_id, list_entry_digest, alert_id, "
                + "reason_code, note, validity_days, proposed_at";
        return "INSERT INTO sanctions_whitelist (entry_id, status, proposed_by, " + kept + ") SELECT " + id + ", "
                + status + ", " + proposedBy + ", " + kept + " FROM sanctions_whitelist WHERE entry_id = ?";
    }
}
