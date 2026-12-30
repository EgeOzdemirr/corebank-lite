**English** | [Türkçe](README.tr.md)

# corebank-lite

[![CI](https://github.com/EgeOzdemirr/corebank-lite/actions/workflows/ci.yml/badge.svg?branch=main)](https://github.com/EgeOzdemirr/corebank-lite/actions/workflows/ci.yml)
[![Quality gate](https://sonarcloud.io/api/project_badges/measure?project=EgeOzdemirr_corebank-lite&metric=alert_status)](https://sonarcloud.io/summary/new_code?id=EgeOzdemirr_corebank-lite)

A bank must never lose or invent money. Every transfer has to be booked twice (debit and credit) and balance to
zero, two concurrent requests must not overwrite each other's balance, every business change has to leave an auditable
event behind, and a later compliance component has to be able to read those events without anyone rewriting the
producers. **corebank-lite** is a small core banking system built around those guarantees: Spring Boot
microservices with a double-entry ledger, optimistic locking, a transactional outbox and versioned event contracts
designed from the first week for a transaction monitoring component that will live in the same repository.

> **No personal data is processed.** All names, TCKNs and IBANs are synthetic. TCKNs and IBANs satisfy their check
> digit algorithms but are generated at random, and IBANs use the unassigned bank code `99999`.

## Demo

![The management panel: a checker approves a large transfer, a reversal is requested and approved by a different checker, and the audit trail is verified](docs/demo/demo.gif)

The GIF (33 seconds) is recorded by `scripts/demo-gif.sh` in a compose project of its own, `corebank-demo`, which
the script deletes when it ends. Stop your own stack first (`docker compose stop`): Docker's memory does not hold
both, and the script refuses to start while yours runs.

```bash
./scripts/demo-gif.sh
```

A walk through the system after [Run it](#run-it), about ten minutes, with synthetic data only.

**1. Load the demo data.** One command opens three accounts and makes four transfers through the gateway, as a client
would ([scripts/demo-data.sh](scripts/demo-data.sh)); it runs in a container of its own, so the host needs no tools:

```bash
docker compose --profile demo run --rm demo-data
```

It prints each account and transfer with its id and status: `accountadmin1` opens two accounts for `customer1`
(Zeynep Arslan) and one for `customer2` (Mehmet Demir); `customer1` sends 1250.00 and 750.00 TRY to Mehmet, both below
the approval threshold of 50000.00 TRY and therefore `POSTED` at once, and 60000.00 TRY to her own savings account,
which waits for a checker (`PENDING_APPROVAL`); Mehmet sends 300.00 TRY back (`POSTED`). Every request carries a
correlation id starting with the run's `demo-<time>` prefix, printed first. Each run opens new accounts, so running it
again adds another set.

**2. Approve the large transfer (maker-checker).** Open the panel at <http://localhost:4200> and sign in as `checker1`
with the demo password. **Approvals** lists the 60000.00 transfer; approve it, confirm, and it is `POSTED`. Every look
of staff at transfers is recorded in the audit trail with a reason (ADR-0037); on this page it is always a transaction
review. The maker can never approve their own transfer, and a customer cannot sign in to the panel at all.

**3. Reverse a transfer (maker-checker again, ADR-0016).** Sign out, sign in as `reverser1`, open **Transfers**, choose
a reason for looking at them, filter by `POSTED`, and request the reversal of the 750.00 transfer with the reason
`DUPLICATE_TRANSFER`. Sign in as `checker2`: **Reversals** asks for a reason too and shows the pending request; approve
it. The reversal is `POSTED` and the transfer `REVERSED`: a new posting moves the money back, and the ledger keeps both
(ADR-0002).

**4. See the balances.** As `accountadmin1`, open **Accounts** and choose a reason, which is recorded in the audit trail
with every page you open (ADR-0037). It shows every account with its balance, Zeynep's and Mehmet's after the four
transfers and the reversal.

**5. Check the audit trail (ADR-0010, ADR-0011, ADR-0021).** As `auditor1`, open **Audit trail** and choose a
reason, which is recorded in the trail with every page you read. It lists every event of the steps above, newest first,
IBANs cut to their last four digits and names to initials. Filter by a correlation id the
script printed (for example `demo-<time>-duplicate`) to see one transfer's events, then **Verify the chain**:
`VALID`, with the number of records checked.

**6. Follow a transfer in Jaeger (ADR-0019).** At <http://localhost:16686>, search service `gateway` for
`POST /api/v1/transfers`: one trace runs from the gateway through transfer-service and the gRPC posting in
account-service, then through the outbox and Kafka to audit-service and notification-service.

**7. Look at Grafana (ADR-0018).** At <http://localhost:3000> (user `admin`, `GRAFANA_ADMIN_PASSWORD`), the dashboard
"corebank-lite overview" shows the traffic of the steps above, latency, the outbox, the review queues and the firing
alerts. "corebank-lite monitoring and controls" shows AML alerts and cases, the latest result of every IT control and
the state of the audit trail. Prometheus at <http://localhost:9095> lists the alert rules.

**8. Run the reconciliation (ADR-0023).** It compares every balance with the ledger at 02:00. To see a run now, let it
run every five minutes and recreate account-service:

```bash
grep -q "^RECONCILIATION_CRON=." .env || echo "RECONCILIATION_CRON=0 */5 * * * *" >> .env
docker compose up -d --wait account-service
```

Within five minutes Grafana shows the latest run as balanced, and so does the API (with the `token` helper of
Identity in [docs/inside-the-setup.md](docs/inside-the-setup.md), and `COREBANK_DEMO_USER_PASSWORD` exported from
`.env`):

```bash
curl -s -H "Authorization: Bearer $(token auditor1)" localhost:8083/ops/reconciliation-runs | jq '.runs[0]'
```

Delete the `RECONCILIATION_CRON` line from `.env` and recreate account-service to go back to the nightly run.

**9. Work a money laundering case (ADR-0028, ADR-0032).** A second command makes transfers that transaction monitoring
notices ([scripts/demo-alerts.sh](scripts/demo-alerts.sh)), waits for the alerts and prints them:

```bash
docker compose --profile demo run --rm demo-alerts
```

Zeynep sends 46500.00, 48000.00 and 49000.00 TRY from a new account, each just below the approval threshold: one alert
for structuring (R01), and one for each large transfer from a new account (R04). Mehmet sends 40000.00 TRY from an
account opened moments ago (R04). Another account is opened in a name from the synthetic EU sanctions list and gets a
payment from Mehmet: two alerts on the same listed entry (R05). Each run opens new accounts and adds another set.

In the panel, sign in as `amlanalyst1` with the AML staff's password (`COREBANK_AML_USER_PASSWORD`). **Alerts** lists the
queue once you have chosen why you look at it, which is recorded in the audit trail with every alert and case you open;
your own open case needs no reason (ADR-0038). Open an R05 alert and then a case from it: the other alert on the entry comes along. Take the case on and propose
its closure with a reason and a note. Sign in as `amlsupervisor1`: **Cases** opens with the closures that wait; open the
parties for a reason if you need them, then approve or send back. A case about Zeynep's R01 alert cannot be closed while
her R04 alerts are undecided: add them to the case or dismiss them.

A closed case has an evidence pack (ADR-0034): **Download the evidence pack** on its page saves it. This command checks
the downloaded file against the digest in the audit trail, which it reads as `auditor1`:

```bash
COREBANK_DEMO_USER_PASSWORD=$(grep '^COREBANK_DEMO_USER_PASSWORD=' .env | cut -d= -f2-) \
  scripts/verify-evidence-pack.sh ~/Downloads/case-<case id>.zip
```

The reasons people wrote down and the names and IBANs are in the pack encrypted, in two files with a key each. A key is
destroyed when its retention period ends; the pack can be checked before and after. `--open notes` asks for the notes'
key as `auditor1`, on record, and prints them:

```bash
COREBANK_DEMO_USER_PASSWORD=$(grep '^COREBANK_DEMO_USER_PASSWORD=' .env | cut -d= -f2-) \
  scripts/verify-evidence-pack.sh --open notes ~/Downloads/case-<case id>.zip
```

Names and IBANs are never opened for auditors. `--open parties` asks for their key as `amlsupervisor1`:

```bash
COREBANK_DEMO_USER_PASSWORD=$(grep '^COREBANK_DEMO_USER_PASSWORD=' .env | cut -d= -f2-) \
  COREBANK_AML_USER_PASSWORD=$(grep '^COREBANK_AML_USER_PASSWORD=' .env | cut -d= -f2-) \
  scripts/verify-evidence-pack.sh --open parties ~/Downloads/case-<case id>.zip
```

**10. Let the IT general controls find accounts that break the rules (ADR-0033).** The first command adds four synthetic
accounts to Keycloak: one with conflicting roles, one of an employee who left, one nobody owns and one nobody uses. The
restart starts the controls after a minute instead of at the next six-hour run; then `check` looks for every finding in
[scripts/itgc-violations.json](scripts/itgc-violations.json):

```bash
docker compose --profile demo run --rm itgc-violations seed
docker compose restart itgc-controls
sleep 90
docker compose --profile demo run --rm itgc-violations check
```

The unused account shows `no answer ... OBSERVED_TOO_SHORT` until this Keycloak has recorded logins for 60 days: before
that nobody can know who is unused, and the control says so instead of calling itself clean. `itgc-violations remove`
deletes the four accounts; the next run marks their findings as resolved.

The controls have an evidence pack too, for the whole audit period: every run and finding, how regularly each control
ran, and the access reviews. Whom they are about is encrypted in it, and only auditors are given the key. As `auditor1`,
this has a pack made, saves it, checks it against the audit trail and prints the encrypted part:

```bash
bash <<'EOF'
export COREBANK_DEMO_USER_PASSWORD=$(grep '^COREBANK_DEMO_USER_PASSWORD=' .env | cut -d= -f2-)
source scripts/demo-client.sh
pack=$(post "$(token auditor1)" /api/v1/itgc/evidence-packs evidence-pack "" | jq --raw-output .id)
curl --fail --silent --header "Authorization: Bearer $(token auditor1)" --output ~/Downloads/itgc-$pack.zip \
  "$GATEWAY_URL/api/v1/itgc/evidence-packs/$pack"
sleep 5
scripts/verify-evidence-pack.sh --open people ~/Downloads/itgc-$pack.zip
EOF
```

## Architecture

```mermaid
flowchart LR
    client([Client]) -->|REST| gateway[gateway]
    staff([Staff]) --> panel[frontend/panel<br/>Angular on nginx]
    panel -->|/api, /audit| gateway
    keycloak -. PKCE login .-> panel
    gateway --> account[account-service]
    gateway --> transfer[transfer-service]
    gateway --> audit
    gateway --> openBanking
    gateway -->|/api/v1/aml| aml
    gateway -->|/api/v1/itgc| itgc
    transfer -. gRPC .-> account
    openBanking -. gRPC lookups .-> account
    openBanking -. gRPC payment initiation .-> transfer
    keycloak[Keycloak<br/>realm corebank] -. JWT .-> gateway

    account --> accountDb[(PostgreSQL<br/>account, ledger_entry,<br/>outbox_event)]
    transfer --> transferDb[(PostgreSQL<br/>transfer, daily usage,<br/>outbox_event)]
    accountDb -->|outbox relay| kafka{{Kafka KRaft<br/>banking.*.v1 topics}}
    transferDb -->|outbox relay| kafka

    kafka --> audit[audit-service]
    audit --> auditDb[(PostgreSQL<br/>audit_record hash chain,<br/>processed_events)]
    kafka --> notification[notification-service]
    notification --> notificationDb[(PostgreSQL<br/>notification,<br/>processed_events)]
    openBanking[open-banking-service] --> openBankingDb[(PostgreSQL<br/>consent, payment,<br/>outbox_event)]
    openBankingDb -->|outbox relay| kafka
    kafka -. own consumer group .-> aml[services/aml-monitor<br/><i>P4, in progress</i>]
    kafka -. own consumer group .-> itgc[services/itgc-controls<br/><i>P4, in progress</i>]
    generator[tools/synthetic-generator<br/><i>P4, in progress</i>] -.-> aml
    customer[customer-service<br/><i>skeleton, not deployed</i>]

    contracts[[contracts<br/>JSON Schema + DTOs]] -.- account
    contracts -.- aml
    grpcContracts[[contracts-grpc<br/>.proto + stubs]] -.- account
    grpcContracts -.- transfer
```

| Module | State | Responsibility |
| --- | --- | --- |
| `contracts` | done | Versioned event schemas (JSON Schema) and generated DTOs, shared with `aml-monitor` |
| `contracts-grpc` | done | Versioned `.proto` of the internal ledger, account information and payment initiation APIs and generated gRPC stubs |
| `libs/crypto` | done | Field encryption, keyed hashes and key loading (ADR-0014), shared by account-, transfer- and audit-service; JDK and Tink only (ADR-0001) |
| `libs/evidence` | done | Evidence packs: the ZIP with its manifest, tables and reports, the encryption of confidential files and the keys of those (ADR-0034), shared by the services that make packs (ADR-0001) |
| `libs/consumers` | done | Kafka consumers and Kafka Streams applications that wait and retry when Kafka refuses them instead of stopping, and a metric per consumer that the alarm `CorebankConsumerNotConsuming` reads (ADR-0010, ADR-0018), shared by the services that consume events (ADR-0001) |
| `libs/jobs` | done | Metrics of scheduled jobs: runs, outcomes, last success and failure, staleness limit (ADR-0018), shared by the services that run scheduled jobs (ADR-0001) |
| `libs/security` | done | Access tokens of the servlet services: token rules and decoder, realm roles, 401/403 problem details, management chain, service account token for internal gRPC (ADR-0012, ADR-0013) |
| `libs/outbox` | done | The transactional outbox writer and its relay to Kafka, in order per partition key, with cleanup and backlog metric (ADR-0007), shared by the services that publish events (ADR-0001) |
| `services/account-service` | done | Account opening, double-entry ledger, balances, transactional outbox and its relay to Kafka, internal gRPC posting API, staff's looks at accounts to the audit trail (ADR-0037) |
| `services/transfer-service` | done | Transfers, state machine, maker-checker, limits, idempotency keys, posting via gRPC, outbox relay to Kafka, daily approval expiry, recovery of unknown posting outcomes, reversals with maker-checker, staff's looks at transfers and reversals to the audit trail (ADR-0037) |
| `services/customer-service` | skeleton | Customers, KYC status, synthetic TCKN validation; not deployed, left out of P1 ([P4 handover](docs/p4-handover.md)) |
| `services/gateway` | done | Single entry point: routing, rate limits per client address and per user in Redis, token check, refused requests to the audit trail (ADR-0036) |
| `services/audit-service` | done | Append-only, hash-chained audit trail of every event, chain verification endpoint, dead-letter topic |
| `services/notification-service` | done | Notifies both account holders of posted, failed and reversed transfers by simulated e-mail and SMS; no HTTP API |
| `services/open-banking-service` | done | Customers' consents for third party providers: the consent API for third parties and customers, ownership checked with account-service at authorisation, expiry job, granted and closed consents published, account information (accounts, balances, transactions) checked again against the consent and account-service on every read, and payment initiation: payments the customer authorises become transfers through transfer-service's payment initiation API, followed live, with the payee encrypted and erased once final (ADR-0026) |
| `frontend/panel` | done | Management panel for staff: Angular on unprivileged nginx, PKCE login, gateway on its own origin (ADR-0022) |
| `services/aml-monitor` | in progress (P4) | Transaction monitoring: rules in Kafka Streams, sanctions screening, risk score, cases with a second person's approval (ADR-0028). So far it reads the account and transfer topics in event time, once per event, dead-letters invalid events, and raises and stores the alerts of rules R01-R06 (structuring, pass-through, dormant and new accounts, sanctions screening, round trips) with their rule versions, and keeps each customer's risk score with its breakdown, which AML staff (`AML_ANALYST`, `AML_SUPERVISOR`) read through the gateway. A false sanctions match can be whitelisted: an analyst proposes, a supervisor approves, and later matches are recorded as suppressed; when a list changes, every account holder is screened again (ADR-0031). An alert is dismissed by one analyst with a reason (a sample is reviewed; never a sanctions alert) or worked as a case, whose closure a supervisor who has not worked on it approves (ADR-0032); parties are shown masked and opened in full only for a recorded reason. Every look at an alert, a case, a score or the whitelist is in the audit trail with its reason (ADR-0038). A case may end in the draft of a suspicious transaction report, which is simulated and sent nowhere. A closure leaves an evidence pack (PDF and CSV) whose digest is in the audit trail (ADR-0034). AML staff do all of this in the panel |
| `services/itgc-controls` | in progress (P4) | IT general controls of P1 and of the monitoring, independent of what they test: the service reads them and writes only to its own database (ADR-0033). So far it holds the versioned segregation of duties matrix and tests every account against it every six hours (ITGC-SOD-01) and against a synthetic human resources list: leavers, unowned and unused accounts, roles beyond the title (ITGC-AR-01). In an access review, reviewers decide for each account whether its access stays, never for their own; information security decides on the reviewers. ITGC-AR-01 follows up what should have been removed and reports two people who approved each other. It checks that every privileged account of Keycloak and PostgreSQL has a declared owner and reason (ITGC-AR-02), and that every change on `main` came through a pull request that somebody else approved and whose required checks were green (ITGC-CM-01, read from GitHub with an optional read-only token). Through the gateway it checks that the nightly reconciliation ran in the last 26 hours and balanced (ITGC-OPS-01) and that the audit chain and its index by subject hold (ITGC-OPS-02). From the events it checks that nobody approved their own transfer or reversal (ITGC-APP-01) and that every closed case was approved, for a reason, by somebody who had not worked on it (ITGC-APP-02); an event it cannot read is a finding, never left out. ITGC-DAT-01 checks that the records and keys of decided alerts were deleted when their retention period ended, and not before. Every verdict is on a versioned audit period; what happened before it is listed apart. A risk the owner accepted, such as the missing second developer, stays in every report as accepted, with its reason, its compensating controls and its end. Each run keeps its findings and a repeatable sample, and its result enters the audit chain; and an evidence pack of the whole period is made on request, whose digest is in the audit trail (ADR-0034) |
| `tools/synthetic-generator` | in progress (P4) | Synthetic events with labelled suspicious patterns, so P4 runs and is measured without P1 (ADR-0028). It writes accounts and posted transfers, checked against the schemas and the same for a seed, with structuring, pass-through, dormant and new account patterns and their near misses, to files or to Kafka |
| `infra/k8s` | done | Kustomize manifests of the services, run locally on kind (ADR-0027) |
| `e2e-tests` | done | End-to-end tests of the whole system as containers, and the panel in a browser (`-Pe2e`) |
| `load-tests` | done | k6 load test of transfers through the gateway, with a reconciliation afterwards ([performance](docs/performance.md)) |

## Run it

Prerequisites: Docker with Compose, and `openssl` for the keys. A JDK 21 is needed only to run the tests or a service
outside Docker; `curl` and `jq` only for the API examples below.

### Start everything

Create `.env` from the example and generate every key and password it leaves empty. Each line adds its key only if
`.env` has no value for it yet, so running the lines again never replaces one:

```bash
[ -f .env ] || cp .env.example .env
scripts/update-env.sh
grep -q "^POSTGRES_ADMIN_PASSWORD=." .env || echo "POSTGRES_ADMIN_PASSWORD=$(openssl rand -hex 24)" >> .env
grep -q "^ACCOUNT_DB_PASSWORD=." .env || echo "ACCOUNT_DB_PASSWORD=$(openssl rand -hex 24)" >> .env
grep -q "^TRANSFER_DB_PASSWORD=." .env || echo "TRANSFER_DB_PASSWORD=$(openssl rand -hex 24)" >> .env
grep -q "^AUDIT_DB_PASSWORD=." .env || echo "AUDIT_DB_PASSWORD=$(openssl rand -hex 24)" >> .env
grep -q "^NOTIFICATION_DB_PASSWORD=." .env || echo "NOTIFICATION_DB_PASSWORD=$(openssl rand -hex 24)" >> .env
grep -q "^OPEN_BANKING_DB_PASSWORD=." .env || echo "OPEN_BANKING_DB_PASSWORD=$(openssl rand -hex 24)" >> .env
grep -q "^AML_DB_PASSWORD=." .env || echo "AML_DB_PASSWORD=$(openssl rand -hex 24)" >> .env
grep -q "^ITGC_DB_PASSWORD=." .env || echo "ITGC_DB_PASSWORD=$(openssl rand -hex 24)" >> .env
grep -q "^ACCOUNT_PII_KEYS=." .env || echo "ACCOUNT_PII_KEYS=1:$(openssl rand -base64 32)" >> .env
grep -q "^ACCOUNT_TCKN_INDEX_KEY=." .env || echo "ACCOUNT_TCKN_INDEX_KEY=$(openssl rand -base64 32)" >> .env
grep -q "^TRANSFER_PII_KEYS=." .env || echo "TRANSFER_PII_KEYS=1:$(openssl rand -base64 32)" >> .env
grep -q "^TRANSFER_IDEMPOTENCY_HMAC_KEY=." .env || echo "TRANSFER_IDEMPOTENCY_HMAC_KEY=$(openssl rand -base64 32)" >> .env
grep -q "^AUDIT_PII_KEYS=." .env || echo "AUDIT_PII_KEYS=1:$(openssl rand -base64 32)" >> .env
grep -q "^AUDIT_SUBJECT_INDEX_KEY=." .env || echo "AUDIT_SUBJECT_INDEX_KEY=$(openssl rand -base64 32)" >> .env
grep -q "^OPEN_BANKING_PII_KEYS=." .env || echo "OPEN_BANKING_PII_KEYS=1:$(openssl rand -base64 32)" >> .env
grep -q "^AML_PII_KEYS=." .env || echo "AML_PII_KEYS=1:$(openssl rand -base64 32)" >> .env
grep -q "^ITGC_PII_KEYS=." .env || echo "ITGC_PII_KEYS=1:$(openssl rand -base64 32)" >> .env
grep -q "^AML_IBAN_INDEX_KEY=." .env || echo "AML_IBAN_INDEX_KEY=$(openssl rand -base64 32)" >> .env
grep -q "^REDIS_TRANSFER_SERVICE_PASSWORD=." .env || echo "REDIS_TRANSFER_SERVICE_PASSWORD=$(openssl rand -hex 24)" >> .env
grep -q "^REDIS_GATEWAY_PASSWORD=." .env || echo "REDIS_GATEWAY_PASSWORD=$(openssl rand -hex 24)" >> .env
grep -q "^KEYCLOAK_ADMIN_PASSWORD=." .env || echo "KEYCLOAK_ADMIN_PASSWORD=$(openssl rand -hex 24)" >> .env
grep -q "^COREBANK_DEMO_USER_PASSWORD=." .env || echo "COREBANK_DEMO_USER_PASSWORD=$(openssl rand -hex 24)" >> .env
grep -q "^COREBANK_AML_USER_PASSWORD=." .env || echo "COREBANK_AML_USER_PASSWORD=$(openssl rand -hex 24)" >> .env
grep -q "^COREBANK_ITGC_USER_PASSWORD=." .env || echo "COREBANK_ITGC_USER_PASSWORD=$(openssl rand -hex 24)" >> .env
grep -q "^COREBANK_INFOSEC_USER_PASSWORD=." .env || echo "COREBANK_INFOSEC_USER_PASSWORD=$(openssl rand -hex 24)" >> .env
grep -q "^TRANSFER_SERVICE_CLIENT_SECRET=." .env || echo "TRANSFER_SERVICE_CLIENT_SECRET=$(openssl rand -hex 24)" >> .env
grep -q "^OPEN_BANKING_SERVICE_CLIENT_SECRET=." .env || echo "OPEN_BANKING_SERVICE_CLIENT_SECRET=$(openssl rand -hex 24)" >> .env
grep -q "^DEMO_TPP_CLIENT_SECRET=." .env || echo "DEMO_TPP_CLIENT_SECRET=$(openssl rand -hex 24)" >> .env
grep -q "^AUDIT_SERVICE_CLIENT_SECRET=." .env || echo "AUDIT_SERVICE_CLIENT_SECRET=$(openssl rand -hex 24)" >> .env
grep -q "^ITGC_CONTROLS_CLIENT_SECRET=." .env || echo "ITGC_CONTROLS_CLIENT_SECRET=$(openssl rand -hex 24)" >> .env
grep -q "^GRAFANA_ADMIN_PASSWORD=." .env || echo "GRAFANA_ADMIN_PASSWORD=$(openssl rand -hex 24)" >> .env
grep -q "^KAFKA_ADMIN_PASSWORD=." .env || echo "KAFKA_ADMIN_PASSWORD=$(openssl rand -hex 24)" >> .env
grep -q "^KAFKA_ACCOUNT_SERVICE_PASSWORD=." .env || echo "KAFKA_ACCOUNT_SERVICE_PASSWORD=$(openssl rand -hex 24)" >> .env
grep -q "^KAFKA_TRANSFER_SERVICE_PASSWORD=." .env || echo "KAFKA_TRANSFER_SERVICE_PASSWORD=$(openssl rand -hex 24)" >> .env
grep -q "^KAFKA_AUDIT_SERVICE_PASSWORD=." .env || echo "KAFKA_AUDIT_SERVICE_PASSWORD=$(openssl rand -hex 24)" >> .env
grep -q "^KAFKA_NOTIFICATION_SERVICE_PASSWORD=." .env || echo "KAFKA_NOTIFICATION_SERVICE_PASSWORD=$(openssl rand -hex 24)" >> .env
grep -q "^KAFKA_OPEN_BANKING_SERVICE_PASSWORD=." .env || echo "KAFKA_OPEN_BANKING_SERVICE_PASSWORD=$(openssl rand -hex 24)" >> .env
grep -q "^KAFKA_AML_MONITOR_PASSWORD=." .env || echo "KAFKA_AML_MONITOR_PASSWORD=$(openssl rand -hex 24)" >> .env
grep -q "^KAFKA_ITGC_CONTROLS_PASSWORD=." .env || echo "KAFKA_ITGC_CONTROLS_PASSWORD=$(openssl rand -hex 24)" >> .env
grep -q "^KAFKA_GATEWAY_PASSWORD=." .env || echo "KAFKA_GATEWAY_PASSWORD=$(openssl rand -hex 24)" >> .env
grep -q "^KAFKA_SYNTHETIC_GENERATOR_PASSWORD=." .env || echo "KAFKA_SYNTHETIC_GENERATOR_PASSWORD=$(openssl rand -hex 24)" >> .env
```

The appended lines override the empty ones copied from `.env.example`. Every service has a database role and password
of its own, and PostgreSQL's administrator, which no service uses, another one (ADR-0029); `scripts/update-env.sh`
does nothing on a new `.env` and moves one from before ADR-0029 (see [Update after `git pull`](#update-after-git-pull)).
Keep the keys: data encrypted with a lost key cannot be read again
(ADR-0014). Then start everything with one command:

```bash
docker compose up -d --build --wait
```

It builds the services from source (P1's six and P4's aml-monitor and itgc-controls) and starts them with
PostgreSQL 18, Redis 8 (TLS, ACL), Kafka 4 (KRaft), the
versioned topics, Keycloak 26, the development certificates, Prometheus, Grafana, Jaeger and the management panel, and
returns once every one is healthy. The services are built inside Docker by the root `Dockerfile` (ADR-0024); the first
build downloads Maven's dependencies into a build cache and takes a few minutes, later ones reuse it. Each service gets
only its own keys and passwords from `.env`, and compose waits for each one's readiness before starting those that
call it. [Demo](#demo) walks through the system from here.

| Open | Address | Sign in with |
| --- | --- | --- |
| Management panel (staff) | <http://localhost:4200> | `checker1`, `reverser1`, `accountadmin1`, `auditor1` and `COREBANK_DEMO_USER_PASSWORD`; AML staff `amlanalyst1`, `amlsupervisor1` and `COREBANK_AML_USER_PASSWORD`; control reviewers `itgcreviewer1`, `itgcreviewer2` and `COREBANK_ITGC_USER_PASSWORD`; information security `infosecofficer1`, `infosecofficer2` and `COREBANK_INFOSEC_USER_PASSWORD` |
| Gateway (the API for clients) | <http://localhost:8083> | a token of a demo user (Identity in [docs/inside-the-setup.md](docs/inside-the-setup.md)) |
| AML API (`/api/v1/aml`, through the gateway) | <http://localhost:8083> | a token of `amlanalyst1`, `amlanalyst2` or `amlsupervisor1` with `COREBANK_AML_USER_PASSWORD` |
| ITGC API (`/api/v1/itgc`, through the gateway) | <http://localhost:8083> | a token of `itgcreviewer1` or `itgcreviewer2` with `COREBANK_ITGC_USER_PASSWORD`, or of `auditor1`; for access reviews also of `infosecofficer1` or `infosecofficer2` with `COREBANK_INFOSEC_USER_PASSWORD` |
| Keycloak admin console | <http://localhost:8180> | `admin` and `KEYCLOAK_ADMIN_PASSWORD` (master realm) |
| Grafana | <http://localhost:3000> | `admin` and `GRAFANA_ADMIN_PASSWORD` |
| Prometheus (alert rules under Alerts) | <http://localhost:9095> | - |
| Jaeger (traces) | <http://localhost:16686> | - |

The passwords are in `.env`: `grep '^COREBANK_DEMO_USER_PASSWORD=.' .env | tail -n 1 | cut -d= -f2-` prints the demo
users' one.

### Update after `git pull`

```bash
scripts/update-stack.sh --with-env
```

With `--with-env` the script first runs `scripts/update-env.sh`, which can also run on its own. That one moves a
`.env` from before ADR-0029, when every service used PostgreSQL's one user, to a role per service: the administrator
keys get that user's name and password, and every `*_DB_USERNAME` and `*_DB_PASSWORD` gets the service's role and a
new random password. It also gives `AML_PII_KEYS` and `AML_IBAN_INDEX_KEY` (ADR-0030),
`ITGC_PII_KEYS` (ADR-0034) and `AUDIT_SUBJECT_INDEX_KEY` (ADR-0039) random keys, and
`COREBANK_AML_USER_PASSWORD` (ADR-0028), `COREBANK_ITGC_USER_PASSWORD`, `COREBANK_INFOSEC_USER_PASSWORD`,
`ITGC_CONTROLS_CLIENT_SECRET` and `KAFKA_ITGC_CONTROLS_PASSWORD` (ADR-0033), `AUDIT_SERVICE_CLIENT_SECRET`
(ADR-0035) and `KAFKA_GATEWAY_PASSWORD` (ADR-0036) random passwords, if they have no value, and never replaces a key that has one. It changes `.env` in place (keep a copy outside the repository), prints no password or key, and does nothing when
the `.env` needs no change. `postgres-databases` then creates the roles and hands each its database, with every row
kept.

Then it updates the running system and keeps its data volumes: it builds what changed while the old containers still
run, stops them, and recreates every one from this revision's images and settings. The stop is a step of its own
because Kafka must not stop while aml-monitor's detection runs (ADR-0028), which `docker compose up --force-recreate`
alone would do. Recreating is needed: Docker Compose 2.38 rebuilt the services' images but left their containers
running the old ones, so they ran the old code (Compose 5.8 recreated them). Kafka, Redis and Keycloak run small
images with the repository's scripts and realm inside (`infra/kafka`, `infra/redis`, `infra/keycloak`), so a changed
script or realm is part of the new image (ADR-0024); Prometheus, Grafana and the blackbox exporter read their settings
from `infra/` when they start. Kafka's events, consumer offsets and dead letters are in a volume (ADR-0025) and
outlive the update, detection's state with them. CI's "Compose upgrade test" starts the previous revision with its
demo data, runs this command over it and checks that every container runs the image just built, that Kafka lost
nothing and that a pattern begun before the update still raises its alert.

### Stop and clean up

```bash
docker compose stop        # stops everything; `docker compose up -d --wait --no-recreate` starts it again with its data
```

```bash
docker compose down        # removes the containers and networks, keeps the data volumes
```

```bash
docker compose down -v     # also deletes the volumes: the databases, Kafka's events and Prometheus's and Grafana's data
```

Keycloak keeps nothing in a volume and imports its realm again on every start. Kafka's volume belongs to the databases:
delete both or neither. Without it `kafka-init` creates the topics again and aml-monitor announces the sanctions
whitelist again from its database (ADR-0031), but events nobody had read are gone. The development certificates stay
in `infra/tls/generated/` until they are renewed or deleted.

### On Kubernetes (kind)

The same images also run on a local [kind](https://kind.sigs.k8s.io/) cluster from the Kustomize manifests in
`infra/k8s/` (ADR-0027): the services under the restricted Pod Security Standard with read-only root file systems,
probes on the management ports, requests and limits, and network policies that let only the gateway reach the
services. Needs `kind` and `kubectl` and the same `.env`. kind publishes the gateway and Keycloak on the ports compose
uses, so stop the compose stack first:

```bash
docker compose stop
```

```bash
./scripts/kind-up.sh
```

It creates the cluster `corebank-lite`, builds and loads the images, creates the Secrets from `.env` (nothing is
written to a file) and waits until everything is ready, about five to ten minutes the first time; run it again after
a change. The gateway answers on `http://localhost:8083` and Keycloak on `http://localhost:8180`, so the Demo's
commands work unchanged. `kubectl -n corebank get pods` shows the pods; Prometheus is reached with
`kubectl -n corebank port-forward deploy/prometheus 9095:9090`. Remove the cluster, its databases included, and start
the compose stack again:

```bash
kind delete cluster --name corebank-lite
```

```bash
docker compose up -d --wait --no-recreate
```

### Inside the setup

How the setup works, from its networks and ports to keys, certificates, Kafka's users, monitoring and
tracing: [docs/inside-the-setup.md](docs/inside-the-setup.md).

## Technical decisions

- [ADR-0001: Event contracts are designed for the transaction monitoring component](docs/adr/0001-event-contracts-designed-for-transaction-monitoring.md)
- [ADR-0002: Ledger immutability is enforced in the database as well as in the application](docs/adr/0002-ledger-immutability-enforced-in-database.md)
- [ADR-0003: Funding balances are derived from the ledger; customer accounts are row-locked in id order](docs/adr/0003-hot-account-contention.md)
- [ADR-0004: transfer-service calls account-service over gRPC; postings are idempotent on a caller-chosen id](docs/adr/0004-internal-posting-api-grpc.md)
- [ADR-0005: Transfer lifecycle across a remote posting](docs/adr/0005-transfer-lifecycle-across-a-remote-posting.md)
- [ADR-0006: Idempotency keys in Redis, with the database as the second guard](docs/adr/0006-idempotency-keys-in-redis-and-the-database.md)
- [ADR-0007: Outbox relay to Kafka](docs/adr/0007-outbox-relay-to-kafka.md)
- [ADR-0008: Scheduled jobs run once per cluster under ShedLock and act as named system actors](docs/adr/0008-scheduled-jobs-shedlock-and-system-actors.md)
- [ADR-0009: A transfer is reversed by a compensating posting, at most once](docs/adr/0009-compensating-reversal-posting.md)
- [ADR-0010: Event consumers deduplicate on the event id, retry without skipping, and dead-letter only invalid events](docs/adr/0010-event-consumers-deduplication-retries-and-dead-letter-topics.md)
- [ADR-0011: The audit trail is an append-only hash chain with a stored head](docs/adr/0011-hash-chained-audit-trail.md)
- [ADR-0012: Identity comes from Keycloak; the actor is the token's subject, roles are fixed and separated](docs/adr/0012-identity-keycloak-roles-and-actor.md)
- [ADR-0013: The internal gRPC API needs TLS and transfer-service's service account token](docs/adr/0013-internal-grpc-authentication-and-tls.md)
- [ADR-0014: Personal data is encrypted per field, the TCKN is also stored as a keyed blind index](docs/adr/0014-pii-field-encryption-and-key-management.md)
- [ADR-0015: One API gateway checks the token first, then limits requests per user in Redis](docs/adr/0015-api-gateway-token-check-and-per-user-rate-limit.md)
- [ADR-0016: A transfer is reversed only through a maker-checker request with a fixed reason code](docs/adr/0016-transfer-reversal-maker-checker.md)
- [ADR-0017: CI resolves dependencies in one job and builds offline](docs/adr/0017-ci-resolves-dependencies-once-and-builds-offline.md)
- [ADR-0018: Metrics on a separate management port, Prometheus rules and Grafana](docs/adr/0018-metrics-on-a-separate-management-port.md)
- [ADR-0019: Distributed tracing with OpenTelemetry, across the outbox, and JSON logs](docs/adr/0019-distributed-tracing-and-json-logs.md)
- [ADR-0020: The management panel logs staff in with its own public client, authorization code and PKCE](docs/adr/0020-management-panel-login-pkce-staff-only.md)
- [ADR-0021: Audit records are listed for viewers with IBANs and names masked, and every read is recorded](docs/adr/0021-audit-records-api-masked-for-viewers.md)
- [ADR-0022: The panel is served by nginx, which forwards the gateway's paths and reads its settings at start-up](docs/adr/0022-panel-served-by-nginx-on-the-gateway-origin.md)
- [ADR-0023: A nightly reconciliation compares the balances with the ledger and records every run](docs/adr/0023-nightly-reconciliation-of-balances-and-ledger.md)
- [ADR-0024: The services run in docker compose, built from source inside Docker](docs/adr/0024-services-run-in-compose-built-from-source.md)
- [ADR-0025: Kafka accepts only TLS with a SCRAM user per service](docs/adr/0025-kafka-tls-and-scram-users.md)
- [ADR-0026: Open banking consents in their own service](docs/adr/0026-open-banking-consents.md)
- [ADR-0027: Kubernetes manifests with Kustomize, run locally on kind](docs/adr/0027-kubernetes-manifests-for-kind.md)
- [ADR-0028: Transaction monitoring and IT general controls are two services fed by Kafka, and run without P1](docs/adr/0028-transaction-monitoring-and-it-controls-architecture.md)
- [ADR-0029: A database role per service](docs/adr/0029-a-database-role-per-service.md)
- [ADR-0030: Personal data in transaction monitoring](docs/adr/0030-personal-data-in-transaction-monitoring.md)
- [ADR-0031: Sanctions screening against synthetic lists in the publishers' formats](docs/adr/0031-sanctions-screening.md)
- [ADR-0032: Alert triage and cases with a second person's approval](docs/adr/0032-alert-triage-and-cases.md)
- [ADR-0033: IT general controls that are independent of what they control](docs/adr/0033-independent-it-general-controls.md)
- [ADR-0034: Evidence packs whose digest is in the audit trail](docs/adr/0034-evidence-packs.md)
- [ADR-0035: Keycloak's login and administration events are in the audit trail](docs/adr/0035-identity-events-in-the-audit-trail.md)
- [ADR-0036: Requests refused with 401 or 403 are in the audit trail, and no answer waits for their record](docs/adr/0036-refused-requests-in-the-audit-trail.md)
- [ADR-0037: What staff look at is on record with a reason, and nothing is shown without the record](docs/adr/0037-staff-views-of-customer-data.md)
- [ADR-0038: Who looked at an AML case is on record, and the assigned analyst is not asked why](docs/adr/0038-aml-views.md)
- [ADR-0039: Audit records are found by what they are about, through an index that can be built again](docs/adr/0039-audit-records-by-subject.md)

Further decisions in code, each enforced by a test:

- **Money** is a value object: `BigDecimal`, scale 2, `HALF_EVEN`, always with a currency. `double`/`float` fail the
  build (Checkstyle).
- **Double-entry ledger:** every posting has at least two lines that sum to zero. The domain rejects unbalanced
  postings, and a deferred PostgreSQL constraint trigger rejects them at commit even if application code is bypassed.
  Ledger rows are append-only: UPDATE, DELETE and TRUNCATE are rejected by triggers (ADR-0002).
- **Balances** depend on the account type (ADR-0003). Customer accounts keep a materialised balance that cannot go
  below zero; postings lock them in account id order (`SELECT ... FOR NO KEY UPDATE`), so concurrent postings neither
  lose updates nor deadlock, and `@Version` remains as a second guard. The bank's funding accounts (the contra side of
  opening deposits) may go negative and do not store a balance at all: it is derived from the ledger, so concurrent
  openings never contend for their row.
- **Internal posting API (gRPC, ADR-0004):** transfer-service looks up customer accounts and posts transfers through
  `LedgerService`. `PostTransfer` is idempotent on the caller's posting id, also for concurrent retries, so a timeout
  can be retried without moving money twice. Errors carry a stable code in `google.rpc.ErrorInfo`. `ReverseTransfer`
  moves a transfer's money back with a compensating `REVERSAL` posting, idempotent on its own id and at most once
  per transfer (enforced by the database, ADR-0009); transfer-service calls it only for an approved reversal
  (ADR-0016).
- **Payment initiation API (gRPC, ADR-0026):** transfer-service's `PaymentInitiationService` turns a payment that a
  customer authorised in open-banking-service into an ordinary transfer: the customer is the maker, the channel is
  `OPEN_BANKING`, ownership, limits and maker-checker apply, and the payment id is the idempotency key. Only the
  realm role `PAYMENT_INITIATION` reaches its two methods, and a token with that role is refused by the transfer HTTP
  API. The relaying service is recorded as `initiatingClientId` on the transfer and in every transfer event, so the
  audit trail shows it next to the maker. The customer API refuses the `OPEN_BANKING` channel (400
  `CHANNEL_NOT_ALLOWED`).
- **Transactional outbox and relay (ADR-0007):** events are written in the same transaction as the business change
  (`AccountOpened` with the account, transfer events with the transfer). Every instance of both services runs a relay that claims outbox rows with `FOR UPDATE SKIP LOCKED` in insertion
  order and publishes them at least once; one partition key's events never overtake each other, also with several
  instances, and events written during a Kafka outage are published in order once Kafka is back. Published rows are
  deleted after 7 days. Payloads never reach a log, not even on a failed send.
- **Transfer state machine:** CREATED -> PENDING_APPROVAL (above the approval threshold) -> APPROVED -> POSTED, with
  FAILED and REVERSED as error paths. One table in `TransferStatus` defines every allowed step; any other step throws
  `InvalidStateTransitionException`, and a test covers all 36 status pairs.
- **Maker-checker:** a transfer needs a checker only if its amount is **strictly greater than** the approval
  threshold; an amount equal to the threshold is approved automatically and has no checker (`checkerUserId` is null in
  events). The maker can neither approve nor reject; a rejection is FAILED/`REJECTED_BY_CHECKER`. Approval must happen
  within the Istanbul business day of the request; later the transfer expires (FAILED/`APPROVAL_EXPIRED`), either when
  someone acts on it or at 00:05 the next day by a job that runs on one instance only (ShedLock) and is published as
  the system actor `system:approval-expiry` (ADR-0008).
- **Limits per currency:** approval threshold, single transaction limit and daily limit come from configuration and
  must satisfy threshold <= single <= daily (checked at startup). The daily total counts per Europe/Istanbul business
  day, is reserved atomically per source account, and is given back only when a transfer fails (ADR-0005).
- **Idempotency (ADR-0006):** two layers. Redis holds each key with a request fingerprint, an owner token and the
  stored response for 24 h (a running request holds it for at most 60 s); only the owner may store the answer or
  release the key, checked atomically in Lua. Key names and fingerprints are HMACs, the fingerprint and response are
  encrypted and bound to their key, and Redis speaks only TLS to named ACL users. The key is released only after a 5xx with nothing committed; a 202 for
  an unknown posting outcome is stored, because a retry that created a second transfer could pay twice. The database
  is the second guard: `(maker_user_id, idempotency_key)` is unique, so a second transfer with the same key is refused
  even if Redis is bypassed. Redis down means 503 (fail closed).
- **Posting outcomes (ADR-0005):** the transfer is recorded before account-service is called and updated after it,
  never inside one transaction. Only a definite rejection fails a transfer; an unknown outcome (timeout, internal
  error, 5 s budget spent) leaves it APPROVED with HTTP 202, because failing it could make the client pay twice.
  A recovery job posts such transfers again with the same posting id, 30 s after approval and then with growing waits
  (1 min up to 1 h); after 10 unknown outcomes the transfer goes to the review queue as `RECOVERY_EXHAUSTED`.
- **Reversals (ADR-0016):** only a POSTED transfer, within 30 days of its posting, for its full amount, and never
  twice. A user with `TRANSFER_REVERSE` asks with one of five reason codes (no free text); a checker with
  `TRANSFER_APPROVE` who is neither the requester nor the transfer's checker approves or rejects. One reversal per
  transfer may be pending or approved at a time (a partial unique index); after a rejection a new one may be asked
  for. Approval posts the compensating posting with the reversal id as posting id: POSTED reverses the transfer, a
  definite refusal (for example `INSUFFICIENT_FUNDS`) rejects the reversal, an unknown outcome answers 202 and the
  recovery job posts it again with the same id. The daily limit is not given back. Four events
  (`TransferReversalRequested`, `...Approved`, `...Rejected`, `TransferReversed`) carry both maker-checker pairs.
- **Audit trail (ADR-0010, ADR-0011):** audit-service consumes every catalog topic as
  `corebank.audit-service.audit-trail` and records each event once (`processed_events`), with the message exactly as
  published, in a SHA-256 hash chain. The message is stored encrypted and the hash covers the ciphertext, so the chain
  is verified without any key (ADR-0014). Appends take turns on one locked chain head, triggers refuse UPDATE, DELETE and
  TRUNCATE, and `GET /audit/verify` reports the first changed, missing or cut-off record. Invalid events go to
  `banking.dlt.audit-service` with an ERROR line (event id, topic, error type); database errors are retried without
  limit, so nothing is skipped silently. Auditors can search the trail by account, transfer, customer, alert, case or
  whitelist entry, for example for who looked at a case; the index behind it holds keyed hashes only and is checked
  against the chain (ADR-0039).
- **Nightly reconciliation (ADR-0023):** at 02:00 Istanbul time, on one instance under ShedLock, account-service
  compares every customer account's stored balance with the sum of its ledger lines and adds up the ledger per
  currency and per posting, all in one repeatable-read snapshot, so postings running meanwhile are never reported.
  Each run is recorded once, append-only, with every difference by account id, currency or posting id; nothing is
  corrected automatically. `CorebankLedgerImbalance` fires while the latest run found a difference. Auditors read
  the runs at `/ops/reconciliation-runs` through the gateway.
- **Notifications (ADR-0010, ADR-0016):** notification-service consumes the posted, failed and reversed topics as
  `corebank.notification-service.transfer-notifications`. A posted transfer notifies the sender (e-mail and SMS) and
  the beneficiary (e-mail), a failed one only the sender; a reversed one tells the sender the money came back
  (e-mail) and the beneficiary it was taken back (e-mail and SMS), never why or by whom. The channels per message are
  configuration. Texts show
  masked IBANs (last four digits), the amount and the transfer id, never a name. Addresses are synthetic and
  unreachable (`.invalid`, `+999`), the senders only log, and the `notification` table keeps no address or text.
  A redelivered event notifies once; invalid events go to `banking.dlt.notification-service`.
- **Layering** (`api -> application -> domain`, infrastructure behind ports) is enforced by ArchUnit.

## Tests and quality

`./mvnw verify` runs everything below except the panel's checks, which run with npm in `frontend/panel`. Any violation fails the build, locally and in CI.

| Gate | Tool |
| --- | --- |
| Style, naming, no magic numbers, no floating point money | Checkstyle |
| Code smells, copy-paste detection | PMD, CPD |
| Bug patterns | SpotBugs |
| Unit and slice tests | JUnit 5, AssertJ, Mockito, Spring `@WebMvcTest` |
| Integration tests against real PostgreSQL, Redis and Kafka | Testcontainers |
| Layer rules | ArchUnit |
| Event contract conformance | JSON Schema validation of the outbox payload |
| Line coverage of at least 80% | JaCoCo |
| Secrets | gitleaks (pre-commit hook and CI) |
| Prometheus configuration, alert rules and their unit tests | promtool (CI job "Monitoring rules") |
| Documentation names only configuration that exists; `.env` commands add a key only if missing | `scripts/check-documented-env-names.sh` (CI job "Documentation checks") |
| README.md and README.tr.md have the same headings | `scripts/check-readme-translation.sh` (CI job "Documentation checks") |
| The services' images in compose and in e2e have the same runtime lines | `scripts/check-service-images.sh` (CI job "Documentation checks", ADR-0024) |
| The whole system starts with one command; only the gateway reaches the services | `scripts/compose-smoke.sh` (CI job "Compose smoke test", ADR-0015, ADR-0024) |
| Shell scripts | ShellCheck (CI job "Documentation checks") |
| Panel: formatting, unit tests, production build, runtime dependency audit, image smoke test | Prettier, Vitest, `npm audit`, `scripts/smoke-test.sh` (CI job "Panel (Angular)") |
| Bugs, vulnerabilities, code smells, duplication and coverage of the services and the panel, judged by the "Sonar way" quality gate | SonarCloud (CI job "SonarCloud analysis") |

**SonarCloud** ([project page](https://sonarcloud.io/summary/new_code?id=EgeOzdemirr_corebank-lite)) analyses
every pull request and every push to main after the build and panel jobs, with their coverage reports (JaCoCo for
the services, Vitest's lcov for the panel). A red quality gate fails CI. The gate judges new code; the overall
duplication of about 10% comes from classes that services copy instead of sharing, which is deliberate and not
hidden from the analysis (ADR-0001, amendment of 2026-12-08). The analysis needs the repository secret `SONAR_TOKEN`
and runs only in CI.

In CI only the job "Resolve dependencies" downloads from Maven Central, and only when a pom changed; the build and
end-to-end jobs run Maven offline from its cache, so they cannot hit Maven Central's rate limit (ADR-0017).

**End-to-end tests** (`e2e-tests`, only with `-Pe2e`; CI runs them in three parallel jobs, those of transaction
monitoring and those of access rights and IT controls in one each) build an image of each service from its jar and its `Dockerfile` (Temurin 21 JRE,
non-root UID 10001, OpenShift compatible) and run the whole system with PostgreSQL, Redis, Kafka, Keycloak and Jaeger.
Every request goes through the gateway with its default limits, as a client's would; only the rate limit test uses a
second gateway with small buckets. The browser tests also build the panel's image and run Playwright
(`e2e-tests/browser`, image `mcr.microsoft.com/playwright`, whose version must equal `@playwright/test` in its
`package.json`):

```bash
./mvnw -Pe2e -pl e2e-tests -am verify -DskipTests   # skips the services' own tests, not the end-to-end ones
./mvnw -Pe2e -pl e2e-tests -am verify -DskipTests -Dgroups=aml   # only the tests of transaction monitoring
./mvnw -Pe2e -pl e2e-tests -am verify -DskipTests -Dgroups=controls   # only those of access rights and IT controls
```

- A posted transfer: five events in one valid audit chain, three notifications, balances moved.
- A transfer without funds: `FAILED` with `INSUFFICIENT_FUNDS`, audited, only the sender notified.
- An audit record changed in the database: `/audit/verify` answers `BROKEN` at that record.
- No service or gateway log contains a name, TCKN or IBAN that the tests sent.
- The gateway in front of the services: realm tokens reach all three services through it, no token gets 401, a
  user over the limit gets 429. Called directly, a service still refuses a request without a token.
- Roles: a token's subject is the actor in the audit trail; a customer cannot debit another customer's account or
  approve their own transfer.
- Reversals: approved by a second checker, the money moves back and the transfer is `REVERSED`; rejected, the
  transfer stays `POSTED` and a new request is accepted. Both holders are notified of the reversal. The customer gets
  the 404 of a missing reversal, never its reason code; the requester and the transfer's checker cannot decide it.
- Recovery after a crash: account-service is frozen, so the approval answers 202 `APPROVED`; transfer-service is
  killed and started again, the recovery job posts the transfer, and the money moves exactly once.
- An alert's way to a decision: a payment to a listed name raises an alert that nobody may dismiss; an analyst makes it
  a case, opens the parties for a reason and proposes the closure; the approval is refused while another alert of the
  customer is undecided, and then given by a supervisor. Every step is in the audit trail under the person who took it.
- The panel in a browser: a checker approves a transfer; an analyst works an alert as a case and a supervisor closes it.
- Tracing: one transfer is one trace in Jaeger, through the gateway, transfer-service, the gRPC posting call into
  account-service, and the consumers in audit-service and notification-service; no span holds a name or IBAN.
- Metrics: every management port serves health and Prometheus metrics without personal data, and every application
  metric an alarm rule reads is exported by a service.
- The panel in a browser: a checker signs in with PKCE and approves a transfer from the approval queue; every
  gateway call carries the token and no cookie, and nothing is left in the browser's storage.
- Open banking: a third party's consent is authorised by its customer; account information follows the consent; a
  payment the customer authorises becomes a transfer on the `OPEN_BANKING` channel, and its payee is erased.
- Kafka: only TLS and the services' SCRAM users get in, each only to its own topics (ACLs); a consumer that Kafka
  refuses keeps retrying and, once accepted again, records every event it missed.
- Reconciliation: a run after transfers finds no imbalance and is listed through the gateway.

Current numbers (end of P1, CI on main, 2026-12-13; integration tests run against Testcontainers):

| Module | Tests | Line coverage | Branch coverage |
| --- | --- | --- | --- |
| contracts | 82 | 100% | n/a |
| libs/crypto | 37 | 93.9% | 100% |
| libs/outbox | 9 unit + 15 integration | 95.8% | 78.9% |
| libs/jobs | 11 | 100% | 94.4% |
| libs/consumers | 10 | 100% | 71.4% |
| libs/security | 27 | 98.2% | 81.2% |
| gateway | 31 unit + 53 integration | 97.5% | 95.5% |
| account-service | 287 unit + 104 integration | 99.6% | 92.5% |
| transfer-service | 484 unit + 173 integration | 97.7% | 86.6% |
| audit-service | 150 unit + 33 integration | 99.1% | 93.0% |
| notification-service | 70 unit + 18 integration | 100% | 93.6% |
| open-banking-service | 178 unit + 41 integration | 98.2% | 82.6% |
| e2e-tests | 111 end-to-end, in 17 classes | n/a | n/a |

### Performance

`scripts/load-test.sh` runs a k6 load test of transfers through the gateway in a compose project of its own
(`corebank-perf`, its own volumes and ports), then checks that money is conserved and that a reconciliation run after
the load finds no imbalance. Full method, machine and numbers: [docs/performance.md](docs/performance.md).

| Run (MacBook Pro M4 Pro, Docker with 14 CPUs and 7.7 GiB; 1 min warm-up excluded, 5 min measured) | Transfer p95 | Balance read p95 | Failed | Imbalances |
| --- | --- | --- | --- | --- |
| A: 40 iterations/s, 50 customers, every gateway limit as configured | 11.3 ms | 4.3 ms | 0 | 0 |
| B: 120 iterations/s, 50 customers, limit per client address raised to 1000/s in the test project only | 9.0 ms | 3.6 ms | 0 | 0 |

Per-user limits were never changed; the load is spread over 50 customers instead. Run B needs the higher limit per
client address because every k6 request comes from one container. The audit trail kept pace in both runs, and its
ceiling, measured on a backlog, is about 2 300 records per second.

## P1 status

P1, the mini core banking system, is complete (2026-12-13). Its acceptance criteria and their evidence:

| Criterion | Evidence |
| --- | --- |
| The whole system starts with one command | `docker compose up -d --build --wait` ([Run it](#run-it)), checked by [`scripts/compose-smoke.sh`](scripts/compose-smoke.sh) in CI (ADR-0024) |
| Line coverage above 80%, SonarCloud quality gate green | JaCoCo gate in `./mvnw verify` and the table above; the quality gate badge at the top |
| No balance inconsistency under k6 load, p95 published | [Performance](#performance) and [docs/performance.md](docs/performance.md): 0 imbalances, money conserved |
| transfer-service dies in the middle of a transfer, the system ends consistent | [`RecoveryAfterRestartE2EIT`](e2e-tests/src/test/java/io/github/egeozdemirr/corebank/e2e/RecoveryAfterRestartE2EIT.java): the money moves exactly once |
| `/audit/verify` is green, and red after a record is changed by hand | [`AuditChainTamperIT`](services/audit-service/src/test/java/io/github/egeozdemirr/corebank/audit/AuditChainTamperIT.java) and [`TransferAuditNotificationE2EIT`](e2e-tests/src/test/java/io/github/egeozdemirr/corebank/e2e/TransferAuditNotificationE2EIT.java) |

What the transaction monitoring component (P4) needs from P1, the topics, roles and access it gets, and what is left
open: [docs/p4-handover.md](docs/p4-handover.md).

## P4 status

P4, transaction monitoring and IT general controls, started on 2026-12-17 and is built on top of P1 without changing
its producers ([ADR-0028](docs/adr/0028-transaction-monitoring-and-it-controls-architecture.md)). Its acceptance
criteria:

| Criterion | State |
| --- | --- |
| Precision and recall of every rule, measured on labelled synthetic data, in a table here | in progress: R01-R06 measured in every build ([docs/aml-evaluation.md](docs/aml-evaluation.md)); the table comes here when P4 closes |
| An alert's detail shows the transactions that triggered it and the version of its rule | met: the panel's alert page and `GET /api/v1/aml/alerts/{id}` show both |
| Every segregation of duties conflict and unapproved change added on purpose is found by the controls | open |
| An evidence pack's digest matches when it is computed again | met: [`scripts/verify-evidence-pack.sh`](scripts/verify-evidence-pack.sh) compares a pack with the digest in the audit trail, on a closed case in every CI run (ADR-0034), and on a pack of the IT general controls' audit period |

P4 also runs without P1, on synthetic traffic, in a compose project of its own (`corebank-p4`, beside or instead of
the stack above). With the same `.env`:

```bash
scripts/p4-standalone.sh
```

It starts Kafka, aml-monitor and itgc-controls, publishes one run of the synthetic generator as its own Kafka user, a
user P1's stack never has, and waits until both services have read every event. Then it checks what each of the nine IT
general controls says without P1: ITGC-APP-01 judges the synthetic transfers; ITGC-APP-02 and ITGC-DAT-01 have nothing
to test (`NOTHING_TO_TEST`); the other six have no source (`SOURCE_UNAVAILABLE`), which is never a pass. Keycloak, the
gateway and the panel are left out: they run and are tested in the stack above, and here they would only cost memory and
time. So there is no login and no page here. `docker compose -f docker-compose.p4.yml down -v` removes it.

### Controls mapped to COBIT 2019 and BDDK (draft)

> **Draft, waiting for the owner's review.** It says which article a control is about, not that corebank-lite complies
> with it: this is a portfolio project, not a bank.

Every article was read in the official text on 2026-12-26; one that could not be read would say "not verified". The
COBIT column holds the codes of the objectives only and is our own reading, **not compared with ISACA's text**. What each
article asks for, the sources with their gazette numbers and the requirements known not to be met are in
[docs/control-mapping.md](docs/control-mapping.md).

| Control | COBIT 2019 | Article | In force since | What it does not cover |
| --- | --- | --- | --- | --- |
| ITGC-SOD-01, roles that must not meet | DSS05, DSS06 | [BSY] 11(1), 11(5); [İSEDES] 10(1) | BSY 2021-01-01; İSEDES 2014-07-11 | Judges the roles in Keycloak only, not rights inside a database or on GitHub |
| ITGC-AR-01, every account belongs to somebody who needs it | APO07, DSS05 | [BSY] 11(6), 11(9), 11(10), 11(12), 11(14) | 2021-01-01 | 11(12): no report on locked or disabled accounts, nor on passwords that expired or never do. 11(14): finds accounts unused for 60 days, but does not block them, and keeps no usage profiles (unusual hours or computers). The HR list is synthetic |
| Access review campaign | DSS05 | [BSY] 11(6) | 2021-01-01 | The article asks for a review by the owner of the asset at least once a year; here `ITGC_REVIEWER` reviews, and nothing reports a year without a campaign |
| ITGC-AR-02, privileged accounts | DSS05 | [BSY] 11(7) | 2021-01-01 | Checks each account's owner, reason and privileges; not the extra login controls, the alerts and the password changes the article also asks for |
| ITGC-CM-01, changes on `main` | BAI06, BAI07 | [BSY] 22(1), 22(9), 24(1), 24(2), 24(3) | 2021-01-01 | No second person approves (accepted risk RA-2026-001). 22(9): there is no production release, so no owner's approval before one. 24(2): Git keeps every change in order and with its date, but no version has been released yet |
| ITGC-OPS-01, nightly reconciliation | DSS06 | [BSY] 12(1), 12(2), 23(1); [İSEDES] 15(2)(ç) | BSY 2021-01-01; İSEDES 2014-07-11 | Compares balances with the ledger only, not with anything outside the bank |
| ITGC-OPS-02, the audit trail holds | DSS05, DSS06 | [BSY] 13(6) | 2020-07-01 | Tests the hash chain and the index that finds records by subject (ADR-0039). The chain is anchored nowhere outside its database: a superuser who rewrites all of it is not detected |
| ITGC-APP-01, transfers and reversals | DSS06 | [BSY] 11(5), 23(1); [İSEDES] 15(2)(c) | BSY 2021-01-01; İSEDES 2014-07-11 | Whether a transfer needed a second person is transfer-service's own word |
| ITGC-APP-02, closed AML cases | DSS06 | [BSY] 11(5); [Uyum] 8(2) | BSY 2021-01-01; Uyum 2009-03-01 | Covers closures of cases, not dismissed alerts |
| ITGC-DAT-01, deleted when due and not before | APO14, DSS06 | [5549] 8(1); [Tedbirler] 46(1), 46(2) | 5549 2006-10-18; Tedbirler 2008-04-01 | Covers the monitoring's decision records only. Personal data law (KVKK) is not mapped: its text was not read for this table |
| Maker-checker | DSS06 | [BSY] 11(5), 23(1); [İSEDES] 15(2)(c) | BSY 2021-01-01; İSEDES 2014-07-11 | A transfer up to the approval threshold needs no second person |
| Audit trail (hash chain) | DSS05, DSS06 | [BSY] 13(1), 13(2), 13(3), 13(4), 13(6) | 2020-07-01 | Its records have no end, so 13(3)'s five years hold for them. Logins, refused logins and changes of rights (ADR-0035), requests refused with 401 or 403 (ADR-0036), what staff look at in account-service and transfer-service (ADR-0037) and what AML staff look at (ADR-0038) are among them. **13(3) is met for access through the services, not for direct access to a database,** which nothing records. The runs of the reconciliation are outside 13(3): they hold no sensitive data (totals and differences, no balances, ADR-0023). **13(4) does not apply today:** it is about queries the bank sends to other institutions, and corebank-lite sends none; the open banking reads that reach it fall under 13(3) |
| Field encryption | APO13, DSS05 | [BSY] 9(2), 9(3) | 2021-01-01 | Keys have no set lifetime and sit in `.env`, not in a KMS or HSM; Kafka stores its events unencrypted, and HTTP, PostgreSQL and Redis connections between the containers have no TLS |
| AML rules R01-R04 and R06 | DSS06, MEA03 | [5549] 4(1); [Uyum] 15(3)(a)-(d); [Tedbirler] 18(1), 19(1), 27(1), 28(2) | 5549 2006-10-18; Uyum 2009-03-01; Tedbirler 2008-04-01 | Nothing is reported to MASAK: a report draft is simulated, and nothing watches the ten business days of 28(2). No country risk, 15(3)(b) |
| Sanctions screening (R05) and its whitelist | DSS06, MEA03 | [Uyum] 7(1); [6415] 5(1), 12(4); [7262] 3(1), 3(4) | Uyum 2025-02-25; 6415 2013-02-16; 7262 2020-12-31 | The lists are synthetic and nothing is frozen. No article on a whitelist of false matches was found |
| Accepted risks | APO12, MEA02 | [BSY] 32(2), 32(3) | 2021-01-01 | **Not met as written:** 32(2) wants findings that are overdue or extended reported to the audit committee, and 32(3) leaves closing a finding to internal control or internal audit. Here the owner of the repository accepts a risk through a pull request, and there is no such committee |
| Evidence packs | MEA02, MEA04 | [BSY] 30(3), 31(5) | 2021-01-01 | Kept longer than the three years asked for (names and reasons 8 years). Not signed: a pack is proven by its digest in the audit trail |

BSY is BDDK's regulation on banks' information systems, İSEDES its regulation on internal systems; Uyum and Tedbirler are
MASAK's regulations on the compliance programme and on measures, 5549, 6415 and 7262 the laws behind them.

[BSY]: https://mevzuat.gov.tr/anasayfa/MevzuatFihristDetayIframe?MevzuatNo=34360&MevzuatTertip=5&MevzuatTur=7
[İSEDES]: https://mevzuat.gov.tr/anasayfa/MevzuatFihristDetayIframe?MevzuatNo=19864&MevzuatTertip=5&MevzuatTur=7
[Uyum]: https://mevzuat.gov.tr/anasayfa/MevzuatFihristDetayIframe?MevzuatNo=12426&MevzuatTertip=5&MevzuatTur=7
[Tedbirler]: https://mevzuat.gov.tr/anasayfa/MevzuatFihristDetayIframe?MevzuatNo=200713012&MevzuatTertip=5&MevzuatTur=21
[5549]: https://www.mevzuat.gov.tr/MevzuatMetin/1.5.5549.pdf
[6415]: https://www.mevzuat.gov.tr/MevzuatMetin/1.5.6415.pdf
[7262]: https://www.mevzuat.gov.tr/MevzuatMetin/1.5.7262.pdf

## Known limitations and next steps

- account-service, transfer-service, audit-service, notification-service, open-banking-service and the gateway are
  implemented; customer-service is a skeleton and is not deployed (left out of P1, see the
  [P4 handover](docs/p4-handover.md)).
- The limit per client address sees one address for every user behind a NAT, and locally Docker's bridge address
  for every browser, so it is set high: it stops floods, not one heavy user (ADR-0015). In compose only the gateway
  reaches the services; with `compose.debug.yml`, or a service run on the host, they can be called directly without
  a limit, and their own token checks still apply.
- A pending reversal request does not expire (ADR-0016); an alarm fires once one has waited a day (ADR-0018).
- Notifications are simulated: there is no customer contact data in P1, so addresses are derived from the account
  id and nothing is delivered. A message can go out twice if a send fails after an earlier one succeeded (at least
  once); its notification id stays the same, so a real provider could drop the copy.
- An event in audit-service's dead-letter topic is missing from the audit trail until it is reprocessed by hand
  (procedure in ADR-0010); `CorebankEventDeadLettered` reports it (ADR-0018). The hash chain is not anchored outside the database, so
  someone with superuser rights who rewrites every record and the chain head is not detected (ADR-0011).
- Transfers and reversals flagged for review (`POSTING_ID_CONFLICT`, `RECOVERY_EXHAUSTED`,
  `POSTING_ALREADY_REVERSED`) have a log line, a table row and an alarm when a queue grows (ADR-0018), but no API.
- A user administrator can reset customer passwords and set a login's `customer_id` in Keycloak; both are recorded
  as Keycloak admin events, which are separate from the audit trail (ADR-0012).
- Postings on one customer account are serialised by its row lock (a little under 500 per second per account in the
  ADR-0003 measurement). A funding account's balance is a sum over its ledger lines; periodic snapshots are the
  planned answer if that read becomes slow.
- Redis has no persistence and one instance; its passwords reach the containers as environment variables (ADR-0006).
- Kafka's events still carry holder and beneficiary names and IBANs unencrypted (7 days, dead-letter topics 14 days);
  the databases of account-service and transfer-service, Redis and new audit records no longer do (ADR-0014). Kafka
  encrypts them in transit and lets in only its SCRAM users, each limited by ACLs to its own topics (ADR-0025), but
  stores the events as they are. Audit records written before ADR-0014 keep their plaintext message,
  because the trail is append-only. Locally the keys sit in `.env`; production would unwrap them with a KMS or HSM.
- Kafka is one broker without TLS between client and broker certificates (no mTLS): a client proves itself with its
  SCRAM password, which reaches the containers as an environment variable, and one volume
  holds the only copy of the events (ADR-0025).
- Kafka 4.3.1 can leave a transaction open for good when the broker stops under detection (KAFKA-20734, fixed in 4.3.3,
  which is not released yet). The commands above stop detection first; Kafka restarting alone, after a crash for example,
  can still do it. `CorebankConsumerNotConsuming` then fires, and `docs/inside-the-setup.md` says how to end it
  (ADR-0028).
- The development gRPC certificates expire (server 90 days, CA 365 days) and are read only at startup: renewing them
  needs `docker compose up -d` again and a restart of the services, and nothing warns before expiry (ADR-0013).
  Production would use cert-manager or a service mesh, with mTLS added below the token check.
- When Kafka refuses a consumer's credentials or access, the consumer consumes nothing until Kafka accepts it again.
  This happens to a Kafka recreated under running services, until kafka-init has created its users again. The
  consumer retries every 10 seconds and continues from its committed offset (ADR-0010). Its health stays UP;
  `CorebankConsumerNotConsuming` fires once it has consumed nothing for 5 minutes (ADR-0018).
- Only PostgreSQL; the Oracle reporting profile is left out of P1 (the Oracle image needs extra care on Apple
  Silicon).
- Sanctions screening (P4) uses synthetic lists only, each in its publisher's XML format (OFAC SDN, UN consolidated,
  EU FSF): the format is real, the names are invented. No real list enters the repository, CI or the demo, because
  real lists name real people (ADR-0031). aml-monitor loads each list from its configured file when it starts.
- A transfer's beneficiary name is screened once, when the transfer is posted. When a list changes later, account
  holders are screened again, but the beneficiary names of past transfers are not (ADR-0031).
- `auditor1` signs in with the demo password, which every demo user but the AML staff, the control reviewers and the information security officers shares. That is for the demo
  only: the role can open the notes of sanctions whitelist entries, so a real deployment gives auditors their own
  logins with a second factor.

### Next steps

Left for after P4 is closed:

- **The controls' own records are not deleted yet.** Runs, findings and access reviews are to go after eight years
  (ADR-0033); the first are due in December 2034.
- **The evidence pack of the audit period has no page in the panel.** It is made and downloaded through the API (Demo).
- **Transaction monitoring and the controls were not run on kind.** Their manifests are there and CI checks them, but no
  run of the whole system on kind with both services is on record.
- **How fast an alert is raised under load is not measured.** The load test covers transfers and the audit trail only.
- **A warning about a buffer that was not released** (Netty, `LEAK`) sometimes appears in the gateway's integration tests.
  Whether the gateway or only the tests cause it is not known.
- **Kafka 4.3.3**, once it is released, for the transactions left open (KAFKA-20734, above).
