# ADR-0001: Event contracts are designed for the transaction monitoring component

- **Status:** Accepted
- **Date:** 2026-10-06

## Context

A transaction monitoring and IT general controls component (`services/aml-monitor/`) will be added to this repository
later. It consumes the core banking events, applies rules (thresholds, velocity, sanctions screening, segregation of
duties) and must also run on its own with synthetic data (`tools/synthetic-generator/`). If the event contracts were
shaped only by today's P1 consumers, adding it later would mean breaking changes or a second, divergent event stream.

## Decision

The event contracts were designed with the transaction monitoring and audit component in mind, which will be added to
the same repository.

1. **A separate `contracts` module** holds versioned JSON Schemas (draft 2020-12) and the DTOs generated from them
   (jsonschema2pojo). It is the only code shared between services and with `aml-monitor`; domain code is never
   shared. `EventCatalog` lists every event with its type, schema version, topic and schema file.
2. **Versioned topics:** `banking.accounts.opened.v1`, `banking.transfers.approved.v1`, `banking.transfers.posted.v1`.
   A breaking change creates a `.v2` schema and topic; the old one keeps running until its consumers have moved.
3. **Common envelope on every event:** `eventId`, `eventType`, `schemaVersion`, `occurredAt`, `correlationId`,
   `actorUserId`. Schemas pin `eventType` and `schemaVersion` with `const` and reject unknown properties.
4. **Fields the monitoring rules need are in the contract from the start:** transfer events carry source and target
   account (id and IBAN), beneficiary name, amount and currency, channel, `makerUserId` and `checkerUserId`.
   `checkerUserId` is nullable: transfers below the approval threshold are approved automatically and have no
   checker. `AccountOpened` carries the opening date.
5. **Amounts are decimal strings with exactly two fraction digits** (`"1500.00"`), so no consumer can parse money as a
   binary floating point number.
6. **Partition key is the account id** (the source account for transfers), so one account's events stay ordered.
7. **Retention of several days** (7 by default) and **no single-consumer assumption:** `aml-monitor` reads with its own
   consumer group and can replay.
8. **Events are written through a transactional outbox** in the same database transaction as the business change.
9. **Data minimisation:** events never carry a TCKN.

Items that belong to later roadmap weeks follow the same reasoning and are recorded here so they are not forgotten:
Keycloak roles with stable exported names (`TRANSFER_CREATE`, `TRANSFER_APPROVE`, `ACCOUNT_ADMIN`, `USER_ADMIN`) in a
committed `realm-export.json`, and auditable endpoints `/audit/verify` and `/ops/reconciliation-runs`.

## Consequences

- Adding `aml-monitor` needs no change to producers: it depends on `contracts` and subscribes to existing topics.
- Producers prove conformance in their own tests: account-service validates the outbox payload against the published
  schema (`ContractSchemaValidator` from the contracts test-jar).
- Contract changes need care: additive, optional fields are fine within a version; anything else needs a new version.
- Generated DTOs are mutable JavaBeans (a jsonschema2pojo limitation); services map them at the edge and never use
  them as domain objects.

## Amendments

- **2026-10-07:** `TransferRequested` v1 (`banking.transfers.requested.v1`) and `TransferFailed` v1
  (`banking.transfers.failed.v1`) were added under the same rules, completing the four transfer events. Both are
  additive. `TransferRequested` pins `checkerUserId` to null and carries `approvalRequired`, so segregation-of-duties
  checks can expect an approval with a checker for every transfer above the threshold. `TransferFailed` carries a
  `failureCode` from an open set of upper-case codes instead of an enum or free text: a new reason is not a breaking
  change, and no personal data can leak through a message.
- **2026-12-07:** the four reversal events (ADR-0016) were added under the same rules: `TransferReversalRequested`,
  `TransferReversalApproved`, `TransferReversalRejected` and `TransferReversed` v1, each on its own topic
  (`banking.transfers.reversal-requested.v1`, `...reversal-approved.v1`, `...reversal-rejected.v1`, `...reversed.v1`;
  a multi-word event name is joined with hyphens). They share `transfer-reversal-details.v1.json`, which extends the
  transfer details with the reversal's id, its reason code (a closed enum of five codes) and its own maker-checker
  pair, so the monitoring rules see both pairs. `rejectionCode` is an open set of upper-case codes like
  `failureCode`.
- **2026-12-08: the contracts and small, security-critical technical libraries are shared; domain code never is.**
  Item 1 said the contracts are the only shared code. That has a cost the first SonarCloud analysis made visible:
  10.0% duplicated lines (2,343 of 16,856), every block in a file whose copy is in another service. Among them was the
  encryption code (ADR-0014), copied into account-service, transfer-service and audit-service.

  **Decision:** besides the two contract modules, small technical libraries whose mistakes are security problems are
  shared. The first is `libs/crypto`: field encryption (`FieldCipher`), keyed hashes (`KeyedHash`, the TCKN's blind
  index and the idempotency store's names), key loading (`EnvironmentKeysets`, `NumberedKey`) and their exceptions.
  The reason: several copies of the same encryption code carry the risk that a fix to one copy is forgotten in
  another; one copy means one review, one set of tests and one place to fix. Such a library:
  - depends on the JDK and its own technical dependency only (Tink here). An ArchUnit rule in the library refuses
    anything else, so it can know no service, no domain code and no Spring;
  - leaves to each service what is the service's own: the names of its settings, its key port (`KeyMaterialSource`),
    the list of its encrypted columns (`ProtectedColumn`, which implements the library's `EncryptedColumn`) and the
    Spring wiring;
  - pins what stored data depends on. The associated data of a ciphertext keeps the format `table.column:row`, and a
    library test decrypts a value written in that format.

  **Domain code is never shared**, value objects included: `Money`, `Iban` and `DomainException` stay copies in
  account-service and transfer-service, because each service's domain may change on its own.

  **The other technical copies stay where they are for now:** the transactional outbox and its relay (ADR-0007: the
  JDBC store, the ordered Kafka sender, the relay, its cleanup job, the outbox entity, the `traceparent` reader; moved
  into `libs/outbox` on 2026-12-10, below), the scheduled job metrics (ADR-0018; moved into `libs/jobs` on 2026-12-10,
  below), the security error handlers (moved into `libs/security` on 2026-12-10, below) and the requester
  authentication (ADR-0012), the logging context filter
  (ADR-0019), the migration that encrypted existing rows (ADR-0014), and the consumers' log
  fields and dead-letter recoverer (ADR-0010). **Rule:** a copied technical class that needs a change of behaviour
  moves into a library under the rules above first, instead of being changed in every copy; the move gets an
  amendment here. A mechanical change that leaves the behaviour as it is and is applied identically to every copy
  (deleting dead code, renaming) is made in the copies, which stay identical to each other. The rule is there to keep
  the copies from drifting apart; deleting the same line from both copies does not make them drift. (Clarified on
  2026-12-08, when SonarCloud reported a null check that can never be true in both copies of `OutboxRelay`.)

  **Consequences:** a change to a library releases every service that uses it, which is what a security fix needs.
  The services' tests of their own settings and columns stay in the services; the library's tests moved with it.
- **2026-12-08: SonarCloud's duplication figure and its quality gate.** SonarCloud analyses every pull request and
  every push to main (ADR-0017). The duplication that remains after `libs/crypto` comes from the copies listed above
  and is shown as it is: nothing is excluded from the duplication check to hide it. The "Sonar way" gate judges new
  code only, with at most 3% duplicated lines in what a change adds. Changing a copied technical class in more than
  one service can therefore turn the gate red, which backs the rule above: a change of behaviour moves the class into
  a library instead.
  A change to a domain copy (`Money`, `Iban`) made in both services would turn it red as well; such a change is
  decided in its own pull request.
- **2026-12-10: the outbox is the second library, `libs/outbox`.** open-banking-service (ADR-0026) publishes events
  too, and a third copy of the outbox would put several hundred duplicated lines into one pull request, past the
  gate's 3%. The owner decided to move the outbox into a library first, in a pull request of its own that changes no
  behaviour, and widened the rule: a shared technical library may also be code whose mistakes lose or reorder
  events, not only code whose mistakes are security problems. Domain code is still never shared.

  `libs/outbox` holds the writer (`OutboxWriter`, which now writes the row with JDBC instead of each service's JPA
  entity), the relay, the ordered Kafka sender, the cleanup job, the backlog metric, the `traceparent` reader, the
  producer listener that keeps message contents out of the log, and their Spring wiring (`OutboxAutoConfiguration`).
  Like `libs/crypto`, it knows no service, no domain and no event contract, which an ArchUnit rule in the library
  checks; unlike it, it depends on Spring (JDBC, Kafka, scheduling) and Micrometer, because that is what it is. What
  stays in each service: its contracts and the messages built from them (`Outbox*EventPublisher`), how a message is
  stored (`OutboxPayloadCodec`: encrypted for its row in account- and transfer-service), how its jobs are monitored
  (`OutboxJobs`, over the service's `ScheduledJobMetrics`), the `outbox_event` table in its own migrations,
  and the `corebank.outbox.relay` settings. The relay's behaviour tests (ordering across instances, row locks, Kafka
  outages, metrics, cleanup, the writer) moved into the library; each service keeps the tests of its own events:
  encrypted in the outbox, valid contracts on their topics, no personal data in the log, an undecryptable row never
  skipped. A service supplies the codec and the jobs as two beans built with the library's factories
  (`OutboxPayloadCodec.of`, `OutboxJobs.of`) from its field cipher and its job metrics: an adapter class per service
  would be the same class in every service, a copy this amendment exists to avoid.
- **2026-12-10: the scheduled job metrics are the third library, `libs/jobs`.** open-banking-service (ADR-0026) runs
  the outbox relay and its cleanup, which are monitored jobs (ADR-0018), and later its own consent expiry job. A third
  copy of `ScheduledJobMetrics` would again have put a whole class of duplicated lines into one pull request. The owner
  decided to move it first, in a pull request of its own that changes no behaviour: `ScheduledJobMetrics`, its settings
  (`ScheduledJobMonitoringProperties`, `corebank.jobs.monitoring.stale-after`) and `RunOutcome`, with a Spring Boot
  auto-configuration (`JobMetricsAutoConfiguration`) that builds the bean from the service's meter registry and clock.
  Mistakes there hide a stuck job, which is why it qualifies under the rule above. Like the other libraries it knows no
  service and no domain (ArchUnit); each service keeps the list of its jobs in its settings and its job classes, and
  `ScheduledJobMetricsTest` moved into the library. The meter names, tags and alarms (ADR-0018) are unchanged.
- **2026-12-10: the access token handling is the fourth library, `libs/security`.** open-banking-service (ADR-0026)
  gets an HTTP API and calls account-service's gRPC API, so it needs what account-, transfer- and audit-service already
  had as identical copies: the token rules (`TokenRules`, `TokenProperties`) and decoder, the problem details of a
  missing or refused token (`ProblemDetailSecurityHandler`), the management endpoints' filter chain (ADR-0018), and
  transfer-service's service account token for internal gRPC calls (`ServiceAccountTokenSupplier`,
  `ServiceTokenProperties`, ADR-0013). A fourth copy would have put about 500 duplicated lines into one pull request.
  Mistakes there are security problems, which is why it qualifies under the rule above. The owner decided to move them
  first, in a pull request of its own that changes no behaviour, with two Spring Boot auto-configurations:
  `ResourceServerAutoConfiguration` (servlet services: the decoder, the problem handler and the management chain) and
  `ServiceTokenAutoConfiguration` (services that set `corebank.security.service-token.registration-id`; its OAuth2
  client and gRPC dependencies are optional, so services without an internal client do not get them). The roles of the
  realm are read by `RealmRoles`, used by each service's own token converter. Each service keeps its endpoint rules
  (`SecurityConfig`), its token converter and its client registration. transfer-service's token settings moved from
  `corebank.transfer.account-service.service-token` to `corebank.security.service-token` (same values), and its token
  is now kept in Spring Boot's authorized client service instead of an identical bean of its own. The gateway is
  reactive and keeps its own token classes. Like the other libraries it knows no service and no domain (ArchUnit);
  `ServiceAccountTokenSupplierTest` moved into the library.
- **2026-12-10: `initiatingClientId`, an optional field of the transfer details.** A payment that a third party
  initiated and the customer authorised in open-banking-service becomes a transfer whose maker is the customer
  (ADR-0026). The service that relayed it is published as `initiatingClientId` in `transfer-details.v1.json`, so every
  transfer and reversal event carries it: the realm client id (`open-banking-service`), or null for a customer's own
  request. It is additive and optional, so v1 stays: notification-service reads only the fields it needs from the JSON
  tree and audit-service keeps whole messages, so a consumer of an older build is not disturbed by it during an
  update. Monitoring (P4) tells relayed payments apart by the channel `OPEN_BANKING` and this field together. It names
  a service, never a person, and the schema limits it to a client id's characters.
- **2026-12-13: the consumers' behaviour on refused access is the fifth library, `libs/consumers`.** The load test
  (docs/performance.md) found both consumers stopping for good when Kafka refused their credentials (ADR-0010,
  amendment of 2026-12-13). The fix is the same in audit-service and notification-service and must be in every future
  consumer (P4's aml-monitor): a retry interval for refused credentials or access and a metric that shows whether each
  consumer is consuming. A mistake there hides a stuck consumer, so it qualifies under the rule above. As Spring Boot
  auto-configuration it applies to every listener container of a service that depends on it, with nothing to list;
  it knows no service and no domain (ArchUnit). The error handlers and dead-letter recoverers stay copies (ADR-0010):
  their behaviour did not change.
- **2026-12-21: the token's user moves into `libs/security`.** P4's aml-monitor needed audit-service's token converter
  (subject and realm roles) unchanged, and SonarCloud counted the second copy as duplicated new code. The owner
  decided that a copied technical class moves into its library, which every service then uses, before the copy is
  made. `libs/security` gains `TokenSubjects`, the rule every servlet service's converter repeated (the subject is a
  usable user id, never a `system:` principal, ADR-0008; otherwise 401), and `UserTokenConverter`, the whole
  converter for a service that needs only the user and the realm roles (audit-service, then aml-monitor).
  account-service and open-banking-service keep converters of their own, because they read a customer id or a third
  party's client, and take the user from `TokenSubjects`; open-banking-service so refuses a subject that is not a
  usable actor id too, which the others already did. transfer-service applies the rule through its domain `UserId`,
  which stays in its domain; the gateway is reactive, does not use the library and keeps its own.
- **2026-12-21: duplication the architecture requires is left out of SonarCloud's count, file by file.** aml-monitor's
  API (ADR-0028) brought the fifth copy of `GlobalExceptionHandler` and the fourth of `DomainException`, and the
  gate's 3% of new code turned red. These copies are not drift waiting to happen: `DomainException` is domain code,
  which is never shared (above), and each service's `GlobalExceptionHandler` maps that service's own
  `DomainException` and `ErrorCategory`, so it cannot move into a library without them. The owner decided to leave
  exactly these files out of the duplication check (`sonar.cpd.exclusions` in the root `pom.xml`), each by its full
  path and never by a pattern, so that any other copy, and any new file of the same name, is still counted. This
  narrows the statement of 2026-12-08 that nothing is excluded; it does not change the rule that a copied technical
  class moves into a library before it changes (the token converter did, the same day). A new service with an API
  adds its two paths in the change that creates them. The files are still analysed for everything else.
- **2026-12-25: `ItgcControlRunCompleted` v1 names the tests without an answer.** ITGC-AR-01 (ADR-0033) can answer some
  of its tests and not another. The payload got the optional `unavailableTests`, `unavailableReason` two more values,
  and an outcome `SOURCE_UNAVAILABLE` may now come with a population. The last two are more than an optional field, so
  the rule above asks for a v2. The owner's stack and every other one still ran a revision without this topic, which
  was a day old, so v1 was changed in place: no event and no consumer of the first form exists outside CI.
- **2026-12-25: `approvalRequired` and `approvalPolicyVersion`, optional fields of `TransferPosted`.** Without them nobody
  could tell a transfer that needed no checker from one that went without: `checkerUserId` is null for both, and a consumer
  would have to know the amount and the thresholds of that day. `TransferRequested` always had `approvalRequired` and
  gets the version too. Both are additive and optional, so v1 stays. Null or absent means the event does not say, never
  false (ITGC-APP-01, ADR-0033).
- **2026-12-26: evidence packs are the sixth library, `libs/evidence`.** Two services make packs: aml-monitor one per closed
  case (ADR-0034), itgc-controls one per audit period (ADR-0033). The owner decided to move what they have in common into
  a library before the second one is written, the encryption and the keys included. It qualifies under the rule of
  2026-12-08 twice over: a mistake in the encryption shows what a pack is meant to hide, and a mistake in the manifest
  makes evidence worthless years later, when nobody can make it again. An auditor also has one script and one set of
  rules for both.

  `libs/evidence` holds the archive with its manifest and `SHA256SUMS` (`EvidenceArchive`), the tables (`CsvTable`), the
  reports (`PdfReport`), the encryption of a confidential file (`EncryptedFile`, with SonarCloud's exception for S3329
  and its reason), the random key of such a file (`PackKey`) and the form in which it is stored (`KeySafe`, over
  `libs/crypto`). It knows no service, no domain and no Spring (ArchUnit). Each service keeps what is in its pack, who
  may ask for a key, the table its keys are in and the condition under which a row, and with it the key, may be deleted:
  those differ, and each service's database enforces its own.

  A service's domain still depends on nothing but the JDK, so its value objects for a key and a digest stay in the domain,
  and only its infrastructure uses the library. The move changes no behaviour: packs have the same files and the same
  manifest (`EvidenceArchiveTest` pins its form), and keys stored before it open as they did.
