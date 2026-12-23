package io.github.egeozdemirr.corebank.aml.infrastructure.scheduling;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import io.github.egeozdemirr.corebank.aml.application.LoadSanctionsListService;
import io.github.egeozdemirr.corebank.aml.application.RecordAccountHolderService;
import io.github.egeozdemirr.corebank.aml.application.StoreAlertService;
import io.github.egeozdemirr.corebank.aml.domain.alert.AccountId;
import io.github.egeozdemirr.corebank.aml.domain.event.EventId;
import io.github.egeozdemirr.corebank.aml.domain.party.PartyName;
import io.github.egeozdemirr.corebank.aml.domain.rule.Money;
import io.github.egeozdemirr.corebank.aml.domain.rule.RuleDefinition;
import io.github.egeozdemirr.corebank.aml.domain.rule.RuleSet;
import io.github.egeozdemirr.corebank.aml.domain.rule.SanctionsScreeningParameters;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.AccountHolder;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.ListDigest;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.ListInForce;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.ListedName;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.PartyScreening;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.SanctionsAlert;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.SanctionsList;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.SanctionsListEntry;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.SanctionsScreening;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.SanctionsSource;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.ScreenedParty;
import io.github.egeozdemirr.corebank.aml.infrastructure.crypto.ProtectedColumn;
import io.github.egeozdemirr.corebank.aml.infrastructure.persistence.JdbcPersonalDataKeys;
import io.github.egeozdemirr.corebank.aml.infrastructure.sanctions.SanctionsListsInForce;
import io.github.egeozdemirr.corebank.aml.support.ConfiguredNameMatching;
import io.github.egeozdemirr.corebank.aml.support.KafkaContainerConfiguration;
import io.github.egeozdemirr.corebank.aml.support.PostgresContainerConfiguration;
import io.github.egeozdemirr.corebank.aml.support.TestMessages;
import io.github.egeozdemirr.corebank.aml.support.TopicClient;
import io.github.egeozdemirr.corebank.contracts.ContractSchemaValidator;
import io.github.egeozdemirr.corebank.contracts.EventCatalog;
import io.github.egeozdemirr.corebank.crypto.FieldCipher;
import io.micrometer.core.instrument.MeterRegistry;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Currency;
import java.util.List;
import java.util.UUID;
import java.util.stream.LongStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.testcontainers.kafka.KafkaContainer;

/**
 * Re-screening against a real database and broker (ADR-0031, K7). The shipped OFAC list is in force; an earlier version
 * is recorded beside it, which describes one entry as now, one differently and lacks another. The job runs only when
 * the test calls it.
 */
@SpringBootTest(properties = {"corebank.aml.rescreening.settle-time=0s",
    "corebank.aml.rescreening.initial-delay=1d"})
@Import({PostgresContainerConfiguration.class, KafkaContainerConfiguration.class})
class RescreeningIT {

    private static final Duration WAIT = Duration.ofSeconds(60);
    private static final Instant BEFORE = Instant.parse("2026-11-01T00:00:00Z");
    private static final Currency LIRA = Currency.getInstance("TRY");
    private static final String ALERTS = EventCatalog.AML_ALERT_RAISED_V1.topic();
    private static final int UNCHANGED = 0;
    private static final int CHANGED = 1;
    private static final int ADDED = 6;
    private static final int ON_TWO_LISTS = 4;

    @Autowired
    private KafkaContainer kafka;
    @Autowired
    private JdbcClient jdbc;
    @Autowired
    private RuleSet rulesInForce;
    @Autowired
    private SanctionsListsInForce lists;
    @Autowired
    private LoadSanctionsListService loading;
    @Autowired
    private RecordAccountHolderService recording;
    @Autowired
    private StoreAlertService alertStore;
    @Autowired
    private RescreeningJob job;
    @Autowired
    private FieldCipher cipher;
    @Autowired
    private JdbcPersonalDataKeys keys;
    @Autowired
    private MeterRegistry meters;

    private final ConfiguredNameMatching matching = new ConfiguredNameMatching();
    private TopicClient topics;

    @BeforeEach
    void connect() {
        topics = new TopicClient(kafka.getBootstrapServers());
    }

    @Test
    void aNewListVersion_alertsOnNewAndChangedEntriesOnce_andNotOnAnUnchangedOne() {
        PartyScreening before = screeningWith(earlierVersion());
        AccountHolder unchanged = recorded(listed(UNCHANGED).primaryName().value());
        AccountHolder changed = recorded(listed(CHANGED).primaryName().value());
        AccountHolder added = recorded(listed(ADDED).primaryName().value());
        AccountHolder unlisted = recorded(TestMessages.HOLDER_NAME);
        alertedBefore(before, unchanged);
        alertedBefore(before, changed);
        assertThat(before.screen(opening(added))).isEmpty();
        long knownBefore = matches("known");

        job.run();

        await().atMost(WAIT).untilAsserted(() -> {
            assertThat(alertsOn(changed)).isEqualTo(2);
            assertThat(alertsOn(added)).isOne();
        });
        assertThat(alertsOn(unchanged)).isOne();
        assertThat(alertsOn(unlisted)).isZero();
        assertThat(matches("known")).isEqualTo(knownBefore + 1);
        assertThat(publishedFor(added)).singleElement().satisfies(event -> {
            assertThat(new ContractSchemaValidator().validate(EventCatalog.AML_ALERT_RAISED_V1, event)).isEmpty();
            assertThat(event).contains("system:aml-rescreening", added.opening().toString(),
                    lists.of(SanctionsSource.OFAC_SDN).versionId().toString())
                    .doesNotContain(added.name().value());
        });

        long raised = matches("raised");
        job.run();
        assertThat(matches("raised")).isEqualTo(raised);
    }

    /** Detection alerts on both entries when the account opens; the first re-screening has nothing to add. */
    @Test
    void aHolderOnTwoLists_isAlertedOnOncePerEntry_byDetectionAlone() {
        UUID account = UUID.randomUUID();
        UUID opening = UUID.randomUUID();
        topics.publish(EventCatalog.ACCOUNT_OPENED_V1.topic(), account.toString(), TestMessages.withPayloadField(
                TestMessages.accountOpened(opening, account, TestMessages.OCCURRED_AT), "holderName",
                listed(ON_TWO_LISTS).primaryName().value()), opening);
        await().atMost(WAIT).until(() -> alertsOn(account) == 2 && holdersOf(account) == 1);
        long raisedBefore = matches("raised");
        long knownBefore = matches("known");

        job.run();
        job.run();

        assertThat(matches("raised")).isEqualTo(raisedBefore);
        assertThat(matches("known")).isEqualTo(knownBefore + 2);
        assertThat(alertsOn(account)).isEqualTo(2);
    }

    @Test
    void anOpenedAccountsHolder_isStoredFromTheTopic_encryptedOnly() {
        UUID account = UUID.randomUUID();
        UUID opening = UUID.randomUUID();
        long protectedBefore = protectedRows();

        topics.publish(EventCatalog.ACCOUNT_OPENED_V1.topic(), account.toString(),
                TestMessages.accountOpened(opening, account, TestMessages.OCCURRED_AT), opening);

        await().atMost(WAIT).until(() -> holdersOf(account) == 1);
        Collection<Object> row = jdbc.sql("SELECT * FROM screened_party WHERE account_id = ?").param(account).query()
                .singleRow().values();
        assertThat(row).contains(opening).noneSatisfy(value -> assertThat(value instanceof byte[] bytes
                ? new String(bytes, StandardCharsets.UTF_8) : String.valueOf(value)).contains("Sentetik"));
        byte[] name = jdbc.sql("SELECT holder_name FROM screened_party WHERE account_id = ?").param(account)
                .query((columns, number) -> columns.getBytes("holder_name")).single();
        assertThat(cipher.decrypt(name, ProtectedColumn.SCREENED_HOLDER_NAME, account))
                .isEqualTo(TestMessages.HOLDER_NAME);
        assertThat(protectedRows()).isGreaterThan(protectedBefore);
    }

    /** The shipped OFAC list as it was before: one entry had another name more, and one was not listed yet. */
    private ListInForce earlierVersion() {
        List<SanctionsListEntry> entries = new ArrayList<>(shipped().entries());
        SanctionsListEntry changed = listed(CHANGED);
        List<ListedName> names = new ArrayList<>(changed.names());
        names.add(new ListedName("Sentetik Eski Ad"));
        entries.set(CHANGED, new SanctionsListEntry(changed.entryId(), changed.partyType(), names));
        entries.remove(ADDED);
        SanctionsList earlier = new SanctionsList(SanctionsSource.OFAC_SDN, BEFORE, entries);
        return new ListInForce(loading.load(earlier, new ListDigest("e".repeat(64)), "system:sanctions-list-load")
                .version(), earlier);
    }

    private SanctionsList shipped() {
        return lists.lists().get(SanctionsSource.OFAC_SDN).list();
    }

    private SanctionsListEntry listed(int position) {
        return shipped().entries().get(position);
    }

    private PartyScreening screeningWith(ListInForce list) {
        RuleDefinition rule = rulesInForce.definitionOf(SanctionsScreeningParameters.RULE);
        return new PartyScreening(rule, new SanctionsScreening(matching.normaliser(), matching.matcher(),
                List.of(list)));
    }

    private AccountHolder recorded(String name) {
        AccountHolder holder = new AccountHolder(new AccountId(UUID.randomUUID()), new EventId(UUID.randomUUID()),
                LIRA, new PartyName(name));
        recording.record(holder);
        return holder;
    }

    private void alertedBefore(PartyScreening screening, AccountHolder holder) {
        SanctionsAlert alert = screening.screen(opening(holder)).getFirst();
        alertStore.store(new EventId(UUID.randomUUID()), alert);
    }

    private static ScreenedParty opening(AccountHolder holder) {
        return new ScreenedParty(holder.opening(), BEFORE, holder.account(), List.of(), Money.zero(LIRA),
                holder.name());
    }

    private long holdersOf(UUID account) {
        return jdbc.sql("SELECT count(*) FROM screened_party WHERE account_id = ?").param(account)
                .query(Long.class).single();
    }

    private long alertsOn(AccountHolder holder) {
        return alertsOn(holder.account().value());
    }

    private long alertsOn(UUID account) {
        return jdbc.sql("SELECT count(*) FROM aml_alert JOIN aml_alert_sanctions_match USING (alert_id) "
                + "WHERE account_id = ?").param(account).query(Long.class).single();
    }

    private List<String> publishedFor(AccountHolder holder) {
        String key = holder.account().toString();
        return topics.readUntil(ALERTS, received -> received.stream()
                        .anyMatch(message -> key.equals(TopicClient.text(message.key())))).stream()
                .filter(message -> key.equals(TopicClient.text(message.key())))
                .map(message -> TopicClient.text(message.value())).toList();
    }

    private long matches(String outcome) {
        return (long) meters.get(RescreeningJob.MATCHES).tag(RescreeningJob.OUTCOME, outcome).counter().count();
    }

    private long protectedRows() {
        return keys.rowsByKey().values().stream().flatMapToLong(LongStream::of).sum();
    }
}
