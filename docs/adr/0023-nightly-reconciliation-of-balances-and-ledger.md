# ADR-0023: A nightly reconciliation compares the balances with the ledger and records every run

- **Status:** Accepted
- **Date:** 2026-12-08

## Context

A customer account's balance is stored in its row and changed under a row lock by every posting (ADR-0003); the
ledger lines of the same posting are written in the same transaction. Funding accounts store no balance: theirs is
the signed sum of their lines. The database refuses a posting whose lines do not add up to zero and any change to
the ledger (ADR-0002). Each of these guards protects one write path. None of them notices a stored balance changed
outside a posting (a manual `UPDATE`, a bug in a later migration, a restore of one table from an older backup), or
ledger lines written while the triggers were switched off, as anyone with superuser rights can do.

The project guide asks for a nightly balance check that compares the ledger with the balances, and for its results at
an auditable endpoint, `/ops/reconciliation-runs`, which the monitoring component (P4) will read as an IT general
control. This ADR covers the check, its record, its metric, its alarm and the endpoint.

## Decision

**A nightly job in account-service.** `ReconciliationJob` runs at 02:00 Europe/Istanbul (`corebank.reconciliation.cron`,
`RECONCILIATION_CRON` for tests that need it more often), on one instance only under a ShedLock lock in
account-service's database, and records its runs as the system actor `system:reconciliation` (ADR-0008). The lock
table arrives with the job (V13); account-service had no job that needed one before.

**Three checks, each one aggregate query** over the view `ledger_signed_line` (credits positive, debits negative):

| Check | Finds | Covers |
| --- | --- | --- |
| `ACCOUNT_BALANCE` | a customer account whose stored balance is not the sum of its lines | a changed or restored balance, a posting that changed the balance without its lines or the other way round |
| `CURRENCY_TOTAL` | a currency whose lines do not add up to zero over the whole ledger | lines written past the posting trigger; funding accounts, whose balance is their lines |
| `POSTING_TOTAL` | a posting whose lines in one currency do not add up to zero | the same, pointing at the posting |

The second and third checks repeat what the database's trigger already enforces. That is the point of a
reconciliation: it is an independent control that does not trust the write path it checks.

**One snapshot.** `RunReconciliationService.reconcile` is one repeatable-read transaction, and the adapter refuses to
run its checks in any other (no transaction, or a weaker isolation). Postings keep running during the check; every
query and both counts see the same committed state, so a posting that commits halfway through can never look like a
difference. The run's record is inserted in the same transaction; it only adds new rows and cannot conflict with a
posting.

**Nothing is corrected.** A finding is reported, never repaired: corrections are new postings that a person decides
(ADR-0002).

**Every run is recorded once, when it has finished,** in `reconciliation_run` (times, actor, counts of checked accounts
and postings, number of imbalances per check) and `reconciliation_imbalance` (one line per difference: check, subject,
currency, expected and recorded amounts). The subject is an account id, a currency code or a posting id: no IBAN or
name, so findings can be logged, stored and shown without personal data. Both tables are append-only, by the same
triggers as the ledger, because they are audit evidence. A run that crashes leaves no record; the job metrics report
it (below).

**Logs** carry counts and the run id only: `Reconciliation balanced: runId=...` at INFO, or
`Reconciliation found imbalances: runId=... accountBalances=... currencyTotals=... postingTotals=...` at ERROR. The
differences are read from the run's record, not from the log.

**Metric and alarm.** `corebank.reconciliation.imbalances{check}` is the number of imbalances of the latest run, read
from the database at every scrape: a restart does not reset it and every instance reports the same run. It is zero
before the first run. `CorebankLedgerImbalance` (critical) fires as soon as it is above zero and ends when a later run
finds the books balanced. A run that finds imbalances is still a successful job; a run that could not finish is a
failed one, and a night without a run is a stale job, both reported by the existing job alarms (`task="reconciliation"`,
stale after 26 hours, ADR-0018). Grafana shows the latest run's counts per check.

**The endpoint.** `GET /ops/reconciliation-runs` lists the recorded runs newest first, in pages (`page`, `size` up to
100, `totalRuns`), each with its times, actor, checked counts, `balanced` and the number of imbalances per check. `GET
/ops/reconciliation-runs/{runId}` adds every difference: check, subject and the difference (since the amendment of
2026-12-27 without the expected and recorded amounts); an unknown id is 404 `RECONCILIATION_RUN_NOT_FOUND`. Both are
read-only and need `AUDIT_READ`, the role that already reads the audit trail (ADR-0021): the runs are control evidence
for auditors, not an operator's tool, and P4 reads them with an auditor's (or its own client's) token. Every other
method under `/ops` is refused. The gateway routes exactly these two paths to account-service with the standard rate
limit; any other `/ops` path stays unrouted (403), so the internal job names and operations that may come later are
not reachable from outside by accident. The endpoint answers what was recorded and nothing more: it starts no run,
because a run on request would let a caller load the database at will and would blur the nightly schedule the control
relies on.

## Options considered

| Option | For | Against |
| --- | --- | --- |
| **Nightly job, one repeatable-read snapshot, append-only run records (chosen)** | Independent of the write path; no false alarm from concurrent postings; evidence that cannot be rewritten | The checks read the whole ledger every night |
| Check each posting as it is written | Immediate | That is what the triggers already do; it cannot find what bypasses the write path |
| Check only customer balances | Smallest | Funding accounts and the ledger's own totals would go unchecked |
| Read committed, one query after the other | No long snapshot | The counts and the checks could see different states; a concurrent posting between two queries could make them disagree |
| Correct a difference automatically | Books balance again by themselves | A machine would decide which side is wrong; the guide's rule is that corrections are postings made by people |
| Publish an event per run | P4 could consume it | A new contract and topic for something P4 can read from the endpoint; can be added later as a new versioned topic |

## Consequences

- The run reads every ledger line once per check. With the covering index (V4) this takes seconds for the ledgers P1
  produces; a much larger ledger would compare against periodic per-account snapshots instead (ADR-0003's note).
- The findings of one run are held in memory before they are written. A run that found a difference on millions of
  accounts would need batching; at that point the books are broken anyway.
- The repeatable-read snapshot holds back vacuum for the length of a run, which is acceptable at night.
- `CorebankLedgerImbalance` has no automatic end other than a balanced run; after a correction, the next night's run
  (or a test environment's shorter schedule) clears it.
- The lines name accounts by id, so following up needs account-service's own data; nothing personal leaves it.

## Tests

- `ImbalanceTest`, `ReconciliationRunTest`: the findings, their counts per check and the run's rules.
- `RunReconciliationServiceTest` (in-memory ports): a balanced and an unbalanced run, recorded once, by
  `system:reconciliation`, nothing corrected.
- `ReconciliationIT` (PostgreSQL): balanced books give a balanced run; a stored balance changed with SQL is found
  with its expected and recorded amounts, and the ERROR line names the run but no IBAN or name; a posting written with
  the triggers off is found per currency and per posting; the metric follows the latest run; postings committed while
  runs are going on are never reported; a run while another instance holds the lock does nothing; the lock is kept for
  a minute after a run; run records cannot be updated, deleted or truncated; the checks refuse to run outside a
  repeatable-read transaction.
- `ReadReconciliationRunsServiceTest` (in-memory reader): pages pass through, an unknown run is not found.
- `ReconciliationRunControllerTest` (`@WebMvcTest`): the list and one run as JSON, paging limits (400), unknown id
  (404), no token (401), a token without `AUDIT_READ` (403), writes refused.
- `ReconciliationIT` also reads a recorded run back by id and in the list, with its lines in order.
- `GatewayIT`: both paths reach account-service with their query; `/ops` and other paths under it are not routed.
- `ReconciliationE2EIT`: with the job every ten seconds, a run after a posted transfer is listed through the gateway as
  balanced, by `system:reconciliation`, with no differences; an unknown run is 404; the account administrator gets 403
  and a request without a token 401.
- `infra/prometheus/tests/corebank-reconciliation.test.yml`: the alarm fires at once, survives a restart, reports
  several instances once and ends with a balanced run. `MetricsE2EIT` checks that a running account-service exports
  the metric.

## Amendment: the answer shows no balances (2026-12-27)

`GET /ops/reconciliation-runs/{runId}` showed the expected and the recorded amount of every difference. For
`ACCOUNT_BALANCE` these are a customer's balance, next to the account's id: an auditor, who may open no account
(ADR-0012), read it here, and without a record. The answer now holds the check, the subject and the difference only.

- **All three checks lose the two amounts.** A currency's and a posting's total must be zero, so their difference is the
  recorded amount and nothing is lost.
- **The database keeps both amounts** in `reconciliation_imbalance`, as evidence of what the run saw.
- **Whoever needs the balance** opens the account in account-service: an account administrator, with a reason and on
  record (ADR-0037).

**Looking at the runs is therefore no access to sensitive data and is not recorded.** They hold totals, identifiers and
differences. `docs/control-mapping.md` classifies them as outside BSY 13(3) for this reason. A field that shows a
balance, an IBAN or a name would end that, so `ReconciliationRunControllerTest.getRun_showsNoBalance` fixes the fields.

One case remains: if an account has a stored balance and not a single ledger line, the difference is the balance. The
books are broken then, and the finding cannot be stated without it.
