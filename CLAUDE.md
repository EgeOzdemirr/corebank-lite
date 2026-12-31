# CLAUDE.md

Context for AI assistants (and humans) working in this repository.

## Scope

- **Scope is P1 and P4.** P1 (mini core banking: account, transfer, ledger services) and P4 (transaction
  monitoring and IT general controls, on top of it) are complete; what is left is in the READMEs' next steps. P2, P3 and P5 are out of scope.
- The binding project guide is `docs/private/proje-rehberi.md` (common standards and P1) with
  `docs/private/proje-rehberi-p4.md` (P4); both git-ignored, ask the owner if one is missing.
- Follow the roadmap: do only the step that was asked for, nothing ahead of it.

## Architecture

- Maven multi-module monorepo, Java 21, Spring Boot 4.1.x, Spring Cloud 2025.1.x (BOM only so far).
- `contracts/`: versioned JSON Schemas and generated DTOs for events. See ADR-0001.
- `contracts-grpc/`: versioned `.proto` files and generated stubs for internal synchronous calls (transfer-service ->
  account-service, open-banking-service -> account-service and transfer-service). Kept apart so event consumers do not
  depend on gRPC. See ADR-0004.
- `libs/crypto/`: field encryption, keyed hashes and key loading (ADR-0014). Depends on the JDK and Tink only
  (ArchUnit); each service keeps its own settings, key port and list of encrypted columns.
- `libs/evidence/`: evidence packs (ADR-0034): the ZIP with its manifest, CSV tables and PDF reports, the encryption of
  confidential files, their random keys (`PackKey`) and how those are stored (`KeySafe`). Knows no service, domain or
  Spring (ArchUnit); only a service's infrastructure uses it. Each service keeps its pack's content, its key table and
  when a key may be destroyed.
- `libs/outbox/`: the outbox writer and the relay to Kafka, with cleanup and backlog metric (ADR-0007), as Spring Boot
  auto-configuration. Knows no service, domain or contract (ArchUnit); each service provides `OutboxPayloadCodec`,
  `OutboxJobs`, its `outbox_event` table and its `corebank.outbox.relay` settings.
- `libs/security/`: access tokens of the servlet services (ADR-0012, ADR-0013, ADR-0018) as Spring Boot
  auto-configuration: token rules and decoder, realm roles, 401/403 problem details, the management chain, and the
  service account token for internal gRPC calls, the token's user (`TokenSubjects`: never a `system:` subject) and
  `UserTokenConverter` (user and realm roles), and `StaffTokenConverter` for services only people use (no login
  session, no role; aml-monitor and itgc-controls). Knows no service or domain (ArchUnit); each service keeps its endpoint
  rules and client registration, and a converter of its own only if it reads more from the token, taking the user from
  `TokenSubjects`. The gateway is reactive and keeps its own.
- `libs/consumers/`: Kafka consumers wait and retry when Kafka refuses their credentials or access, and never stop
  (`corebank.consumers.auth-retry-interval`); the gauge `corebank_consumer_consuming` feeds the alarm
  `CorebankConsumerNotConsuming` (ADR-0010, ADR-0018). Spring Boot auto-configuration for every listener container,
  and for a Kafka Streams application when Kafka Streams is on the class path (failed threads replaced after the same
  interval, ADR-0028); knows no service or domain (ArchUnit). Every consuming service depends on it.
- `libs/jobs/`: metrics of scheduled jobs (`ScheduledJobMetrics`, ADR-0018) as Spring Boot auto-configuration. Knows
  no service or domain (ArchUnit); each service lists its jobs in `corebank.jobs.monitoring.stale-after`.
- A new counter registers its known label values at zero when the service starts, and a gauge has a series for every
  value it can have (ADR-0018): an empty answer must always mean a wrong query. No metric says who did something.
  `scripts/check-dashboard-queries.sh` (compose smoke test) holds every query of `corebank-p4.json` to that.
- Shared code is the two contract modules and small technical libraries whose mistakes are security problems or lose
  or reorder events, spoil evidence or hide a stuck job or consumer (today `libs/crypto`, `libs/evidence`,
  `libs/outbox`, `libs/jobs`, `libs/security` and `libs/consumers`);
  domain code is never shared between services (ADR-0001). A copied technical class moves into a library before a
  change of behaviour; a mechanical change applied identically to every copy (dead code, renaming) stays in the copies.
- `services/account-service/`: accounts, double-entry ledger, balances, transactional outbox. PostgreSQL + Flyway.
  People's reads go through `ViewAccountsService` only (ADR-0037): `ACCOUNT_ADMIN` gives a `reason` (`ViewReason`, codes
  only; 400 without), and what they are shown, or a refusal answered with 404, is an `AccountViewed` event (ids only) in
  the transaction of the read: no record, no answer. A customer's look at their own accounts is no record.
- `services/transfer-service/`: transfers, maker-checker, limits, idempotency, posting over gRPC, outbox, jobs. Its
  own gRPC API, `PaymentInitiationService` (ADR-0026), turns a payment a customer authorised in open-banking-service
  into a transfer of that customer on the OPEN_BANKING channel (the customer API refuses that channel); only
  `PAYMENT_INITIATION` reaches it, every other gRPC call is refused, and the HTTP API refuses that role's tokens. The
  relaying client is recorded as `initiatingClientId` (transfer table and transfer events).
  `corebank.transfer.policy.version` names the thresholds and limits in every transfer: changed values need the next
  version, or the service does not start (`transfer_policy_version`).
  Reads follow account-service's rules (ADR-0037): `TRANSFER_APPROVE` and `TRANSFER_REVERSE` give a `reason`, and what
  they are shown, or a refusal answered with 404, is a `TransferViewed` event through `ViewRecorder`. The approval queue
  is `TRANSACTION_REVIEW`, which the panel sends by itself. The two `ViewReason` lists stay equal.
- `services/audit-service/`: consumes every catalog topic into an append-only SHA-256 hash chain (ADR-0010, ADR-0011);
  JDBC only, no JPA. `GET /audit/records` needs a `reason` (`ReadReason`, codes only), and every read is a record of the
  chain in the same transaction (`AuditRecordsRead`, topic `local:audit-service`, ADR-0021); later pages send `upTo`.
  Its job `identity-events` brings Keycloak's login and administration events into the chain every minute (ADR-0035):
  codes and ids only (`SafeText`; never an IP address, a typed user name or an admin event's representation), every
  refusal, no successful token request; a gap is a record (`IdentityEventsMissing`). Its client `audit-service` holds
  `view-events` only. The index by subject (ADR-0039) is written with each record and derived from the chain, never part
  of it: subjects only as keyed hashes (`AUDIT_SUBJECT_INDEX_KEY`), fields only from `SubjectRules`. A new event type
  gets its entry there (an id that is no subject goes into `SubjectRulesTest`); a changed entry is a new version. The job
  `audit-subject-index` builds a new generation when the key, the rules or `AUDIT_SUBJECT_INDEX_REBUILD` changed, each a
  record (`AuditSubjectIndexBuilt`), and activates it only if it matches the chain. A difference from the chain is a
  finding of ITGC-OPS-02 (`/audit/subjects/verify`), never repaired by itself. A payload key taken out for good is
  declared in `AUDIT_DESTROYED_KEY_IDS`, which records its destruction; any other unreadable message is a finding.
  `/audit/records` searches by `subjectType` and `subjectId` (UUID only) through an index with the service's own key and
  rules, or answers 503, never an empty list; every such answer counts `unindexedRecords`, and the search itself is
  indexed under its subject.
- `services/notification-service/`: consumes the posted, failed and reversed transfer topics and notifies the holders
  through simulated e-mail and SMS senders; masked IBANs only, never a reversal's reason or staff, no address or text
  stored; JDBC only, no HTTP API.
- `services/open-banking-service/`: customers' consents and payments for third party providers (ADR-0026). Its
  consent API serves third parties (`OB_TPP`, named by the token's client) and customers (`customer_id`);
  authorisation checks ownership over account-service's gRPC lookups (`ACCOUNT_LOOKUP` only, ADR-0013); an expiry job
  runs under ShedLock. Publishes `ConsentGranted` and `ConsentClosed` keyed by the customer through `libs/outbox`.
  Account information (accounts, balances, transactions) for `OB_TPP` checks the consent and asks account-service
  again on every read (`AccountInformationService` over gRPC, `ACCOUNT_LOOKUP` only); IBAN only in the account list,
  never a name or TCKN; every read, answered or refused, is stored as `AccountInformationRead` (ids only, keyed by the
  consent) before it is answered: no record, no answer. Payments (`Idempotency-Key`) need a consent with
  `PAYMENT_INITIATION` and the customer's authorisation, then become transfers through transfer-service's
  `PaymentInitiationService` (same token, `PAYMENT_INITIATION`); an unknown outcome stays AUTHORISING until the job asks
  again. `PaymentInitiated` and `PaymentClosed` (ids only) are keyed by the debtor account. Its only personal data, a
  payment's payee, is encrypted under `OPEN_BANKING_PII_KEYS` (`libs/crypto`) and erased once the payment is final. JDBC
  only.
- `services/gateway/`: the single entry point (ADR-0015). It records every request answered 401 or 403 as `AccessRefused`
  (ADR-0036; `infrastructure.refusal`, the only package that knows Kafka): one event with a valid token's user, a count a
  minute for each path template without one, never the path, query or token as sent. It has no outbox, and no answer
  waits for the record; what is lost is counted. Its Kafka user writes that one topic and reads none. `services/customer-service/`: a skeleton, not deployed and
  left out of P1 (decision K17); `docs/p4-handover.md` says what that leaves open.
- `infra/k8s/`: Kustomize manifests (ADR-0027): `base/` holds the services (Deployment, Service, ConfigMap, network
  policies; restricted Pod Security, read-only root, probes on the management port), `base/kafka/` Kafka with its volume,
  `overlays/kind/` adds the rest of the infrastructure. `scripts/kind-up.sh` runs it locally (Secrets from `.env`, never
  in a file); CI renders and checks it with kubeconform (`scripts/check-k8s-manifests.sh`; a new kind of resource needs its schema in
  `infra/k8s/schemas`) and runs Kafka alone on kind (`scripts/kind-kafka-storage.sh`). A setting added to a service in `docker-compose.yml` goes into its ConfigMap too.
- `e2e-tests/`: end-to-end tests of the whole system, in the `e2e` Maven profile only.
- `load-tests/`: the k6 load test, run by `scripts/load-test.sh` in a compose project of its own (`corebank-perf`, never
  the working stack); method and results in `docs/performance.md`. A gateway limit is changed only for one run, and
  the results say so.
- `scripts/demo-gif.sh`: records the README's `docs/demo/demo.gif` (one monitored case, from the alert to who looked at
  it) and the pictures beside it in a compose project of its own (`corebank-demo`, deleted at the end) with the
  Playwright scenes in `e2e-tests/browser/demo` (never part of the e2e run). A change to a page it shows records it
  again. Synthetic data only, and no GitHub token, but for the two `change-management*.png`
  (`DEMO_REPOSITORY_PICTURE=true`): ITGC-CM-01 over this public repository.
- The READMEs are written for a reader with five minutes: what the project shows, the demo, P4 alone, rules and controls
  first. `docs/demo.md` is the ten-step walk through the whole system, in English only. The READMEs' results of the rules,
  the blind spots and the controls without P1 must equal `docs/aml-evaluation.md` and `EXPECTED_CONTROLS`
  (`scripts/check-readme-tables.sh`, CI). `LICENSE` is MIT, copyright Ege Özdemir.
- `docs/control-mapping.md`: the draft mapping of the controls to COBIT 2019 and BDDK, with its table in both READMEs. A
  new control gets its row in all three (`scripts/check-control-mapping.sh`, CI). COBIT by objective code and our own
  words only, never ISACA's text; articles from the official text only, with source and date, and "not verified"
  ("doğrulanmadı") for whatever could not be read, never a guess.
- `docs/p4-handover.md`: what P4 gets from P1 (topics, envelope, access, consumer rules, open limits); a change to a
  topic, an event field, a role or an ACL updates it. `docs/inside-the-setup.md`: how the compose setup works.
- `frontend/panel/`: staff-only management panel (Angular 22, keycloak-angular, PKCE) served by unprivileged nginx,
  which forwards `/api/` and `/audit/` to the gateway (ADR-0020, ADR-0022). npm, not Maven; Node >= 24.15.
  Its AML pages (`src/app/aml`, ADR-0032) keep opened parties and notes in the page only, never in storage or an address.
  Its control reports (`src/app/itgc`, ADR-0033) only read; auditors open the notes of a sampled decision on a page of
  their own (`decision-notes-page.ts`), never the parties. A new panel role goes into `staff-role.ts`, and in the realm
  into the panel's scope mapping and its login flow.
- P4 (ADR-0028), added step by step: `services/aml-monitor/` (transaction monitoring: Kafka Streams detection, a
  plain consumer that stores alerts under ADR-0010, sanctions screening, risk score, cases; HTTP 8085, management
  8096, database `corebank_aml`, JDBC only), `services/itgc-controls/` (IT general controls, below; HTTP 8086, management 8097,
  database `corebank_itgc`, JDBC only; a control is an `ItgcControl` that names what it judges by and tests its whole
  population, and `RunControlService` does the rest: sample by recorded seed, append-only run and findings, the event
  `ItgcControlRunCompleted`; whatever cannot be read, or might be hidden, is `SOURCE_UNAVAILABLE`, never clean, also
  for a single test (`UnavailableTest`), and so is a period with nothing to test (`NOTHING_TO_TEST`: shown apart, no
  alarm; an old `EFFECTIVE` over nothing stays and is marked, `Conclusion`); a finding's state, its resolution and a control's continuity (missed runs, longest pause) are derived, never stored; a new client with a service account goes into
  `corebank.itgc.keycloak.service-clients`) and `tools/synthetic-generator/` (events that follow `contracts`, with labelled patterns; P4 runs
  without P1 in a compose project of its own, `corebank-p4`, the only place the generator may publish; a run is the
  same for the same seed, and nothing in it reads the clock (ArchUnit)). aml-monitor
  holds no Keycloak admin right, no service account and no GitHub token. Its AML API (gateway `/api/v1/aml/**`)
  accepts tokens for the audience `aml-monitor` and the roles `AML_ANALYST` and `AML_SUPERVISOR` (the synthetic AML
  staff log in with `COREBANK_AML_USER_PASSWORD`), which no person holds with each other or with a transfer role.
  Streams state and P4's own events hold no name. Its party hold
  (ADR-0030, group `corebank.aml-monitor.party-hold`) keeps every posted transfer's IBANs and name for 96 hours,
  encrypted under `AML_PII_KEYS`, IBANs searched only by HMAC (`AML_IBAN_INDEX_KEY`); a job keeps those of alerted
  transfers in `aml_alert_party`, which is erased in place, never deleted. The service refuses to start with a hold
  shorter than the longest rule window plus the late-arrival allowance. Sanctions lists (ADR-0031): synthetic files
  only, each in its publisher's XML format (OFAC SDN, UN consolidated, EU FSF), read by `SanctionsListSource`s that
  refuse a DOCTYPE, loaded at start-up into the append-only `sanctions_list_version` (a version per file SHA-256); an
  invalid list stops the start. Never add a real list or a command that downloads one. The customer risk score
  (K20) adds every alert's rule weight, a sanctions match once by its latest alert, halved every half-life (`corebank.aml.risk-score.model`, versioned in
  `aml-rules.yml`, registered in the append-only `risk_score_model`); the customer comes from `AccountOpened`, read
  by its own consumer (`corebank.aml-monitor.account-customers`, ids only), and an hourly job (`aml-risk-score`)
  stores each customer's score with its breakdown per alert. Names are compared after
  `NameNormaliser` (domain, never `String.toLowerCase()`: the result must not depend on the default locale) with
  word-by-word Jaro-Winkler behind `TokenSimilarity`; the match threshold is chosen on `NameVariants`' precision and
  recall curve, which `NameMatchingCalibrationTest` keeps equal to ADR-0031. Rule R05
  screens the holder's name at opening and each posted transfer's beneficiary name (an alert on the target account) in
  `ScreeningTopology`, without state; every listed entry a name matches is an alert of its own, never only the best one,
  and alerts on one account and entry share a `MatchGroupingKey`.
  The sanctions whitelist (ADR-0031) suppresses a false match of one account and one list entry: an analyst proposes
  it from an alert, a supervisor who is somebody else approves. The database is the source of truth; `libs/outbox`
  feeds the compacted topic `banking.aml.whitelist.v1` (only aml-monitor may write it), which detection joins as a
  `KTable`, never a `GlobalKTable` (its thread cannot be replaced). The job `aml-whitelist-restatement` compares the topic
  with the database and announces again what the topic lost. A suppression is always published and counted, and
  whatever is unclear raises the alert. The note is encrypted and enters no event, log or reply but its recorded opening,
  which `AUDIT_READ` may do too, and nothing else here: audit does not depend on the staff it audits.
  Every account holder's name is kept encrypted in `screened_party` (group `corebank.aml-monitor.account-holders`);
  the job `aml-rescreening` compares them with the lists again when a list or R05's version changes, and raises only
  matches without an earlier alert on the entry as it is described now.
  Triage and cases (ADR-0032): an alert's status is derived from the decisions about it, never stored on it. One analyst
  dismisses an alert (a random sample is reviewed, and no answer to an analyst says which), but never a sanctions alert.
  A case is about one customer (looked up in `aml_account`, never stored on the case; its account only until the
  opening arrives), and no closure is approved while one of their alerts is undecided. Whoever worked on it, at any
  time, does not decide on its closure (domain and trigger). Repeats of a match join its unclosed case by themselves,
  also while a closure waits, and never hold up its approval; any other alert of the customer does. Code that decides
  where a sanctions alert belongs takes `SanctionsRepeats.lock` before any row lock. Every step is a row of the
  append-only `aml_case_step` and an event on `banking.aml.cases.v1`; notes are encrypted and refused if they hold an
  IBAN, a TCKN or a party's name (`PartyNameCheck`; every note is stored through `CheckNoteService`). Whoever opens
  protected data is a `DataReader`, whose `requireOwnReason` holds auditors to `AUDIT_SAMPLING` at every way to a note.
  Every read of the API goes through a service that takes a `Viewer` and records what it shows with `RecordViewService`
  (`AmlViewed`, ids only, in the read's transaction: no record, no answer; ADR-0038). `ASSIGNED_CASE` comes from the
  assignment of an unclosed case only, never from the request; everybody else sends `reason` (`ViewReason`), auditors
  `AUDIT_SAMPLING` only. A new read gets its `Resource` there and in the schema.
  No machine opens anything: a token without a login session
  (`sid`) carries no role in aml-monitor (`StaffTokenConverter`, ADR-0033). Views show parties masked; `RevealCaseDataService` alone opens parties and notes, for a reason, with an
  `AmlPersonalDataRevealed` event in the same transaction. A note refused for naming a party confirms the name, so it is
  recorded as `AmlPartyNameRefused`, never with the name, in a transaction of its own (ADR-0034). When
  parties are erased is derived by the retention job from every alert on the transfer (view `aml_alert_decision`),
  never written at closure. A report draft is put together
  from the case record on each read, never stored, and says it is simulated.
  Evidence packs (ADR-0034): the transaction that closes a case also stores its ZIP (CSV, PDF, `manifest.json`) in the
  append-only `aml_evidence_pack` and announces the manifest's SHA-256 on `banking.aml.evidence-pack-generated.v1`;
  `scripts/verify-evidence-pack.sh` checks a copy against the audit trail. Notes and parties are in it only
  encrypted (OpenSSL's format), in `notes.json.enc` and `parties.json.enc`, each under a key of its own; everything else
  holds no personal data and is the same bytes for the same record. `system:aml-case-retention` destroys the keys, and
  nothing else of the pack: the parties' (`aml_evidence_key`) 90 days (false positive) or 8 years after the closure, the
  notes' (`aml_evidence_notes_key`) after 8 years; V13 and V15 refuse it earlier. The same
  job deletes the whole record of a decided alert (case or dismissal, notes, alerts, pack) after 8 years, through
  `aml_record_deletion` (V14), without which no row of it can be deleted. Every key given out or destroyed and every
  record deleted is an event; auditors get the notes' key only, for `AUDIT_SAMPLING`. A pack that fails undoes the
  closure and counts in `aml_evidence_pack_failures_total`.
- itgc-controls (ADR-0033) is independent of the systems it tests: it writes to its own database only, held by
  `IndependenceRules` (ArchUnit: HTTP calls only read; no Kafka producer or administration client, no gRPC API) and
  `ItgcControlsE2EIT`. Never give it a right to change anything it tests. Its Keycloak client `itgc-controls` holds
  `ITGC_COLLECTOR` (only `/audit/verify`, `/audit/subjects/verify` and `/ops/reconciliation-runs`; never `AUDIT_READ`,
  which is for people and opens notes), `view-users`, `view-events` and a look at the client `realm-management` (without it Keycloak hides who
  administers the realm behind an empty answer); the admin API needs a token asked for with the scope `kc-admin-api`,
  which only audit-service's client may ask for too (ADR-0035: whoever tests the trail does not write it). A credential goes into its container only with the control that uses it, a new right
  with the test that pins it. API: gateway `/api/v1/itgc/**`, roles `ITGC_REVIEWER` (`itgcreviewer1` and `itgcreviewer2`,
  `COREBANK_ITGC_USER_PASSWORD`) and `AUDIT_READ`; only people (`StaffTokenConverter`). In an access review nobody
  decides on their own access, nor on another account of theirs (domain, API and the trigger of V6), and a reviewer's
  account is for `INFOSEC_OFFICER` only (`ReviewDuty`, V7; `infosecofficer1` and `infosecofficer2`,
  `COREBANK_INFOSEC_USER_PASSWORD`); two people who approved each other are ITGC-AR-01's `RECIPROCAL_APPROVAL`;
  `REMOVE` is only a recommendation, which ITGC-AR-01 follows up, and its reason leaves the database only encrypted,
  in an evidence pack. Period packs (ADR-0034, `domain/pack`, format in `infrastructure/pack`) are made on request by
  `ITGC_REVIEWER` or `AUDIT_READ`, always for the whole period; whatever names a subject goes into `people.json.enc`
  (`PeopleFile`), never into a readable file. Its key is under `ITGC_PII_KEYS`, for `AUDIT_READ` with `AUDIT_SAMPLING`
  only, and `system:itgc-pack-retention` destroys it after 8 years (V13 refuses it earlier). The
  segregation of duties matrix is `sod-matrix.yml`: a changed matrix is a new version (a changed known one stops the start), kept in the append-only `sod_matrix_version`;
  `RealmExportE2EIT.CONFLICTING_ROLES` lists the same pairs. A new service account, Keycloak administrator or database
  login gets its owner, reason and privileges in `privileged-accounts.yml` in the same change, or ITGC-AR-02 finds it. A
  new synthetic staff login gets its line in `hr-roster.csv` and its title's roles in `title-roles.yml` (ITGC-AR-01).
  ITGC-CM-01 judges every commit on `main` by `change-policy.yml` (a changed policy is a new version; a change to the
  ruleset's required checks, or a renamed CI job, changes it in the same pull request, with the time the ruleset began
  to require it). It reads GitHub with `GITHUB_ITGC_TOKEN` (optional, given to itgc-controls only): every answer must
  show that the token counted (`x-ratelimit-limit` above 60), since the repository is public and a 200 proves nothing,
  and names its expiry (warning and `CorebankItgcTokenExpiring` from 14 days). `CorebankItgcControlNotEffective` follows
  the open findings nobody accepted (`corebank_itgc_open_findings`, job `itgc-open-findings`), never the latest outcome. itgc-controls alone is also on the
  network `itgc-sources`, its way out; nothing else joins it. Broken changes are made up in `github/violations.json`,
  never on `main`. P1 is read through the gateway only (`GATEWAY_URI`, `GatewayReader`; ITGC-OPS-01 the reconciliation's
  runs, ITGC-OPS-02 the audit chain and its index), with a token of its own registration, without `kc-admin-api`; every
  HTTP source is
  a `SourceReader`, for which whatever is not understood is no verdict. A control over events reads this service's own
  append-only record of them: an `EvidenceReader` per event type (group `corebank.itgc-controls.evidence`) keeps ids and
  codes only, `EventReading` refuses a verdict while the topic is not read to its end, and what cannot be read is an
  `EVENT_NOT_TESTED` finding (`EventExamination`), never left out. ITGC-DAT-01 calculates each period from the decision's
  event with `corebank.itgc.retention`, never from the deletion's own word: a changed period in aml-monitor changes it
  here too. Every run judges the audit period of `audit-period.yml` (its start is the owner's decision; a changed one
  is a new version). Runs, findings, reviews and event evidence are kept for 8 years (ADR-0033, legal confirmation
  pending); nothing deletes them yet, the job is a plan step of its own. A control over events gives its `Population`
  their times, from a clock whoever is tested does not set, and the frame reports what is older under `beforePeriod`,
  outside outcome and counts. A risk is accepted only by the owner, in `risk-acceptances.yml`
  (`RiskAcceptancesFileTest` pins the entries): the finding stays, as `RISK_ACCEPTED` with the acceptance's id, and
  the control stays `NOT_EFFECTIVE`; it is `OPEN` as soon as a compensating control a run verifies fails for it or the
  acceptance ends. A new `UnavailableReason` maps to one the event's contract knows (`announcedAs`).
  Accounts that break a rule on purpose are added by `scripts/itgc-violations.sh` only, never by the realm file;
  `itgc-violations.json` lists every finding they must cause, and `ItgcControlsE2EIT` expects all of them.
- Local runs: `docker-compose.yml` runs the infrastructure (PostgreSQL with one database per service, each owned by
  the service's own role, which may connect to no other database; created when missing on every start by
  `postgres-databases`; the superuser `POSTGRES_ADMIN_USERNAME` is for administration only, ADR-0029; Redis, Kafka in KRaft mode, topic and dead-letter topic creation) and
  the six services, aml-monitor and itgc-controls, built from source by the root `Dockerfile`
  (ADR-0024). Each service gets only its own secrets, named one by one (no `env_file`). Kafka accepts only SASL_SSL
  with one SCRAM user per service (`infra/kafka/`, ADR-0025); the Testcontainers ITs use a plain broker. `kafka-init` sets
  up topics, users and ACLs in one process (`infra/kafka/setup`, a Maven module that the image compiles for itself; JDK
  and Kafka's client only), and a second run must change nothing; `acls.sh` only lists the grants. The root `Dockerfile`'s
  runtime lines must equal `services/<name>/Dockerfile`'s, which e2e builds (`scripts/check-service-images.sh`).
  The services are on the internal `backend` network and publish no port; only the gateway reaches them (ADR-0015).
  `compose.debug.yml` publishes their APIs for debugging; `scripts/compose-smoke.sh` (CI) checks the whole setup.
  Kafka, Redis and Keycloak run small images with their scripts and realm inside (`pull_policy: build`), so a changed
  script changes the image; never bind-mount a script that configures a long-running container. An update is
  `scripts/update-stack.sh [--with-env]`: build, stop, recreate (recreating alone stops Kafka under detection, ADR-0028;
  Compose 2.38 keeps a container whose image alone changed). CI's smoke and upgrade tests run the same script. Kafka's data is in
  the volume `kafka-data` (ADR-0025); `scripts/kafka-continuity.sh` checks that a restart or an update keeps it.
  `scripts/compose-upgrade-smoke.sh` (CI) updates the previous revision's running stack to this one with
  `--with-env`, which runs `scripts/update-env.sh` (moves an older `.env`; never prints a secret) first.
  `scripts/create-env.sh` makes a new `.env`. `.env.example` is the only list of keys: a secret is a key left empty there,
  and a new kind of secret needs its form in `scripts/env-file.sh`; `scripts/check-create-env.sh` (CI) checks all three.
  `docker compose --profile demo run --rm demo-data` loads synthetic demo data through the gateway (`docs/demo.md`), and
  `demo-alerts` in its place makes transfers that raise AML alerts (R01, R04, R05) and waits for them; both source
  `scripts/demo-client.sh`. A changed rule parameter or synthetic list may change what `demo-alerts.sh` expects.
  `docker-compose.p4.yml` (project `corebank-p4`) runs P4 without P1, fed by the synthetic generator, whose Kafka user
  exists only there (`KAFKA_USERS` in kafka-init); `scripts/p4-standalone.sh` runs it and CI checks it. It holds both P4
  services, but no Keycloak, gateway or panel (ADR-0028); the script lists what each control must say there, so a new
  control gets its line in `EXPECTED_CONTROLS`, and a topic it reads joins that project's `TOPICS`. Its images are
  tagged `corebank-p4/*`, never a P1 tag.
- Ports: account-service HTTP 8080 and gRPC 9090, transfer-service HTTP 8081 and gRPC 9091, audit-service HTTP 8082,
  gateway 8083, open-banking-service HTTP 8084, panel 4200;
  management ports (health and Prometheus only, no token, loopback locally, ADR-0018) 8090-8097; Prometheus 9095,
  Grafana 3000 and Jaeger 16686 (UI) and 4318 (OTLP) in compose (all configurable through `.env`). P4 takes
  aml-monitor HTTP 8085 (the AML API) and management 8096, and itgc-controls HTTP 8086 (the ITGC API) and management
  8097.
- Tracing (ADR-0019): the outbox stores each event's `traceparent` and the relay sends it as a Kafka header; logs are
  ECS JSON with `traceId`. Never put personal data in span attributes.

### Layers inside a service

```
api  ->  application  ->  domain
              ^
infrastructure (implements application ports)
```

- `domain`: plain Java. Depends on nothing but the JDK (enforced by ArchUnit).
- `application`: use cases and ports (interfaces). Depends only on the domain; the application layer may use Spring's
  `@Service` and `@Transactional` annotations, a deliberate trade-off that keeps transaction boundaries visible on the
  use case without an extra decorator layer, and nothing else from Spring.
- `api`: HTTP and gRPC translation only (request -> command, result -> response). One exception handler per protocol
  (`GlobalExceptionHandler`, `GrpcExceptionTranslator`), both mapping by `ErrorCategory`.
- `infrastructure`: JPA/JDBC adapters, outbox, configuration. Only the outbox adapter knows the event contracts; only
  the gRPC adapter knows the gRPC contracts; only the outbox library talks to Kafka (ADR-0007), apart from consumers,
  aml-monitor's Kafka Streams topology (ADR-0028) and the gateway's refused requests (ADR-0036), which live in
  infrastructure.

## P4 integration rules

- Events go to versioned topics (`banking.<area>.<event>.v<N>`); a breaking change means a new schema and topic.
- Every event has the envelope `eventId, eventType, schemaVersion, occurredAt, correlationId, actorUserId`.
- Work no user requested (scheduled jobs) is published as a named system actor `system:<job>` (`SystemActor`); user
  ids never start with `system:` (ADR-0008). Jobs that must run once per cluster take a ShedLock lock.
- Partition key is the account id. Topics keep data for days; never assume a single consumer.
- Transfer events carry both accounts, beneficiary name, amount, currency, channel, makerUserId and checkerUserId
  (null below the approval threshold). Events never carry a TCKN.
- Events are written to the outbox in the same transaction as the business change. Each service's relay publishes them
  at least once, in order per partition key (ADR-0007); consumers deduplicate on `eventId`.
- Consumers (ADR-0010): group `corebank.<service>.<purpose>` (P4 reserves `corebank.aml-monitor.*`), earliest offset,
  `processed_events` written in the same transaction as the effect. Only invalid events go to `banking.dlt.<service>`
  (one ERROR line: eventId, topic, error type); everything else is retried without limit, never skipped. No message
  content in any log.
- P4's own events (`banking.aml.*`, `banking.itgc.*`) carry identifiers, rule ids and versions, scores and reason
  codes only: no name, IBAN or free text. Every alert keeps the events that triggered it and its rule's version;
  thresholds come from versioned configuration, never from code (ADR-0028): aml-monitor's `aml-rules.yml`, whose
  versions `rules.lock` pins (`RulesLockTest` fails the build on a changed parameter) and the append-only
  `rule_version` table keeps.
- A rule (R05 apart, which judges one name: `PartyScreening`) is a `TransactionRule` in aml-monitor's domain with its
  own parameter value object, listed in `TransactionRules`; it sees one account at a time (`AccountHistory`, the
  latest activity), in event time, and each transfer counts towards one alert of a rule. A rule that needs the
  account's opening says so (`needsOpening`): an opening that arrives after the account's transfers makes it evaluate
  them again (ADR-0028). `LabelledEvaluationTest` holds every rule to recall >= 0.90 and precision >= 0.80 on the
  generator's labelled traffic (five seeds of its own) and keeps `docs/aml-evaluation.md`'s tables equal to the run; a
  new rule brings its pattern, near misses and known blind spots to the generator (blind spots are reported in their
  own table, never held to a bound). R05's precision is per account and listed entry, its alert count reported beside
  it. An alert triggered only by labelled patterns' events, none its rule's own, is a pattern overlap, neither right
  nor wrong; one normal event keeps it a false positive (ADR-0028). A rule's window comes from its typology, and the
  party hold is derived from the longest one, never the other way round (ADR-0030).
- Kafka rights come with the change that uses them: aml-monitor reads only the topics its topology consumes
  (`MonitoredTopics` and `infra/kafka/acls.sh` change together), and `KafkaAccessControlE2EIT` pins the refusals.
- Kafka Streams (aml-monitor only): `application.id` starts with the service's group prefix, so its internal topics
  and transactional ids fall under the service's prefixed ACLs; its state stores and changelog topics hold
  identifiers, amounts and keyed hashes, never a name (ADR-0028). Whatever stops or restarts Kafka stops aml-monitor
  first (`docker compose stop aml-monitor kafka`), or a transaction can hang and detection wait for it for good. The jobs
  `aml-detection-progress` and `aml-alert-store-progress` measure what detection and the alert store have finished
  (alarms `CorebankAmlDetectionBehind` and `CorebankAmlAlertStoreBehind`, 10 minutes); the second skips the markers of
  detection's transactions, which take offsets but are no alerts.

## Code rules (SOLID and Clean Code are binding)

- Single responsibility: controller = HTTP, service/domain = rules, repository/adapter = persistence.
- Open/closed: add behaviour by adding classes (e.g. domain exceptions pick an `ErrorCategory`; the handler is untouched).
- Interface segregation: narrow ports (`AccountReader`, `AccountWriter`, `BalanceReader`, `LedgerReader`, `LedgerWriter`).
- Dependency inversion: infrastructure behind interfaces, constructor injection only (no field injection).
- Intention-revealing names; no abbreviations or single-letter names (loop counters excepted).
- Small methods, guard clauses, no magic numbers or strings: use configuration or named constants.
- Value objects for domain concepts: `Money`, `Iban`, `Tckn`, `HolderName`, typed ids. No primitive obsession.
- Never swallow exceptions; throw meaningful domain exceptions.
- Comments explain *why*, not *what*.

## Forbidden patterns

- `double` or `float` for money (Checkstyle fails the build). Use `Money` / `BigDecimal`, scale 2, `HALF_EVEN`.
- Secrets in code or committed config. Use `.env` (git-ignored) and document variables in `.env.example`.
- TCKN or unmasked IBAN in logs, exception messages or events (`Tckn` and `Iban` mask themselves in `toString`).
- Real personal data. Only synthetic values (Faker with Turkish locale, algorithm-valid synthetic TCKN/IBAN, the
  synthetic bank code 99999).
- Updating or deleting ledger rows. Corrections are new postings (the database enforces this too).

## Tests

- Every rule has a test. Domain and application: JUnit 5 + AssertJ with in-memory fakes of the ports.
- API: `@WebMvcTest` slices. Persistence and messaging: Testcontainers (`*IT`, run by failsafe).
- Architecture: `ArchitectureTest` (ArchUnit) guards the layer rules.
- End-to-end: `e2e-tests` (`*E2EIT`) runs the services as containers built from their jars and `Dockerfile`s; only
  with `-Pe2e` (`./mvnw -Pe2e -pl e2e-tests -am verify -DskipTests`; `-DskipTests` skips the services' tests, only
  `-DskipE2ETests` skips the end-to-end tests) and in three CI jobs with a 20-minute limit
  each (and 15 minutes for the tests in them): "End-to-end tests (transaction monitoring)" runs the classes tagged
  `@Tag("aml")`, "End-to-end tests (access and IT controls)" those tagged `@Tag("controls")` (Kafka's access rights,
  itgc-controls), "End-to-end tests" all others; tag every new class of the two. `EndToEndJobsTest` checks that every
  class runs in exactly one job. The panel's browser tests are Playwright in `e2e-tests/browser`, run by
  `PanelBrowserE2EIT`, `AmlCaseBrowserE2EIT`,
  `ItgcReportBrowserE2EIT` and `AccessReviewBrowserE2EIT` in the Playwright image; keep that image's version equal to
  `@playwright/test`. A test that closes a case uses a customer of its own (`ScreenedPayee`): a closure waits for every
  alert of the customer.
  A test that approves a transfer it requested, or counts on a daily limit, calls
  `BusinessDay.of(environment).awaitRoomForOneTest()` right before its first request (the approval must fall on the
  request's business day); never retry a refused approval. The support classes' own unit tests (`*Test`) need no
  container and run in the same job.
- `README.tr.md` is the full Turkish translation of `README.md`. Every PR that changes `README.md` updates
  `README.tr.md` in the same PR; `scripts/check-readme-translation.sh` (CI) checks that both have the same headings at
  the same levels. ADRs and the other documents in `docs/` stay in English.
- Documentation names only configuration that exists, and `.env` commands add a key only if it has no value
  (`grep -q "^NAME=." .env || echo "NAME=..." >> .env`); `scripts/check-documented-env-names.sh` checks both in CI.
- `./mvnw verify` runs Checkstyle, PMD/CPD, SpotBugs, unit tests, integration tests and the JaCoCo gate (80% lines).
  Any violation fails the build. AI-written code goes through the same gates.

## Workflow

- Conventional Commits (`feat:`, `fix:`, `test:`, `docs:`, `build:`, `ci:`). `main` is protected; every change via PR.
- No AI attribution in commit messages or PR descriptions: no `Co-Authored-By`, no `Claude-Session`, no
  "Generated with Claude Code" lines. AI involvement is recorded in `docs/ai-workflow.md` instead.
- Record notable AI mistakes and how tests caught them in `docs/ai-workflow.md`.
- Check every new dependency for version and licence before adding it.
