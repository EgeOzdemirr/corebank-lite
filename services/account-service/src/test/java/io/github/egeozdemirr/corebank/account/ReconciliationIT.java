package io.github.egeozdemirr.corebank.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.egeozdemirr.corebank.account.application.LedgerPostingService;
import io.github.egeozdemirr.corebank.account.application.OpenAccountCommand;
import io.github.egeozdemirr.corebank.account.application.OpenAccountService;
import io.github.egeozdemirr.corebank.account.application.PageQuery;
import io.github.egeozdemirr.corebank.account.application.PageResult;
import io.github.egeozdemirr.corebank.account.application.RunReconciliationService;
import io.github.egeozdemirr.corebank.account.application.port.ReconciliationRunReader;
import io.github.egeozdemirr.corebank.account.application.port.ReconciliationSnapshotReader;
import io.github.egeozdemirr.corebank.account.domain.account.Account;
import io.github.egeozdemirr.corebank.account.domain.account.AccountId;
import io.github.egeozdemirr.corebank.account.domain.account.CustomerId;
import io.github.egeozdemirr.corebank.account.domain.account.HolderName;
import io.github.egeozdemirr.corebank.account.domain.identity.Tckn;
import io.github.egeozdemirr.corebank.account.domain.ledger.Posting;
import io.github.egeozdemirr.corebank.account.domain.ledger.PostingId;
import io.github.egeozdemirr.corebank.account.domain.ledger.PostingType;
import io.github.egeozdemirr.corebank.account.domain.reconciliation.ReconciliationRun;
import io.github.egeozdemirr.corebank.account.domain.reconciliation.ReconciliationRunId;
import io.github.egeozdemirr.corebank.account.domain.reconciliation.ReconciliationRunSummary;
import io.github.egeozdemirr.corebank.account.infrastructure.context.AuthenticatedActorExtension;
import io.github.egeozdemirr.corebank.account.infrastructure.scheduling.ReconciliationJob;
import io.github.egeozdemirr.corebank.account.support.PostgresContainerConfiguration;
import io.github.egeozdemirr.corebank.account.support.SyntheticData;
import io.github.egeozdemirr.corebank.account.support.TestAccounts;
import io.micrometer.core.instrument.MeterRegistry;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;
import org.assertj.core.groups.Tuple;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The nightly reconciliation against PostgreSQL (ADR-0023), through the job's ShedLock proxy. The test breaks the books
 * on purpose, past the database's own guards, and repairs them afterwards; the property gives the class a Spring
 * context and so a database of its own, because other test classes assert that the whole ledger adds up to zero.
 */
@SpringBootTest(properties = "corebank.reconciliation.zone=Europe/Istanbul")
@Import(PostgresContainerConfiguration.class)
@ExtendWith({AuthenticatedActorExtension.class, OutputCaptureExtension.class})
class ReconciliationIT {

    private static final UUID TRY_FUNDING = UUID.fromString("00000000-0000-4000-8000-000000000001");
    private static final String IMBALANCES_METER = "corebank.reconciliation.imbalances";
    private static final int CONCURRENT_TRANSFERS = 200;
    private static final int RUNS_DURING_TRANSFERS = 5;

    @Autowired
    private ReconciliationJob job;

    @Autowired
    private RunReconciliationService service;

    @Autowired
    private ReconciliationSnapshotReader snapshotReader;

    @Autowired
    private ReconciliationRunReader runReader;

    @Autowired
    private OpenAccountService openAccountService;

    @Autowired
    private LedgerPostingService ledgerPostingService;

    @Autowired
    private JdbcClient jdbcClient;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private MeterRegistry meters;

    private final List<Runnable> repairs = new ArrayList<>();

    /**
     * lockAtLeastFor keeps a finished run's lock for a minute; each test starts as on a new night. The row is
     * released, not deleted: ShedLock remembers that it inserted the row and from then on only updates it.
     */
    @BeforeEach
    void releaseTheJobLock() {
        holdLockUntil("2000-01-01 00:00:00", "earlier-run");
    }

    @AfterEach
    void repairTheBooks() {
        repairs.forEach(Runnable::run);
        repairs.clear();
    }

    @Test
    void balancedBooks_giveABalancedRunOfTheSystemActor(CapturedOutput output) {
        Account first = openAccount("500.00");
        Account second = openAccount("250.00");
        transfer(first.id(), second.id(), "120.35");
        long successesBefore = runs("success");

        job.reconcile();

        Map<String, Object> run = latestRun();
        assertThat(run).containsEntry("actor", "system:reconciliation")
                .containsEntry("account_imbalances", 0).containsEntry("currency_imbalances", 0)
                .containsEntry("posting_imbalances", 0);
        assertThat((Long) run.get("accounts_checked")).isGreaterThanOrEqualTo(2);
        assertThat((Long) run.get("postings_checked")).isGreaterThanOrEqualTo(3);
        assertThat(imbalanceLines(run)).isZero();
        assertThat(runs("success")).isEqualTo(successesBefore + 1);
        assertThat(imbalancesMetric("account_balance")).isZero();
        assertThat(imbalancesMetric("currency_total")).isZero();
        assertThat(imbalancesMetric("posting_total")).isZero();
        assertThat(output).contains("Reconciliation balanced: runId=" + run.get("id"));
        // Written while the logging context holds a user (AuthenticatedActorExtension): JSON without it (ADR-0019).
        assertThat(output.getOut()).contains("\"ecs\"").doesNotContain("\"actorUserId\"")
                .doesNotContain(AuthenticatedActorExtension.ACTOR);
    }

    @Test
    void storedBalanceThatDiffersFromItsLedger_isFoundAndReportedWithoutPersonalData(CapturedOutput output) {
        Account account = openAccount("300.00");
        changeStoredBalance(account.id(), "1.25");

        job.reconcile();

        Map<String, Object> run = latestRun();
        assertThat(run).containsEntry("account_imbalances", 1).containsEntry("currency_imbalances", 0)
                .containsEntry("posting_imbalances", 0);
        Map<String, Object> line = singleLine(run);
        assertThat(line).containsEntry("check_type", "ACCOUNT_BALANCE")
                .containsEntry("subject", account.id().value().toString()).containsEntry("currency", "TRY");
        assertThat((BigDecimal) line.get("expected")).isEqualByComparingTo("300.00");
        assertThat((BigDecimal) line.get("recorded")).isEqualByComparingTo("301.25");
        assertThat(imbalancesMetric("account_balance")).isEqualTo(1);
        assertThat(output).contains("Reconciliation found imbalances: runId=" + run.get("id")
                        + " accountBalances=1 currencyTotals=0 postingTotals=0")
                .doesNotContain(account.iban().value()).doesNotContain(account.owner().holderName().value());
    }

    /** The database refuses such a posting (ADR-0002); the reconciliation must find it all the same. */
    @Test
    void postingThatDoesNotAddUpToZero_isFoundPerPostingAndPerCurrency() {
        UUID postingId = insertUnbalancedPosting("1.00", "0.40");

        job.reconcile();

        Map<String, Object> run = latestRun();
        assertThat(run).containsEntry("account_imbalances", 0).containsEntry("currency_imbalances", 1)
                .containsEntry("posting_imbalances", 1);
        List<Map<String, Object>> lines = lines(run);
        assertThat(lines).extracting(line -> line.get("check_type"), line -> line.get("subject"))
                .containsExactly(Tuple.tuple("CURRENCY_TOTAL", "TRY"),
                        Tuple.tuple("POSTING_TOTAL", postingId.toString()));
        assertThat(lines).allSatisfy(line ->
                assertThat((BigDecimal) line.get("recorded")).isEqualByComparingTo("-0.60"));
        assertThat(imbalancesMetric("currency_total")).isEqualTo(1);
        assertThat(imbalancesMetric("posting_total")).isEqualTo(1);
    }

    @Test
    void metric_followsTheLatestRun() {
        Account account = openAccount("10.00");
        changeStoredBalance(account.id(), "-0.01");
        job.reconcile();
        assertThat(imbalancesMetric("account_balance")).isEqualTo(1);

        repairTheBooks();
        releaseTheJobLock();
        job.reconcile();

        assertThat(imbalancesMetric("account_balance")).isZero();
    }

    /** Postings commit while the checks run; with one snapshot none of them may look like a difference. */
    @Test
    void postingsDuringARun_neverLookLikeImbalances() throws Exception {
        Account first = openAccount("10000.00");
        Account second = openAccount("10000.00");
        AtomicBoolean transfersRunning = new AtomicBoolean(true);
        List<ReconciliationRun> runsDuringTransfers = new ArrayList<>();

        try (ExecutorService postings = Executors.newSingleThreadExecutor()) {
            Future<?> transfers = postings.submit(() -> {
                for (int index = 0; index < CONCURRENT_TRANSFERS; index++) {
                    boolean forward = index % 2 == 0;
                    transfer(forward ? first.id() : second.id(), forward ? second.id() : first.id(), "3.17");
                }
                transfersRunning.set(false);
            });
            while (transfersRunning.get() || runsDuringTransfers.size() < RUNS_DURING_TRANSFERS) {
                runsDuringTransfers.add(service.reconcile());
            }
            transfers.get();
        }

        assertThat(runsDuringTransfers).hasSizeGreaterThanOrEqualTo(RUNS_DURING_TRANSFERS)
                .allSatisfy(run -> assertThat(run.imbalances()).isEmpty());
    }

    /** What GET /ops/reconciliation-runs reads (ADR-0023): the recorded run, as the job saw it. */
    @Test
    void recordedRun_isReadBackAsItWasFound() {
        Account account = openAccount("75.00");
        changeStoredBalance(account.id(), "0.05");
        insertUnbalancedPosting("3.00", "2.50");

        ReconciliationRun run = service.reconcile();

        assertThat(run.imbalances()).hasSize(3);
        assertThat(runReader.findById(run.id())).contains(run);
        assertThat(runReader.findLatest()).contains(run.summary());
        PageResult<ReconciliationRunSummary> firstPage = runReader.listNewestFirst(new PageQuery(0, 1));
        assertThat(firstPage.items()).containsExactly(run.summary());
        assertThat(firstPage.totalItems()).isEqualTo(recordedRuns());
        assertThat(runReader.findById(ReconciliationRunId.newId())).isEmpty();
    }

    @Test
    void runWhileAnotherInstanceHoldsTheLock_doesNothing() {
        holdLockUntil("2999-01-01 00:00:00", "other-instance");
        long runsBefore = recordedRuns();
        long successesBefore = runs("success");
        long failuresBefore = runs("failure");

        job.reconcile();

        assertThat(recordedRuns()).isEqualTo(runsBefore);
        assertThat(runs("success")).isEqualTo(successesBefore);
        assertThat(runs("failure")).isEqualTo(failuresBefore);
    }

    @Test
    void finishedRun_keepsItsLockForAWhile() {
        job.reconcile();

        Boolean heldForAMinute = jdbcClient.sql("SELECT lock_until - locked_at >= interval '1 minute' "
                        + "FROM shedlock WHERE name = 'reconciliation'")
                .query(Boolean.class).single();
        assertThat(heldForAMinute).isTrue();
    }

    @Test
    void recordedRuns_cannotBeChangedDeletedOrTruncated() {
        insertUnbalancedPosting("2.00", "1.00");
        job.reconcile();
        UUID runId = (UUID) latestRun().get("id");

        assertAppendOnly("UPDATE reconciliation_run SET accounts_checked = 0 WHERE id = :id", runId);
        assertAppendOnly("DELETE FROM reconciliation_run WHERE id = :id", runId);
        assertAppendOnly("UPDATE reconciliation_imbalance SET recorded = 0 WHERE run_id = :id", runId);
        assertAppendOnly("DELETE FROM reconciliation_imbalance WHERE run_id = :id", runId);
        assertThatThrownBy(() -> jdbcClient.sql("TRUNCATE reconciliation_imbalance").update())
                .isInstanceOf(DataAccessException.class).hasMessageContaining("append-only");
        assertThatThrownBy(() -> jdbcClient.sql("TRUNCATE reconciliation_run CASCADE").update())
                .isInstanceOf(DataAccessException.class).hasMessageContaining("append-only");
    }

    @Test
    void checks_refuseToRunOutsideOneRepeatableReadSnapshot() {
        assertThatThrownBy(snapshotReader::readFindings).isInstanceOf(IllegalTransactionStateException.class);

        TransactionTemplate readCommitted = new TransactionTemplate(transactionManager);
        readCommitted.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        assertThatThrownBy(() -> readCommitted.executeWithoutResult(status -> snapshotReader.readFindings()))
                .hasRootCauseInstanceOf(IllegalStateException.class).hasMessageContaining("repeatable-read");
    }

    private Account openAccount(String deposit) {
        return openAccountService.open(new OpenAccountCommand(CustomerId.newId(),
                new HolderName(SyntheticData.fullName()), new Tckn(SyntheticData.tckn()), TestAccounts.TRY,
                TestAccounts.money(deposit)));
    }

    private void transfer(AccountId from, AccountId to, String amount) {
        transactionTemplate.executeWithoutResult(status -> ledgerPostingService.post(Posting.between(
                PostingId.newId(), PostingType.TRANSFER, from, to, TestAccounts.money(amount), Instant.now())));
    }

    private void changeStoredBalance(AccountId account, String delta) {
        jdbcClient.sql("UPDATE account SET balance = balance + CAST(:delta AS NUMERIC) WHERE id = :id")
                .param("delta", delta).param("id", account.value()).update();
        repairs.add(() -> jdbcClient.sql(
                        "UPDATE account SET balance = balance - CAST(:delta AS NUMERIC) WHERE id = :id")
                .param("delta", delta).param("id", account.value()).update());
    }

    /**
     * A debit and a smaller credit on the TRY funding account. session_replication_role = replica switches the
     * database's triggers off for this transaction only, as someone with superuser rights could.
     */
    private UUID insertUnbalancedPosting(String debit, String credit) {
        UUID postingId = UUID.randomUUID();
        withTriggersOff(() -> {
            jdbcClient.sql("INSERT INTO posting (id, posting_type, posted_at) VALUES (:id, 'TRANSFER', now())")
                    .param("id", postingId).update();
            insertLine(postingId, "DEBIT", debit);
            insertLine(postingId, "CREDIT", credit);
        });
        repairs.add(() -> withTriggersOff(() -> {
            jdbcClient.sql("DELETE FROM ledger_entry WHERE posting_id = :id").param("id", postingId).update();
            jdbcClient.sql("DELETE FROM posting WHERE id = :id").param("id", postingId).update();
        }));
        return postingId;
    }

    private void insertLine(UUID postingId, String direction, String amount) {
        jdbcClient.sql("""
                        INSERT INTO ledger_entry (id, posting_id, account_id, direction, amount, currency, posting_type,
                                                  posted_at)
                        VALUES (:id, :postingId, :accountId, :direction, CAST(:amount AS NUMERIC), 'TRY', 'TRANSFER',
                                now())
                        """)
                .param("id", UUID.randomUUID()).param("postingId", postingId).param("accountId", TRY_FUNDING)
                .param("direction", direction).param("amount", amount).update();
    }

    private void withTriggersOff(Runnable statements) {
        transactionTemplate.executeWithoutResult(status -> {
            jdbcClient.sql("SET LOCAL session_replication_role = replica").update();
            statements.run();
        });
    }

    private void assertAppendOnly(String statement, UUID runId) {
        assertThatThrownBy(() -> jdbcClient.sql(statement).param("id", runId).update())
                .isInstanceOf(DataAccessException.class).hasMessageContaining("append-only");
    }

    private Map<String, Object> latestRun() {
        return jdbcClient.sql("SELECT * FROM reconciliation_run ORDER BY finished_at DESC, id DESC LIMIT 1")
                .query().singleRow();
    }

    private List<Map<String, Object>> lines(Map<String, Object> run) {
        return jdbcClient.sql("SELECT * FROM reconciliation_imbalance WHERE run_id = :id ORDER BY line_number")
                .param("id", run.get("id")).query().listOfRows();
    }

    private Map<String, Object> singleLine(Map<String, Object> run) {
        List<Map<String, Object>> lines = lines(run);
        assertThat(lines).hasSize(1);
        return lines.getFirst();
    }

    private long imbalanceLines(Map<String, Object> run) {
        return lines(run).size();
    }

    private long recordedRuns() {
        return jdbcClient.sql("SELECT COUNT(*) FROM reconciliation_run").query(Long.class).single();
    }

    private long imbalancesMetric(String check) {
        return (long) meters.get(IMBALANCES_METER).tag("check", check).gauge().value();
    }

    private long runs(String outcome) {
        return meters.get("corebank.jobs.run").tag("task", "reconciliation").tag("outcome", outcome).timer().count();
    }

    private void holdLockUntil(String lockUntil, String lockedBy) {
        jdbcClient.sql("""
                INSERT INTO shedlock (name, lock_until, locked_at, locked_by)
                VALUES ('reconciliation', CAST(:lockUntil AS timestamp), timestamp '2000-01-01 00:00:00', :lockedBy)
                ON CONFLICT (name) DO UPDATE SET lock_until = EXCLUDED.lock_until, locked_at = EXCLUDED.locked_at,
                                                 locked_by = EXCLUDED.locked_by
                """).param("lockUntil", lockUntil).param("lockedBy", lockedBy).update();
    }
}
