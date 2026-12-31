# P4 handover: what the transaction monitoring component gets from P1

P1 (account, transfer and ledger services, with audit, notification and open banking) is complete. This note is
for whoever works on P4, the transaction monitoring and IT general controls component, which is complete since
2026-12-31. It lists what P1 publishes, the access P4 has to be given, the rules P4's consumers follow, and what P1
leaves open. The decisions behind it are in the ADRs it names; where this note and an ADR differ, the ADR wins.

## Where P4 goes

- `services/aml-monitor/`: the monitoring service. It depends on `contracts` (JSON Schemas and generated DTOs) and
  on `libs/consumers`, never on `contracts-grpc` or on another service's code (ADR-0001, ADR-0004). Domain code is
  not shared.
- `services/itgc-controls/`: the IT general controls, a service of its own so that it is independent of the systems
  it tests, the monitoring included, and holds the Keycloak and GitHub read rights apart from personal data
  (ADR-0028). It writes to its own database only (ADR-0033). It runs ITGC-SOD-01, conflicting roles,
  ITGC-AR-01, access against the human resources list, ITGC-AR-02, privileged accounts, ITGC-CM-01, the changes on
  `main`, ITGC-OPS-01, the nightly reconciliation, ITGC-OPS-02, the audit chain and its index, ITGC-APP-01, transfers and
  reversals, ITGC-APP-02, closures of cases, and ITGC-DAT-01, deletions when due, every six hours. The OPS controls
  read P1 through the gateway (`GATEWAY_URI`). The APP controls and ITGC-DAT-01 read events in the group
  `corebank.itgc-controls.evidence` and keep user ids, ids, times and codes of them, nothing else. ITGC-CM-01 reads
  GitHub with `GITHUB_ITGC_TOKEN`, which is
  optional: without it the control reports `SOURCE_UNAVAILABLE`.
- `tools/synthetic-generator/`: produces events that follow the same schemas, so `aml-monitor` can run and be tested
  without P1 (below).
- P4 was built from 2026-12-17 to 2026-12-31 on P1's events (ADR-0001, ADR-0028). P1's events only gained something
  for it: `approvalRequired` in the transfer events, and events about what staff look at (ADR-0037).
- What P4 leaves open is in the README's [Next steps](../README.md#next-steps).

## The event envelope

Every event carries these fields (`contracts/src/main/resources/schemas/common/event-envelope.v1.json`):

| Field | Meaning |
| --- | --- |
| `eventId` | Unique id of the event. Consumers deduplicate on it. |
| `eventType` | Logical name, for example `TransferPosted`. |
| `schemaVersion` | Major version of the schema; always the topic's `v<N>` suffix. |
| `occurredAt` | UTC instant at which the business fact happened. |
| `correlationId` | The same for every event caused by one request. |
| `actorUserId` | The user (the token's subject) or the system actor that caused the event. System actors start with `system:`, for example `system:approval-expiry`; user ids never do (ADR-0008). |

**Correlation id.** One request and everything it causes share one `correlationId`: a transfer's `TransferRequested`,
`TransferApproved` and `TransferPosted` or `TransferFailed` below the approval threshold, or the recovery job's
retries of that request. Group by it to rebuild what one request did. A later request about the same thing (a checker's approval, a
reversal, a payment's transfer) carries its own correlation id, so link those by the business ids in the payload (`transferId`,
`reversalId`, `paymentId`, `consentId`). The trace id of a request is a separate thing: it travels in the Kafka
header `traceparent`, not in the event (ADR-0019).

**Order.** Kafka keeps order only within one partition of one topic. Events of one account on one topic arrive in
order (ADR-0007); events on different topics do not. A consumer reading several topics at once, especially while it
catches up on a backlog, may receive a transfer's approval before its request: the audit trail recorded exactly
that (ADR-0011, amendment of 2026-12-13). Build the business order from `occurredAt` within a `correlationId` or a
business id, never from the order of arrival. Delivery is at least once, so the same `eventId` can arrive twice.

## The topics

One topic per event type, named `banking.<area>.<event>.v<N>`; a breaking change gets a new schema and a new topic
(ADR-0001). Schemas are in `contracts/src/main/resources/schemas/`.

| Topic | Event | Key (partition) | What it says |
| --- | --- | --- | --- |
| `banking.accounts.opened.v1` | `AccountOpened` | account id | Account, IBAN, customer id, holder name, currency, opening date |
| `banking.accounts.viewed.v1` | `AccountViewed` | user id | Staff looked at accounts, with a reason code, or somebody asked for an account they may not see; ids only (ADR-0037). For the audit trail only |
| `banking.transfers.requested.v1` | `TransferRequested` | source account id | A maker created a transfer |
| `banking.transfers.approved.v1` | `TransferApproved` | source account id | Approved by a checker, or automatically below the threshold (`checkerUserId` null) |
| `banking.transfers.posted.v1` | `TransferPosted` | source account id | The money moved; `postingId` names the ledger posting |
| `banking.transfers.failed.v1` | `TransferFailed` | source account id | With `failureCode`, for example `INSUFFICIENT_FUNDS`, `REJECTED_BY_CHECKER`, `APPROVAL_EXPIRED` |
| `banking.transfers.reversal-requested.v1` | `TransferReversalRequested` | source account id | Staff asked to reverse a posted transfer, with a reason code |
| `banking.transfers.reversal-approved.v1` | `TransferReversalApproved` | source account id | A second person approved the reversal |
| `banking.transfers.reversal-rejected.v1` | `TransferReversalRejected` | source account id | The reversal was rejected; the transfer stays posted |
| `banking.transfers.reversed.v1` | `TransferReversed` | source account id | The money moved back by a compensating posting (ADR-0009) |
| `banking.transfers.viewed.v1` | `TransferViewed` | user id | Staff looked at transfers or reversals, with a reason code (`TRANSACTION_REVIEW` for the approval queues), or somebody asked for one they may not see; ids only (ADR-0037). For the audit trail only |
| `banking.consents.granted.v1` | `ConsentGranted` | customer id | A customer authorised a third party's consent |
| `banking.consents.closed.v1` | `ConsentClosed` | customer id | Rejected, revoked or expired |
| `banking.consents.account-information-read.v1` | `AccountInformationRead` | consent id | A third party read account information, or was refused |
| `banking.payments.initiated.v1` | `PaymentInitiated` | debtor account id | A payment the customer authorised became a transfer |
| `banking.payments.closed.v1` | `PaymentClosed` | debtor account id | Rejected, expired or failed before or without a transfer |
| `banking.aml.alerts.v1` | `AmlAlertRaised` | account id | P4's own: a rule matched (rule version, triggering event ids, facts, score; ids only). An R05 alert also has `sanctionsMatch`: list, list version, entry id, similarity (a name that matches several entries raises one alert for each), and the `groupingKey` shared by all alerts on one account and entry |
| `banking.aml.whitelist.v1` | `AmlWhitelistEntryChanged` | account id, list and list entry id | P4's own: a sanctions whitelist entry was proposed, approved, rejected or revoked, or its state was announced again after the topic lost it (actor `system:aml-whitelist-restatement`); the entry's whole state, never its note (ADR-0031) |
| `banking.aml.whitelist-note-revealed.v1` | `AmlWhitelistNoteRevealed` | account id, list and list entry id | P4's own: AML staff opened an entry's note, with a reason code; never the note |
| `banking.aml.alert-triage.v1` | `AmlAlertTriaged` | account id | P4's own: an analyst dismissed an alert with a reason code, or a supervisor reviewed a sampled dismissal; never the note (ADR-0032) |
| `banking.aml.cases.v1` | `AmlCaseChanged` | account id (of the alert the case was opened with) | P4's own: a step of a customer's case with the case's state after it: customer, alerts, assigned analyst, outcome and reason code, proposer and approver; never a note (ADR-0032) |
| `banking.aml.personal-data-revealed.v1` | `AmlPersonalDataRevealed` | account id | P4's own: someone opened a transfer's parties, a case's notes or a dismissal's note, with a reason code; ids only (ADR-0030, ADR-0032) |
| `banking.aml.evidence-pack-generated.v1` | `AmlEvidencePackGenerated` | account id (of the alert the case was opened with) | P4's own: a case was closed and its evidence pack stored; the case and the SHA-256 of the pack's manifest, against which `scripts/verify-evidence-pack.sh` checks a copy (ADR-0034) |
| `banking.aml.evidence-key-revealed.v1` | `AmlEvidenceKeyRevealed` | account id (of the alert the case was opened with) | P4's own: someone was given the key of the notes or of the parties (`part`) in a case's evidence pack, with a reason code; never the key. Auditors are given the notes' only (ADR-0034) |
| `banking.aml.evidence-key-destroyed.v1` | `AmlEvidenceKeyDestroyed` | account id (of the alert the case was opened with) | P4's own: one of those keys was destroyed at the end of its retention period, with the part, the outcome and the closure that decide when it was due; ITGC-DAT-01 reads it (ADR-0034) |
| `banking.aml.case-record-deleted.v1` | `AmlCaseRecordDeleted` | account id (of the alert; for a case, of the alert it was opened with) | P4's own: the whole record of a closed case or a dismissed alert was deleted 8 years after the decision; its id and both times, which ITGC-DAT-01 compares with the decision in the audit trail (ADR-0034) |
| `banking.aml.party-name-refused.v1` | `AmlPartyNameRefused` | account id (of the alert; for a case, of the alert it was opened with) | P4's own: a note was refused because it names a party, which confirms the name to its writer; who, the alert or the case, and when, never the name (ADR-0034) |
| `banking.aml.viewed.v1` | `AmlViewed` | user id | P4's own: AML staff or an auditor looked at alerts, cases, the whitelist, a risk score or a report draft, or downloaded an evidence pack, with a reason code (`ASSIGNED_CASE` if the case is in their hands); ids only (ADR-0038). For the audit trail only |
| `banking.itgc.control-run.v1` | `ItgcControlRunCompleted` | control id, such as `ITGC-SOD-01` | P4's own: an IT general control ran; its version, what it judged by, the outcome (`EFFECTIVE`, `NOT_EFFECTIVE`, `SOURCE_UNAVAILABLE` with the reason), the tests without an answer (`WHOLE_POPULATION` with `NOTHING_TO_TEST` if there was nothing to test), the audit period and counts, those from before it apart (`findingCountBeforePeriod`), never whom a finding is about (ADR-0033) |
| `banking.itgc.access-review.v1` | `AccessReviewChanged` | access review id | P4's own: a reviewer opened an access review or decided on one account (`KEEP`, `REMOVE`); ids, the verdict and counts, never the reason, a login or a role (ADR-0033) |
| `banking.itgc.evidence-pack-generated.v1` | `ItgcEvidencePackGenerated` | evidence pack id | P4's own: somebody had the evidence pack of the audit period made; the period's version and start and the SHA-256 of the pack's manifest, against which `scripts/verify-evidence-pack.sh` checks a copy (ADR-0034) |
| `banking.itgc.evidence-key-revealed.v1` | `ItgcEvidenceKeyRevealed` | evidence pack id | P4's own: an auditor was given the key of such a pack's encrypted file, with a reason code; never the key (ADR-0034) |
| `banking.itgc.evidence-key-destroyed.v1` | `ItgcEvidenceKeyDestroyed` | evidence pack id | P4's own: that key was destroyed at the end of its retention period, with the time the pack was made (ADR-0034) |
| `banking.access.refused.v1` | `AccessRefused` | user id, or the path template of a summary | The gateway answered 401 or 403: one event for each request with a valid token, a count a minute for the others (ADR-0036). For the audit trail only |
| `banking.aml.suppressions.v1` | `AmlMatchSuppressed` | account id | P4's own: a match covered by an approved whitelist entry, in place of its alert; names the entry, its approver and the list version |

Every transfer event carries both accounts and IBANs, the beneficiary name, the amount and currency, the channel
(`BRANCH`, `INTERNET_BANKING`, `MOBILE`, `OPEN_BANKING`, `API`), `makerUserId`, `checkerUserId` (null when nobody
decided) and, for open banking, `initiatingClientId`. `TransferPosted` also says whether a checker was needed
(`approvalRequired`) and which version of the thresholds decided it (`approvalPolicyVersion`); null or absent, as in
events from before 2026-12-25, leaves it open and never means no. Reversal events add the reversal id, the reason code
and both people. No event carries a TCKN.

**Retention.** Event topics keep 7 days (`KAFKA_TOPIC_RETENTION_MS`) on 3 partitions (`KAFKA_TOPIC_PARTITIONS`);
dead-letter topics keep 14 days (ADR-0010, ADR-0025). `banking.aml.whitelist.v1` is compacted instead: it keeps the
latest state of every key for good, and every change for at least those 7 days (`COMPACTED_TOPICS` of kafka-init). A consumer that is down for longer than the retention loses
events; P4 has to be back within it or keep its own copy.

## Consents, payments and their transfers

- **Consents** (ADR-0026). `ConsentGranted` names the customer, the third party's client (`tppClientId`), the scopes
  (`ACCOUNT_INFORMATION`, `PAYMENT_INITIATION`), the accounts and `validUntil`. `ConsentClosed` gives the reason
  (`REJECTED`, `REVOKED`, `EXPIRED`) and whether the third party had access until then (`previousStatus`).
- **Account information reads** (ADR-0026). `AccountInformationRead` records every read of a third party, answered or
  refused: consent, customer (null if the third party has no such consent), resource, accounts and `outcome` (`SERVED`
  or the error code). It is stored before the read is answered.
- **Payments.** `PaymentInitiated` links the payment to its transfer: `paymentId`, `consentId`, `tppClientId`,
  `customerId`, `debtorAccountId` and **`transferId`**. Everything that follows is a transfer event of that
  `transferId` (approved, posted, failed, reversed). `paymentId` is also the transfer's idempotency key in
  transfer-service. `PaymentClosed` ends a payment that moved no money: `REJECTED` by the customer, `EXPIRED` without an
  answer, or `FAILED` because transfer-service refused it, with its code in `failureReason` (for example
  `DAILY_LIMIT_EXCEEDED`).
- **Join** consent → payment by `consentId`, payment → transfer by `transferId`, transfer → its events by
  `transferId`. The payee's name and IBAN appear only in the transfer events; open-banking-service erases its copy
  once the payment is final.

## The `OPEN_BANKING` channel can be trusted

A transfer has channel `OPEN_BANKING` only if a customer authorised a third party's payment in open-banking-service,
which relayed it through transfer-service's gRPC `PaymentInitiationService` (ADR-0026, decision S4). The customer
API refuses that channel with 400 `CHANNEL_NOT_ALLOWED`, so no one can label an ordinary transfer as open banking,
and an open banking transfer cannot hide as an ordinary one: each carries
`initiatingClientId=open-banking-service`. The maker is still the customer, so segregation-of-duties rules keep
comparing people. Ownership, the single and daily limits and maker-checker apply as for any transfer. If
open-banking-service were taken over, the damage is bounded by those checks and visible on this channel; ADR-0026
lists what an attacker could and could not do. A rule that watches `OPEN_BANKING` (volume per third party, first
payment to a new payee) can rely on the field.

## How P4's consumers behave

The rules of ADR-0010, which audit-service and notification-service already follow:

- Consumer group `corebank.aml-monitor.<purpose>` (the prefix is reserved), earliest offset.
- Write `processed_events` (the `eventId`) in the same transaction as the effect; a duplicate is skipped.
  `aml-monitor`'s Kafka Streams detection keeps the ids in a state store instead, for 8 days, exactly once
  (ADR-0028).
- Only an invalid event (fails its schema, unknown type) goes to `banking.dlt.aml-monitor`, with one ERROR line of
  event id, topic and error type. Everything else is retried without limit, never skipped.
- No message content in any log, metric or span: events carry names and IBANs (ADR-0014, ADR-0019).
- Depend on `libs/consumers`. A consumer that Kafka refuses (wrong credentials, a missing ACL, a broker recreated
  before its users are back) then waits `corebank.consumers.auth-retry-interval` (10 s), polls again and continues
  from its committed offset, instead of stopping for good. Its health stays UP; the gauge
  `corebank_consumer_consuming` drops to 0 and the alarm `CorebankConsumerNotConsuming` fires after 5 minutes
  (ADR-0010, ADR-0018). The rule matches every service; Prometheus scrapes `aml-monitor`'s management port (8096),
  and its Kafka Streams application reports through the same gauge.
- Stop aml-monitor before Kafka: a broker that stops while detection commits can leave a transaction open for good, and
  detection then waits for it (ADR-0028).
- Scheduled jobs run under ShedLock as a named system actor and report through `libs/jobs` (ADR-0008, ADR-0018).

## Access P4 has to be given

**Kafka** (ADR-0025). `aml-monitor` has its SCRAM user, created by `infra/kafka/init-kafka.sh` with the password
`KAFKA_AML_MONITOR_PASSWORD` from `.env` (and its Kubernetes Secret), and in `infra/kafka/acls.sh` only what its
detection uses (ADR-0028; owner decision of 2026-12-17: rights come with the change that uses them):

- Read on `banking.accounts.opened.v1` and `banking.transfers.posted.v1`, the topics its Kafka Streams topology reads;
- under the prefix `corebank.aml-monitor.`: its consumer group (`corebank.aml-monitor.detection`, the Streams
  application id), its internal topics (Create, Read, Write, Describe, DescribeConfigs, and Delete, with which Streams
  removes consumed records from its repartition topic) and its transactional ids (exactly once);
- Write on its dead-letter topic `banking.dlt.aml-monitor`, which compose and the kind overlay create;
- Write on `banking.aml.alerts.v1`, where its detection raises alerts, and Read on it, for its alert store (group
  `corebank.aml-monitor.alert-store`);
- Read and Write on `banking.aml.whitelist.v1`, which its outbox writes and its detection reads, and Write on
  `banking.aml.suppressions.v1` and `banking.aml.whitelist-note-revealed.v1` (ADR-0031). No other service may write
  the whitelist: a forged entry would keep a sanctions match from raising its alert;
- Write on `banking.aml.evidence-pack-generated.v1`, `banking.aml.evidence-key-revealed.v1`,
  `banking.aml.evidence-key-destroyed.v1` and `banking.aml.case-record-deleted.v1`, where its outbox records the digest of
  each closed case's evidence, who was given its keys, and when the keys and the whole record went (ADR-0034);
- Write on `banking.aml.alert-triage.v1`, `banking.aml.cases.v1` and `banking.aml.personal-data-revealed.v1`, where
  its outbox records what is decided about alerts and cases and who opened their personal data (ADR-0032). Write on
  `banking.aml.party-name-refused.v1` for the notes refused for naming a party (ADR-0034). ITGC-APP-02 tests second
  approvers on the cases topic;
- Write on `banking.aml.viewed.v1`, where its outbox records who looked at what, and why (ADR-0038). Only audit-service
  reads it.

Its party hold (ADR-0030) reads `banking.transfers.posted.v1` as well, in the group `corebank.aml-monitor.party-hold`;
the topic and the prefix are granted above, so it needs no grant of its own. It holds every transfer's IBANs and
beneficiary name for 96 hours, encrypted under `AML_PII_KEYS`, and keeps those of alerted transfers. Its risk score
reads `banking.accounts.opened.v1` in the group `corebank.aml-monitor.account-customers` and keeps only each account's
customer id, never the holder's name or the IBAN; it needs no grant of its own either. Sanctions re-screening reads the
same topic in the group `corebank.aml-monitor.account-holders` and keeps each account holder's name, encrypted under
`AML_PII_KEYS`, to compare it with a new list version (ADR-0031). P1 publishes no event for a closed account or a
changed name, so a stored name is neither erased nor updated yet (ADR-0030).

audit-service reads the prefix `banking.aml.`, so P4's events enter the hash chain. A rule that needs another topic
adds its grant in the change that uses it.

`itgc-controls` has a user of its own too (`KAFKA_ITGC_CONTROLS_PASSWORD`), which may only read what it tests (ADR-0033):

- Read on `banking.transfers.posted.v1`, `banking.transfers.reversed.v1`, `banking.aml.alert-triage.v1`,
  `banking.aml.cases.v1`, `banking.aml.case-record-deleted.v1` and `banking.aml.evidence-key-destroyed.v1`, in groups
  under the prefix `corebank.itgc-controls.`;
- Write on its dead-letter topic `banking.dlt.itgc-controls` and on the prefix `banking.itgc.`, for its own results.

audit-service reads the prefix `banking.itgc.` too, so the controls' results enter the hash chain. Nobody else does.

The gateway's user (`KAFKA_GATEWAY_PASSWORD`) may write `banking.access.refused.v1` and nothing else, and reads no topic
(ADR-0036).

`allow.everyone.if.no.acl.found` is false: without these, Kafka refuses the consumer, and the alarm above fires.

**PostgreSQL** (ADR-0029). `aml-monitor` logs in as the role `aml_monitor` (`AML_DB_USERNAME`, `AML_DB_PASSWORD`),
which owns `corebank_aml` and may connect to no other database; `postgres-databases` creates it. `itgc-controls` has
its own role `itgc_controls` (`ITGC_DB_USERNAME`, `ITGC_DB_PASSWORD`) and database `corebank_itgc` the same way. The superuser `POSTGRES_ADMIN_USERNAME`
(`corebank`) is for administration only and no service uses it: ITGC-AR-02 lists it as a privileged account with that
owner and justification, and every service role with its one database.

**HTTP, through the gateway** (ADR-0015). People need the realm role `AUDIT_READ` for all four endpoints:

| Endpoint | Service | What it gives |
| --- | --- | --- |
| `GET /audit/verify` | audit-service | `VALID`, or the first changed, removed or cut record of the hash chain (ADR-0011) |
| `GET /audit/subjects/verify` | audit-service | Whether the index by subject says what the chain says, and which messages are unreadable or were erased (ADR-0039) |
| `GET /audit/records` | audit-service | The trail, paged, IBANs and names masked; needs a `reason`, and every read is a record of the trail itself (ADR-0021). Can be searched by account, transfer, customer, alert, case or whitelist entry (ADR-0039) |
| `GET /ops/reconciliation-runs` | account-service | Every nightly balance-to-ledger run and its imbalances, as differences without balances (ADR-0023) |

The automated IT general controls read them with the confidential client `itgc-controls`
(`ITGC_CONTROLS_CLIENT_SECRET`), whose service account holds `ITGC_COLLECTOR` and, in Keycloak, `view-users` and
`view-events` and may look at the client `realm-management`, which shows who administers the realm (ADR-0033).
`ITGC_COLLECTOR` opens all of them but the records. Its token names only the gateway, audit-service and account-service; for Keycloak's admin API
it asks for a token with the scope `kc-admin-api`. The only other client that may is `audit-service`
(`AUDIT_SERVICE_CLIENT_SECRET`), which holds `view-events` and brings Keycloak's events into the audit trail: the service
that tests the trail does not write it (ADR-0035).

P4's own API, the AML API of `aml-monitor` (ADR-0028), is routed by the gateway under `/api/v1/aml/**` and checks
tokens that name `aml-monitor` in their audience (the command-line client's and the panel's do).
So far it serves `GET /api/v1/aml/customers/{customerId}/risk-score`, a customer's score and breakdown, for
`AML_ANALYST` and `AML_SUPERVISOR`, and the sanctions whitelist under `/api/v1/aml/sanctions-whitelist` (ADR-0031),
whose notes `AUDIT_READ` may open too. Alerts, their dismissal and its review, and cases are under `/api/v1/aml/alerts`,
`/api/v1/aml/dismissal-reviews` and `/api/v1/aml/cases` (ADR-0032), for the two AML roles only, except that `AUDIT_READ`
may open notes, for the reason `AUDIT_SAMPLING` only; every other role gets 403, and so does every token without a login session, which is what a service account gets
(ADR-0033). aml-monitor has no service account: it calls no other
service with a token. Every `GET` needs `reason` (`CASEWORK`, `DECISION_REVIEW` or `INVESTIGATION`; for `AUDIT_READ`,
which may only download evidence packs, `AUDIT_SAMPLING`) and answers 400 `VIEW_REASON_REQUIRED` without one. The analyst a
case is assigned to needs none for that case, its alerts, its report draft and the customer's undecided alerts until it
is closed (ADR-0038).

The ITGC API of `itgc-controls` is routed under `/api/v1/itgc/**` and checks tokens that name `itgc-controls` in their
audience (the command-line client's and the panel's do). So far it serves, for `ITGC_REVIEWER` and `AUDIT_READ`:
`GET /api/v1/itgc/sod-matrix`, `GET /api/v1/itgc/controls` (every control with its latest run and how regularly it ran in
the audit period: expected interval, runs, runs without a verdict, missed runs, longest pause), `GET /api/v1/itgc/control-runs` (the latest runs, `?control=` for one control),
`GET /api/v1/itgc/control-runs/{id}` (one run with its audit period, its findings, those from before it under `beforePeriod`, the auditor's sample and, for ITGC-AR-02, every privileged account and
recent role change) and `GET /api/v1/itgc/findings`
(every finding, `OPEN`, `RISK_ACCEPTED` or `RESOLVED`; an accepted one names its risk acceptance, one from before the audit period says `beforePeriod`; `firstFoundAt` and `resolvedAt` say how long it took, and one that comes back is a line of its own). Access reviews are under `/api/v1/itgc/access-reviews`: the latest ones and
`/{id}`, one with its accounts and decisions, for both roles; `POST` on the first opens a review and
`POST /{id}/accounts/{accountId}/decision` decides on one account, never on one's own access (403 `OWN_ACCESS`).
`ITGC_REVIEWER` opens reviews and decides on everybody but the reviewers; `INFOSEC_OFFICER` reads the reviews and
decides on the reviewers only (403 `INDEPENDENT_APPROVAL_REQUIRED`, `CONTROL_REVIEWER_REQUIRED`). A token without a login session gets 403 everywhere.

**Realm roles** (ADR-0012), fixed names, conflicting roles never on one person:

| Role | Who |
| --- | --- |
| `TRANSFER_CREATE` | Customers (through the customers group only) |
| `TRANSFER_APPROVE` | Staff checker: approves or rejects others' transfers and reversals |
| `TRANSFER_REVERSE` | Staff: requests a reversal |
| `ACCOUNT_ADMIN` | Staff: opens and reads accounts |
| `USER_ADMIN` | Staff: manages customer logins, cannot grant roles |
| `AUDIT_READ` | Staff or auditor: audit trail, chain verification, reconciliation runs; in aml-monitor, opening notes for the reason `AUDIT_SAMPLING` and downloading evidence packs (ADR-0031, ADR-0032, ADR-0034) |
| `LEDGER_POSTING`, `ACCOUNT_LOOKUP`, `PAYMENT_INITIATION` | Service accounts only, never a person |
| `ITGC_COLLECTOR` | itgc-controls' service account only, never a person: chain verification and reconciliation runs (ADR-0033) |
| `OB_TPP` | Third party providers' clients |
| `AML_ANALYST` | P4 staff: reads alerts and risk scores, triages alerts, works cases (`amlanalyst1`, `amlanalyst2`) |
| `AML_SUPERVISOR` | P4 staff: approves what an analyst proposes (`amlsupervisor1`); never also an analyst or a transfer role |
| `ITGC_REVIEWER` | P4 staff: reads the IT general controls and decides in access reviews, never on their own access (`itgcreviewer1`, `itgcreviewer2`); never also `USER_ADMIN` or an AML role (ADR-0033) |
| `INFOSEC_OFFICER` | Staff: information security, decides on the control reviewers' own access in access reviews and nothing else (`infosecofficer1`, `infosecofficer2`); never also `ITGC_REVIEWER`, `USER_ADMIN` or an AML role (ADR-0033) |

The AML staff log in with `COREBANK_AML_USER_PASSWORD`, not the demo password, so that P1's demo password does not
open transaction monitoring, the reviewers with `COREBANK_ITGC_USER_PASSWORD` and the information security
officers, who approve them, with `COREBANK_INFOSEC_USER_PASSWORD`. `RealmExportE2EIT` keeps the roles that conflict
apart.

Keycloak records logins and admin events (who changed which user or role) for P4's access reviews; they are in
Keycloak, not in Kafka or the audit trail (ADR-0012).

## Synthetic data only

- No real personal data, anywhere. Names come from Faker with the Turkish locale; TCKNs satisfy the check-digit
  algorithm but are random; IBANs are valid TR IBANs with the unassigned bank code `99999`.
- `tools/synthetic-generator` must follow the same rules, so its events are indistinguishable in form from P1's.
- Events never carry a TCKN. They do carry names and unmasked IBANs, stored by Kafka as they are (ADR-0014): treat
  every event as personal data, and never put an IBAN unmasked or a TCKN in a log, exception message or metric.

## Running P4 without P1

`aml-monitor` needs only Kafka with the topics above, its user and ACLs, and events that follow `contracts`.
`tools/synthetic-generator` produces them (ADR-0028):

- through the generated DTOs of `contracts`, each event checked against its schema before it is written;
- keyed as the table says, with the relay's headers (`eventId`, `eventType`, `schemaVersion`) and the full envelope:
  a new `eventId` per event, one `correlationId` per simulated request, `occurredAt` in event time (each account's
  events in order, the topics a few minutes out of order, as P1's relays publish them), user actors only;
- `AccountOpened` and `TransferPosted`, with the patterns of rules R01 to R06 (structuring, pass-through,
  dormant and new accounts, sanctioned parties, round trips), a near miss for each and eight known blind spots
  (`EXPECTED_MISS`, behaviour a rule misses by design; `docs/aml-evaluation.md`), labelled in `labels.jsonl` by event
  ids only; a new rule brings its patterns with it;
- normal traffic from a 30-day warm-up before the period, so that accounts in use have a history when it starts;
- synthetic data only: Datafaker's Turkish names, IBANs of the bank code 99999, no TCKN;
- the same events and labels, byte for byte, for the same settings and seed (`corebank.generator.traffic.seed`).

A run writes `events.jsonl` and `labels.jsonl` to a directory, or publishes the events to Kafka and writes the labels:

```bash
./mvnw -q -pl tools/synthetic-generator -am package -DskipTests
java -jar tools/synthetic-generator/target/synthetic-generator-0.1.0-SNAPSHOT.jar --corebank.generator.output-directory=/tmp/p4-run
```

It publishes only where it has a Kafka user of its own. The standalone P4 project gives it one: `scripts/p4-standalone.sh`
starts `docker-compose.p4.yml` (project `corebank-p4`: PostgreSQL, Kafka, aml-monitor, itgc-controls), publishes one run, waits
until both services have read every event, none dead-lettered, and checks what each of the nine controls says without P1. CI runs it in the job "P4 standalone smoke test". P1's stack
never creates the generator's user (`KafkaSecurityE2EIT`), so synthetic transfers cannot reach its audit trail.

P1's compose stack can feed `aml-monitor` too: `docker compose --profile demo run --rm demo-data` and the k6 load test
(`scripts/load-test.sh`, its own compose project) produce real events through the gateway, and
`docker compose --profile demo run --rm demo-alerts` makes transfers that raise alerts of R01, R04 and R05.

## Left open by P1

- **customer-service is a skeleton and not deployed.** There is no `CustomerCreated` event and no KYC status; the
  customer id in events is the one the account was opened for (decision K17 of week 6).
- **The Oracle reporting profile** was not built; only PostgreSQL.
- **Dead-lettered events** are reprocessed by hand (ADR-0010); until then they are missing from the audit trail.
- **The audit hash chain is not anchored outside the database** (ADR-0011).
- **Names and IBANs in Kafka are not encrypted at rest** (ADR-0014).
- **Transfers flagged for review** (`POSTING_ID_CONFLICT`, `RECOVERY_EXHAUSTED`, `POSTING_ALREADY_REVERSED`) have a
  table row, a log line and an alarm, but no API and no event.
- The rest are in the README's [Known limitations and next steps](../README.md#known-limitations-and-next-steps).
