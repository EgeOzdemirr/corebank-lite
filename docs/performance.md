# Performance

A load test of transfers through the gateway, with k6 (`load-tests/k6/transfers.js`), run by `scripts/load-test.sh`.
The numbers below are from one laptop and one run each. They show where the system stands and catch large
regressions; they are not a capacity promise for other hardware.

## How it runs

```bash
./scripts/load-test.sh                    # 40 iterations per second, every limit as configured
docker compose -p corebank-perf down -v   # afterwards: removes that project and only its volumes
```

- **A compose project of its own,** `corebank-perf` (`LOAD_TEST_PROJECT`), with its own volumes and every host port
  moved by 10000 (`LOAD_TEST_PORT_OFFSET`; the gateway on `localhost:18083`). The stack you work with and its data are
  not touched, but it shares the machine: stop it first (`docker compose stop`), as for these runs.
- **k6 runs in its image** (`grafana/k6:2.4.0`, AGPL-3.0, used as a tool and never distributed) on the `edge` network,
  like the demo data: it reaches Keycloak and the gateway, never a service.
- **Setup:** 50 synthetic customers (`load-customer-001` ...) in Keycloak, two accounts each and one shared "hot"
  account, opened by `accountadmin1` with the same deposit. Names and TCKNs are synthetic.
- **Traffic:** each iteration is one customer's request with that customer's token: a balance read (10%), or a
  transfer from one of the customer's accounts to the hot account (20% of the rest) or to another customer's account.
  Amounts are 1.00 to 50.00 TRY, below the approval threshold, so every transfer posts at once (201 `POSTED`).
  Every transfer has its own `Idempotency-Key`.
- **Warm-up excluded:** the rate rises to the target over the warm-up (1 minute) and its requests are tagged
  `scenario=warmup`. Latencies, error rates and thresholds count only the measured phase (`scenario=measure`, 5
  minutes at a constant arrival rate). Logins are part of the traffic, tagged `login`, and are not in the latencies.
- **Thresholds** (a failed one fails the script): measured requests fail below 1%, transfer p95 below 1000 ms,
  balance read p95 below 500 ms, no 429, no transfer that did not post.
- **Afterwards:**
  - Money is conserved: k6 sums the balances of all load accounts and compares them with the opening deposits.
  - The script waits until the audit trail stops growing. It samples the trail's size every 5 seconds during the
    load, so the append rate can be read.
  - The script restarts account-service with its reconciliation every 10 seconds and reads, as `auditor1`, the first
    run that started after the load: every balance against its ledger and every posting balanced (ADR-0023). It fails
    unless the run is balanced and lists no imbalance.

## Machine

| | |
| --- | --- |
| Computer | MacBook Pro (Mac16,8), Apple M4 Pro, 14 cores (10 performance, 4 efficiency), 24 GB |
| Docker | Docker Desktop, engine 29.10.1; 14 CPUs and 7.7 GiB of memory for containers |
| Other containers running | none (the usual compose stack was stopped) |
| Code | commit 44b8dce with this change's script and compose fix, 2026-12-13 |

## Limits

The gateway's limits per user (ADR-0015) were **not changed**. The load is spread instead over 50 customers, one per
virtual user modulo 50:

| Limit | Configured | Highest load per customer |
| --- | --- | --- |
| Transfer writes per user | 5/s, burst 10 | about 2.2/s (run B) |
| Other requests per user | 20/s, burst 40 | about 0.3/s (run B) |

The **limit per client address** (50/s, burst 100) counts every request from one address. All of k6's requests come
from one container, so they share one address, while real clients come from many:

- **Run A** stays within it, with every limit as configured.
- **Runs B and C raised it** to 1000/s, burst 2000, in the `corebank-perf` project only
  (`LOAD_TEST_ADDRESS_REPLENISH_RATE`, `LOAD_TEST_ADDRESS_BURST_CAPACITY`). That is the only setting changed, and no
  committed configuration changes.

No run got a 429.

## Results

Latencies in milliseconds, measured phase only.

| | Run A | Run B | Run C |
| --- | --- | --- | --- |
| Gateway limit per address | 50/s, burst 100 (as configured) | **1000/s, burst 2000 (raised)** | **1000/s, burst 2000 (raised)** |
| Target rate | 40 iterations/s | 120 iterations/s | 120 iterations/s |
| Warm-up (excluded) + measured | 1 min + 5 min | 1 min + 5 min | 30 s + 3 min |
| Whole script, start to reconciliation | 7 min 48 s | 7 min 29 s | 4 min 52 s |
| Requests measured (rate) | 12 101 (40.3/s) | 35 878 (119.6/s) | 21 651 (120.3/s) |
| Failed requests | 0.00% | 0.00% | 0.00% |
| Transfers posted / not posted / outcome unknown | 10 808 / 0 / 0 | 32 190 / 0 / 0 | 19 447 / 0 / 0 |
| Transfer p50 / p90 / **p95** / p99 / max | 7.5 / 10.0 / **11.3** / 14.6 / 43.7 | 4.7 / 7.8 / **9.0** / 17.0 / 2040.9 | 4.6 / 6.9 / **7.7** / 11.6 / 41.1 |
| Balance read p50 / p90 / **p95** / p99 / max | 3.0 / 3.9 / **4.3** / 5.2 / 13.7 | 2.0 / 3.2 / **3.6** / 5.8 / 101.5 | 2.1 / 2.9 / **3.3** / 4.4 / 10.7 |
| Iterations k6 could not start on time | 0 | 224 (0.6%, whole run) | 0 |
| Money of the load accounts against their deposits | difference 0 | difference 0 | difference 0 |
| Reconciliation after the load | balanced, 0 imbalances (112 accounts, 12 226 postings) | balanced, 0 imbalances (314 accounts, 83 511 postings) | balanced, 0 imbalances (415 accounts, 104 710 postings) |

The reconciliation checks every account and posting in the project, so its counts include the earlier runs.

**Reading the results:**

- **Transfers are fast at these rates.** p95 stays around 10 ms. A transfer is a gRPC posting in account-service plus
  the outbox writes of both services, all in one round trip from the gateway.
- **Higher rate, lower latency.** p50 at 120/s is lower than at 40/s. Likely causes: run A ran first, on a freshly
  started project, and a busier machine keeps its cores at a higher clock. We do not read a trend into it.
- **One stall in run B.** A single transfer took 2.0 s, and while it lasted k6 could not start 224 iterations on time.
  p99 stayed at 17 ms. The run left no log line that explains it; a garbage collection pause in one of the JVMs is
  the likely cause.
- **The hot account was not a bottleneck.** It received about 21 transfers per second in run B, far below the roughly
  500 postings per second that one account can take (ADR-0003).

## Audit trail

The trail appends one record at a time across all instances, serialised by its head row (ADR-0011).

- **Runs A and B: it kept pace.** It appended 108 records/s in run A and 322 records/s in run B, three events per
  transfer (requested, approved, posted). The trail was complete a few seconds after the load.
- **Run C: its ceiling.** audit-service was stopped for the whole load (`LOAD_TEST_PAUSE_AUDIT=1`) and started
  afterwards, with nothing else running. It appended the backlog of **63 395 records in 27.6 s: about 2 300 records
  per second**, counted from the first appended record to the last, by `recorded_at`.
  - That backlog is every event of the run: 21 098 transfers × 3, plus 101 opened accounts.
  - The ceiling is about seven times run B's rate of events, so the trail is not the bottleneck at these rates.

## What the test found

- **The audit and notification consumers stopped for good after an authentication error.**
  - What happened: in one run Kafka was recreated under running services. It kept its log, and with it its SCRAM
    users, in the container then (a volume since 2026-12-24, ADR-0025), so it was formatted again and refused every client until kafka-init had run.
  - Effect: the consumers of audit-service and notification-service stopped on that error ("Fatal consumer
    exception") and stayed healthy while consuming nothing. The producers of the outbox relays retried and recovered
    alone.
  - Loss: none here. The consumers had read everything before Kafka was recreated, and what came after waited in
    Kafka until they were restarted. A Kafka that loses its storage loses events nobody has read yet.
  - Fixed on 2026-12-13 (`libs/consumers`): a refused consumer waits 10 seconds and retries from its committed
    offset, and `CorebankConsumerNotConsuming` fires when one has consumed nothing for 5 minutes (ADR-0010,
    ADR-0018). `RefusedConsumerE2EIT` shows it with Kafka's real users.
  - Detection: `scripts/load-test.sh` now fails when the audit trail did not grow during the load.
- **Kafka was recreated on an `up` that changed nothing.**
  - Cause: kafka and kafka-init built one image tag, and compose labels an image with the service it builds it for.
    The tag held whichever build finished last, so Kafka's image id changed between two `up`s of the same code.
  - Fix: kafka-init now has its own tag (`docker-compose.yml`). Three `up`s in a row recreated nothing.
