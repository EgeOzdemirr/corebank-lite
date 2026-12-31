# ADR-0028: Transaction monitoring and IT general controls are two services fed by Kafka, and run without P1

- **Status:** Accepted (implemented step by step during P4)
- **Date:** 2026-12-17

## Context

P1 is complete and was built for P4 from the start (ADR-0001): versioned topics, one envelope, the account id as the
partition key, seven days of retention, the consumer group prefix `corebank.aml-monitor.` reserved, `libs/consumers`,
`/audit/verify`, `/ops/reconciliation-runs` and fixed role names. `docs/p4-handover.md` lists what P4 receives.

P4 adds two things that answer to different people:

- **Transaction monitoring (AML):** rules over the transfer events (structuring, pass-through, dormant and new
  accounts, round trips), sanctions screening of names, a customer risk score, and case management from alert to a
  closure that a second person approves. Compliance runs it.
- **IT general controls (ITGC):** automated tests of P1 itself and of the AML component: conflicting roles,
  access reviews against a staff list, change management on the repository, the nightly reconciliation and the audit
  chain, and application controls such as a transfer whose maker is its checker. Each control gives a verdict, a
  sample and an evidence pack. Internal audit relies on it.

Both must also run without P1, on synthetic events (`tools/synthetic-generator/`), so that rules can be measured
against labelled data and the component can be shown on its own.

## Decision

### Three new modules

| Module | Role | Ports (HTTP, management) | Database |
| --- | --- | --- | --- |
| `services/aml-monitor/` | Detection, alerts, sanctions screening, risk score, cases, case evidence packs | 8085, 8096 | `corebank_aml` |
| `services/itgc-controls/` | IT general controls, control report, ITGC evidence packs | 8086, 8097 | `corebank_itgc` |
| `tools/synthetic-generator/` | Events that follow `contracts`, with labelled suspicious patterns | none | none |

Both services follow the layers of CLAUDE.md, checked by ArchUnit, depend on `contracts` and the shared libraries,
never on `contracts-grpc` or on another service's code. Domain code is not shared (ADR-0001).

### Why two services, not one

**Independence.** Transaction monitoring is the second line of defence (compliance); testing controls is the third
(internal audit). A control that tests a system cannot live inside it: the segregation of duties matrix checks the
AML roles too, and an application control checks that every AML case closure had a second approver. If the controls
ran in aml-monitor, a change to aml-monitor could change what is reported about it.

**Least privilege.** The controls need to read Keycloak's users, roles and events, and need a token that reads the
repository on GitHub. aml-monitor processes names and IBANs. Putting both in one process would let one compromise
reach both. So itgc-controls has its own database, its own Keycloak client and its own Kafka user, and holds only
read rights on what it controls; aml-monitor has no service account, no Keycloak admin rights and no GitHub token.
ADR-0033 records the controls and their rights in detail.

### Detection in Kafka Streams, persistence in a plain consumer

aml-monitor detects with **Kafka Streams** (windowed counts and sums per account, state such as the last activity of
an account or its opening date). The topology knows no database: its output is an alert event on a versioned topic,
`banking.aml.alerts.v1`, carrying identifiers only. A plain Spring Kafka consumer of the same service writes alerts to
PostgreSQL under ADR-0010 exactly as audit-service does: `processed_events` in the transaction of the effect, only an
invalid event to the dead-letter topic, everything else retried without limit. Case management, the API and the panel
work on that database.

The split keeps the topology testable without Docker (`TopologyTestDriver`, the same events give the same alerts),
keeps database side effects out of Streams' transactions, and lets case management use the consumer rules P1 has
already proved.

**ADR-0010 inside Streams:**

- Deduplication on `eventId` in a windowed state store that keeps ids for eight days, longer than the topics' seven.
- `processing.guarantee=exactly_once_v2` for the topology's own state and output.
- Windows run on event time: a timestamp extractor reads `occurredAt` from the envelope, with a grace period from
  configuration, because events of one transfer arrive out of order across topics (ADR-0011, amendment of
  2026-12-13). The generator can then produce months of history in minutes.
- An invalid event goes to `banking.dlt.aml-monitor` with one ERROR line (event id, topic, error type).
- When Kafka refuses the application, its stream thread is replaced after `corebank.consumers.auth-retry-interval`,
  and the gauge `corebank_consumer_consuming` reports the Streams state, so `CorebankConsumerNotConsuming` covers it.
  That support goes into `libs/consumers`, the library's first change of behaviour since it was created (ADR-0001).
- No message content in any log, metric or span.

### Kafka: users and access control lists

Each new service gets its own SCRAM user and only the rights below (ADR-0025's `acls.sh`); what no ACL allows is
refused.

| User | Resource | Pattern | Operations |
| --- | --- | --- | --- |
| aml-monitor | topics `banking.accounts.`, `banking.transfers.`, `banking.consents.`, `banking.payments.` | prefixed | Read, Describe |
| aml-monitor | group `corebank.aml-monitor.` | prefixed | Read, Describe |
| aml-monitor | topics `corebank.aml-monitor.` (Streams' internal changelog and repartition topics) | prefixed | Create, Read, Write, Describe, DescribeConfigs, Delete |
| aml-monitor | transactional id `corebank.aml-monitor.` | prefixed | Write, Describe |
| aml-monitor | topics `banking.aml.` | prefixed | Read, Write |
| aml-monitor | topic `banking.dlt.aml-monitor` | literal | Write |
| itgc-controls | topics `banking.transfers.`, `banking.aml.` | prefixed | Read, Describe |
| itgc-controls | group `corebank.itgc-controls.` | prefixed | Read, Describe |
| itgc-controls | topics `banking.itgc.` | prefixed | Read, Write |
| itgc-controls | topic `banking.dlt.itgc-controls` | literal | Write |
| both | cluster | — | IdempotentWrite |

Streams names its internal topics after its `application.id` and uses it as its consumer group. The application id
is `corebank.aml-monitor.detection`, inside ADR-0010's group prefix, so one set of prefixed ACLs covers the group,
the internal topics and the transactional ids, and aml-monitor may create topics under its own prefix and nowhere
else. itgc-controls does not use Streams and creates no topic. audit-service gets Read on `banking.aml.` and
`banking.itgc.`, so alerts, case decisions, control runs and evidence pack digests enter the hash chain. The
end-to-end access control test pins each grant with a refused counterpart.

### Personal data stays where it is needed

P1's events carry names and IBANs (ADR-0014's known limit). P4 does not add copies:

- State stores and their changelog topics, which Kafka keeps compacted and therefore without end, hold identifiers,
  amounts and keyed hashes of IBANs only, never a name.
- A name is kept only for an alerting transfer, encrypted with `libs/crypto`, and erased on a schedule separate from
  the case record, which is kept longer (ADR-0030).
- Events P4 publishes (`banking.aml.*`, `banking.itgc.*`) carry identifiers, rule ids and versions, scores and reason
  codes; no name, IBAN or free text.
- itgc-controls keeps identifiers, actors and states only and needs no encryption key.

### Running without P1

`tools/synthetic-generator` builds events with the generated DTOs of `contracts`, validates each against its schema,
keys and fills the envelope as P1 does (handover, "Running P4 without P1"), and is deterministic for a given seed. It
embeds labelled suspicious patterns among normal traffic and writes the labels to a separate file; labels never go
into an event, because the schemas refuse unknown properties. It writes to Kafka or to files.

Without P1, P4 runs in a compose project of its own, `corebank-p4`: Kafka, PostgreSQL, the two P4 services and the
generator, but no P1 service, and no Keycloak, gateway or panel either (amendment of 2026-12-31). The generator's Kafka user exists only in that
project, so it can never publish a transfer into a running P1 stack or into its audit trail. Controls whose source
is not there report that it is unavailable; that is never a pass.

### Topics and contracts

New events follow ADR-0001: versioned topics named `banking.aml.<event>.v<N>` and `banking.itgc.<event>.v<N>`,
schemas in `contracts`, listed in `EventCatalog`, the usual envelope, decisions by people with their user id as the
actor and scheduled work as `system:<job>` (ADR-0008). Alert events are keyed by the account id; control run and
evidence pack events by the control id. Each new topic is added to the handover note.

### P1 is not changed

No P1 producer changes. P1 receives configuration only: the new Kafka users and ACLs, the two databases in
`SERVICE_DATABASES`, the gateway routes `/api/v1/aml/**` and `/api/v1/itgc/**`, the realm's new roles and clients, and
audit-service's read access to the new topics.

## Options considered

| Option | For | Against |
| --- | --- | --- |
| **Two services, detection in Streams, persistence in a plain consumer (chosen)** | Controls independent of what they test; least privilege; deterministic topology tests; ADR-0010 kept as it is | Two more services to run and secure |
| One service with an AML and an ITGC package | Fewer moving parts | The controls would live inside one of the systems they test, and the Keycloak and GitHub rights would sit next to personal data |
| ITGC as a command-line tool run by CI | No running service | No panel, no scheduled runs, no access review campaign; the controls would test the repository rather than the running system |
| Everything in Streams, including writes to PostgreSQL | One processing model | Database writes are side effects outside Streams' transactions, so a retry could write twice |
| No Streams: a plain consumer with windows in PostgreSQL | One consumer model | Every window becomes queries and locks on a table; the guide asks for Kafka Streams |
| The generator in the working stack under a profile | One compose file | Synthetic transfers would enter the real audit trail and P1's consumers |

## Consequences

- Two more services, databases, Kafka users and Keycloak clients; one more e2e job may be needed if the end-to-end
  run nears its 20-minute limit.
- Streams keeps local state (RocksDB) and changelog topics; a lost local state is rebuilt from the changelogs, and a
  lost changelog from the source topics only as far as their seven days reach.
- The rules can be measured without Docker and without P1, on labelled synthetic data.
- Monitoring is detective: it reads posted events, so it can raise an alert but never stop a transfer.

## Amendment: the detection skeleton (2026-12-17)

aml-monitor's first step is the front of detection, with no rule yet: a Kafka Streams application
(`corebank.aml-monitor.detection`, exactly once) that reads the topics its rules will use, in event time, once per event
id, and dead-letters invalid events. It serves only its management port (8096) until it has an API, and has no database
until its first table (owner decision of 2026-12-17).

- **Rights come with the change that uses them** (owner decision of 2026-12-17). Kafka grants aml-monitor Read on
  `banking.accounts.opened.v1` and `banking.transfers.posted.v1` only, the group, internal topics and transactional ids
  under `corebank.aml-monitor.`, and Write on `banking.dlt.aml-monitor`; no Delete, since the topology has no
  repartition topic yet. The topics of P4's own events, and any further source topic, get their grants with the rule
  or event that needs them. `KafkaAccessControlE2EIT` pins what is refused.
- **Event time.** A timestamp extractor reads the envelope's `occurredAt`. A record without a readable one keeps
  Kafka's time instead of a negative one, which Kafka Streams would drop, and is dead-lettered by the envelope check.
- **Invalid events, without Kafka Streams' dead letter queue.** Kafka 4.2 has one (KIP-1034,
  `errors.dead.letter.queue.topic.name`), but its built-in handlers log the exception's message, which can quote the
  event, and add its stack trace to the record. The topology checks each envelope against the event catalog itself and
  sends what fails to `banking.dlt.aml-monitor` with the listeners' headers (`kafka_dlt-original-*`,
  `kafka_dlt-exception-*`), one ERROR line of event id, topic and error type, and the counter
  `corebank_consumer_dead_lettered_total`, so ADR-0010's reprocessing steps and the alarm apply unchanged. The line and
  the count come before the transaction commits: if it aborts, both come twice, while the topic holds the message once.
  Messages are read as bytes, so reading never fails; any other failure is the stream thread's and is retried
  (libs/consumers, ADR-0010).
- **Deduplication.** Seen event ids are kept in a window store for 8 days around each event's time, longer than the
  topics keep events; its changelog holds ids and times only. An event further than that from the latest one of its
  partition is no longer compared and passes; within the topics' retention that cannot happen with P1's relays.
- **Tracing.** Kafka Streams starts no span of its own, so detection does not continue the traces of the events it
  reads (ADR-0019); the persisting consumer that follows will.
- **Resources.** RocksDB keeps the state stores outside the heap, in `/tmp`, rebuilt from the changelog when the
  container is replaced; the Kubernetes manifest gives aml-monitor more memory and a larger `/tmp` than the other
  services.

## Amendment: the synthetic generator (2026-12-17)

`tools/synthetic-generator` is a Spring Boot command-line application that runs once and exits. Its synthetic bank is
plain Java (ArchUnit): customers open accounts and transfer to each other, and four patterns are hidden among them,
one per rule of the first week:

| Pattern | Rule | The pattern | Its near miss |
| --- | --- | --- | --- |
| Structuring | R01 | Four transfers at 90 to 99.9 per cent of the approval threshold within 20 hours | The same four, 30 hours apart |
| Pass-through | R02 | 90 to 100 per cent of a large incoming amount leaves within 6 hours | It leaves after 72 hours |
| Dormant account | R03 | A large transfer after 180 days or more without any | After 30 days or less |
| New account | R04 | A large transfer within 3 days of opening | After 20 days |

(The near misses of R01 and R02 changed with the known blind spots, and normal traffic gained a warm-up: see the
amendment of 2026-12-18 on blind spots.)

The values are settings (`corebank.generator.traffic`), not code, and are independent of the rules' own parameters,
which arrive with the rules; a pattern of a later rule (sanctions, cycles) arrives with that rule. Each pattern's
subject carries one pattern only, and the dormant and new accounts take no part in normal traffic, so nothing breaks
their quiet.

- **Labels** go to `labels.jsonl`, by ids only: pattern, rule, expectation (suspicious, near miss or, since the
  blind spots, expected miss), subject account,
  event ids, first and last time. Near misses keep the evaluation from rewarding a rule that alerts on everything.
- **Repeatable.** One seed drives every choice, names included; each part of a run draws from its own split of it, so
  a change to one pattern leaves the others' events as they were. Nothing reads the clock or an unseeded source of
  chance (ArchUnit), and the same settings write the same files byte for byte.
- **Like P1's relays.** Events are built with the generated DTOs and checked against their schemas, keyed by the
  account, with the relay's headers. Each account's events are published in the order they occurred, the topics up to
  five minutes out of order. Kafka's record time is the time of sending: the topics keep messages for seven days by
  it, while consumers read the event's time from `occurredAt`, which may lie months back.
- **Not simulated:** balances, since no rule reads them, and every event type other than `AccountOpened` and
  `TransferPosted`, since no rule reads one yet.
- **Where it publishes.** A file run needs nothing. Kafka gets the generator's events only through a user of its own,
  which only the standalone P4 project creates (next step), so a run can never reach P1's stack.

## Amendment: the standalone P4 project (2026-12-17)

`docker-compose.p4.yml` (project `corebank-p4`) holds only what P4 uses so far: the development certificates, Kafka
and its set-up, aml-monitor, and the synthetic generator, started on demand. PostgreSQL, Keycloak, the gateway and the
panel join it with the change that first needs them (the alert table, the API), as Kafka rights do (owner decision of
2026-12-17). `scripts/p4-standalone.sh` starts it, publishes one run and waits until aml-monitor's consumer group has
no lag left and its dead-letter topic is empty; CI runs it as the job "P4 standalone smoke test".

- **The generator's user exists only there.** `infra/kafka/init-kafka.sh` creates P1's users and aml-monitor's unless
  `KAFKA_USERS` lists others. The P4 project lists aml-monitor and the generator, and `acls.sh` grants the generator
  Write on the topics it fills only when it is among the users. P1's stack never has the user (`KafkaSecurityE2EIT`),
  so synthetic transfers cannot reach P1's consumers or its audit trail.
- **Images of its own.** The project tags its images `corebank-p4/*`. Building one under a P1 tag would label it
  with this project, and P1's next `up` would recreate its broker with an empty log.
- **Nothing on the host.** Its network is internal and no port is published, so it runs beside P1's stack without a
  clash. The labels of the last run stay in the volume `p4-labels`.
- **Synthetic time lies in the past.** aml-monitor keeps an event's time (`occurredAt`) on the records it writes to
  its internal topics. Kafka 4 refuses a record more than an hour ahead of the broker's clock, and the refused write
  stops detection until the event is gone. So the generator's default period ends before the day it was set (it
  reads no clock to check). P1's services stamp `occurredAt` from their own clocks; a clock more than an hour ahead
  would stop detection the same way. That is an open limit. `CorebankConsumerNotConsuming` may miss it, because each
  replaced thread runs briefly before it fails again; `CorebankAmlDetectionBehind` reports it (amendment of
  2026-12-28).

## Amendment: rule versions (2026-12-18)

aml-monitor gets its database (`corebank_aml`, JDBC and Flyway, no JPA) and the rules their parameters. Detection
itself comes next.

- **Parameters in the repository.** `services/aml-monitor/src/main/resources/aml-rules.yml` holds one version of each
  rule: its weight in the risk score and its typed parameters (R01 threshold, band, window and count; R02 window,
  outgoing share and smallest incoming amount; R03 quiet period and amount; R04 period after opening and amount).
  Each rule has its own value object in the domain. A missing or invalid value stops the start.
- **A version's parameters are fixed.** A version's canonical text names the rule, the version, the weight and every
  parameter, one `name=value` per line; `rules.lock` keeps its SHA-256, one line per version, and lines are only
  added. `RulesLockTest` fails the build when a locked version's parameters change or a new version has no line, and
  names the line to add. A changed threshold is therefore a new version, reviewed in a pull request.
- **The start registers them.** The versions in force are written to `rule_version` (append-only: triggers refuse
  UPDATE, DELETE and TRUNCATE) before any event is read. A version that differs from `rules.lock`, or from the
  parameters it was registered with, stops the start; so does an environment variable that overrides a parameter.
  Alerts will name a row of this table, so a version means the same parameters for every alert.
- **Split from the plan's step.** The alert contract, its topic and ACLs, the audit chain's access and the alert
  store follow in a pull request of their own. The `TransactionRule` interface arrives with the first rule that
  implements it.

## Amendment: the alert contract and the alert store (2026-12-18)

The second half of the plan's step 6.

- **`AmlAlertRaised` v1** on `banking.aml.alerts.v1`, keyed by the account. It carries the alert id, the rule's id,
  version and parameter digest, and the account. It also carries the triggering event ids and the transfer ids
  among them, each in event-time order and each once. The facts are the window, the transfer count, the total and
  the threshold amount, and the score (the rule version's weight). The actor is `system:aml-detection`, and
  `occurredAt` is the event time of the match. No name, IBAN or free text: the schema refuses any other field.
  The alert id is derived from the rule version, the account and the window, so the same match raised twice is one
  alert. The arrays hold no duplicates; the domain refuses them, because the schema generator turns `uniqueItems`
  into a Jackson 2 annotation this build does not have.
- **The alert store** is a plain Spring Kafka consumer in aml-monitor (group `corebank.aml-monitor.alert-store`,
  `libs/consumers`), under ADR-0010. `processed_events` and the alert are written in one transaction. An invalid
  event, including an alert whose parameter digest is not its rule version's, goes to `banking.dlt.aml-monitor` with
  one ERROR line. An alert of a rule version not registered yet is retried, because an instance with that version
  may still be starting. The tables `aml_alert`, `aml_alert_trigger` and `aml_alert_transfer` are append-only, and an
  alert row references its `rule_version` row.
- **Access.** aml-monitor reads the alert topic; it gets Write with the detection that raises alerts (step 7).
  audit-service reads `banking.aml.`, so alerts enter the hash chain. `KafkaAccessControlE2EIT` pins the refusals.

## Amendment: rules R01-R04 (2026-12-18)

The plan's step 7: the first four rules, and with them the `TransactionRule` interface (moved here from step 6, see
the amendment on rule versions).

- **Shape.** A rule is a `TransactionRule` in the domain, with its `RuleDefinition` (version, weight, parameters,
  digest). `TransactionRules` turns each rule version in force into its rule, through a switch over the sealed
  parameter types, so a parameter type without a rule does not compile. A rule sees one account at a time: what is
  known about it (`AccountHistory`) and the latest activity. A match carries the triggering activities, the window,
  the transfers it counted and the threshold. The `Detector` runs every rule and turns each match into an `Alert`,
  whose score is the rule version's weight and which is detected when its window ends.
- **Topology.** After the envelope check and deduplication, an `AccountOpened` becomes the account's opening, and a
  `TransferPosted` becomes two movements, out of its source and into its target. These are repartitioned by account
  (`<application id>-account-activity-repartition`), so one task sees everything about an account, then evaluated
  against the account's history in the store `account-histories`. Both hold ids, amounts, directions and times only.
  Alerts go to `banking.aml.alerts.v1`, keyed by the account, in the same exactly-once transaction as the history.
  aml-monitor gets Write on that topic with this change.
  *Corrected on 2026-12-23:* this change should also have granted Delete on `corebank.aml-monitor.`, which the skeleton
  had left out until there was a repartition topic. Kafka Streams creates that topic with unlimited retention and
  deletes the records it has consumed every 30 seconds; Kafka refused each deletion, so the topic only grew. `acls.sh`
  now grants it, on that prefix only, as the table above says. The next `kafka-init` run applies it and Streams then
  deletes the backlog itself.
- **Each transfer counts once per rule.** After an alert, a rule looks only at activities later than the alert's
  window. A fourth structuring transfer therefore does not raise a second alert with the first three; three new ones
  do. The alert id is derived from the rule version, the account and the window (a version-8 UUID from SHA-256), and
  the event id from the alert id. A replayed match is therefore the same event and the same alert row. An alert starts
  its own correlation, named by its alert id. Its actor is `system:aml-detection`.
- **The rules, as configured in `aml-rules.yml` v1:**
  - **R01, structuring:** at least 3 transfers out within 24 hours, each from 90% (inclusive) to 100% (exclusive) of
    50,000.00. The window is the 24 hours that end with the transfer completing the count.
  - **R02, pass-through:** an incoming transfer of at least 25,000.00, followed within 24 hours by transfers out of
    at least 90% of it. The threshold is that share; the total is what left.
  - **R03, dormant account:** a transfer out of at least 35,000.00 when the account's latest known activity is at
    least 90 days earlier. That activity can be its opening or a transfer either way. An account with no known
    earlier activity is not called dormant.
  - **R04, new account:** a transfer out of at least 35,000.00 within 7 days of the account's opening. The opening is
    among the triggering events.

  R01, R03 and R04 look at money leaving the account. In the typologies behind them the risk is the funds leaving the
  bank's control: structuring splits a sum so that it can be moved on below the approval threshold, and a dormant or
  newly opened account used as a mule matters when it passes money on. Money that arrives and soon leaves is R02's
  case, whatever the account's age or quiet. Money that arrives in a new or quiet account and stays there is not
  covered by any rule: a known blind spot, measured in `docs/aml-evaluation.md`. Every rule compares amounts only in
  its threshold's currency. (Rewritten on 2026-12-18. The first version also argued that the generator's normal
  traffic sends large transfers to new accounts. Synthetic data is no reason for a rule's scope, and tuning a rule to
  it is model risk.)
- **Open limits.**
  - Events of different partitions can be processed out of event-time order. R02 still matches when the incoming
    transfer is seen after the outgoing ones. R04 did not compare a transfer seen before its account's opening; it
    does since the amendment on late openings.
  - R03 knows an account's quiet period only if aml-monitor saw its earlier activity. The history keeps the time of
    the latest transfer after the transfer itself is forgotten, and that time is kept for as long as the state store
    is. A fresh state store, for example after its changelog is deleted, knows nothing older than the topics keep
    (7 days).
  - The history store keeps one small record per account and is never cleaned up. That is enough for this system's
    volumes.


## Amendment: labelled evaluation (2026-12-18)

The plan's step 8: precision and recall of every rule, measured on the generator's labelled traffic. Method, results
and limits are in [docs/aml-evaluation.md](../aml-evaluation.md).

- **Where it runs.** `LabelledEvaluationTest` in aml-monitor, a unit test, so every `./mvnw verify` and CI build runs
  it. No broker and no Docker are involved: the generator's own code (a test dependency on its plain jar; the runnable
  jar now has the classifier `exec`) produces a run from its own settings (`synthetic-traffic.yml`) with another seed.
  The events go through the service's whole detection topology on `TopologyTestDriver`, with the rule versions in
  force. Its stores are in memory there (`DetectionStores.IN_MEMORY`); the service keeps RocksDB
  (`DetectionStores.PERSISTENT`). Both keep a changelog, so only the local copy differs.
- **Lower bounds.** On each of five seeds of its own, never the generator's default seed, every rule reaches a recall
  of at least 0.90 and a precision of at least 0.80, or the build fails. The test also checks that the document's
  tables are this run's, so a change to a rule, its parameters or the traffic updates them in the same pull request.
- **Counting.** An alert is right when it is on a suspicious pattern's account, belongs to that pattern's rule and
  shares a triggering event with the pattern. Every other alert is a false positive, including alerts that match their
  rule's definition on accounts that met two patterns. (Changed on 2026-12-21: an alert triggered only by labelled
  patterns' events is a pattern overlap, neither right nor wrong; see the amendment on rule R06.)

## Amendment: known blind spots (2026-12-18)

The rules are measured on what they miss by design as well as on what they find, so that a gap is reported rather
than discovered.

- **Blind spots.** The generator labels a third kind of pattern, `EXPECTED_MISS`: suspicious behaviour that gets past
  a rule by design. Each instance has a subject account of its own:

  | Blind spot | Gets past | How |
  | --- | --- | --- |
  | Structuring over a longer window | R01 | Four transfers in the band, 30 hours apart |
  | Structuring across accounts | R01 | Four transfers in the band within 20 hours, taken in turn by three accounts of one customer, opened 30 days earlier |
  | Structuring below the band | R01 | Four transfers at 80 to 89 per cent of the approval threshold within 20 hours |
  | Slow pass-through | R02 | 90 to 100 per cent of a large incoming amount leaves after 48 to 72 hours |
  | Large into a dormant account | R03 | A large transfer into an account quiet for 180 days or more, which stays |
  | Large into a new account | R04 | A large transfer into an account within 3 days of opening, which stays |

- **New near misses.** Two near misses were themselves ways around their rule: structuring spread over 30 hours and a
  pass-through after 72 hours are now blind spots. The near misses that replace them are innocent: two transfers in
  the band within 20 hours (one fewer than R01 needs), and a pass-through of only 20 to 45 per cent within 6 hours.
- **Not in the lower bounds.** Blind spots are reported in their own table, not held to a bound. An alert on a blind
  spot counts neither as a true nor as a false positive of its rule: the activity is suspicious, but it is not the
  rule's pattern.
- **Warm-up.** Normal traffic now starts 30 days before the period, among the customers whose accounts were already
  open. Before that, an account's first large payment in the period looked dormant, because the data held no earlier
  transfer, and R03 alerted on payers of other patterns. Thirty days follows from the customers' daily activity, not
  from R03's 90. The warm-up only creates history: alerts raised during it count like any other, and their number is
  reported (none so far).

## Amendment: late account openings (2026-12-18)

An account's `AccountOpened` comes from account-service's outbox and its transfers from transfer-service's. The two
relays publish on their own, to different topics, so a transfer of a new account can reach detection before the
opening (handover, "The event envelope"). R04 then saw a transfer of an account with no opening and raised nothing,
and nothing looked at that transfer again when the opening arrived. The end-to-end test of R04 failed now and then for
that reason, and in production it would have been a missed alert.

- **Decision.** When an opening arrives for an account whose history holds transfers at or after the opening's time,
  the rules that need the opening (`TransactionRule.needsOpening()`, R04 only) evaluate those transfers again, in
  event time, each against the history as it stood before it, with the opening now known. The rule's mark of its
  latest alert still applies, so a transfer that already counted towards an alert does not raise a second one, and
  the alert id comes from the same rule version, account and window: a late alert is the alert an opening in time
  would have raised. The alerts go out in the same exactly-once transaction as the history. Other rules are not
  touched and nothing waits.
- **Options considered.** Holding a transfer of an unknown account until its opening arrives, or until a grace period
  ends, delays every rule for every account whose opening is older than the topics keep, and needs a timer per
  account. Kafka Streams' `max.task.idle.ms` orders records only between partitions of one task and only while both
  have data; it narrows the race but does not close it. Both were rejected.
- **Metrics.** `aml_late_opening_reevaluations_total` counts openings that arrived after transfers of their account,
  and `aml_late_opening_alerts_total{rule}` the alerts only the evaluation that followed raised. Every series exists
  from the start, at zero, so a rate is defined. A log line per late opening names the account and the counts, ids
  only. Together they show how often the race happens in production and how many alerts it would have cost.
- **Tests.** A topology test delivers the transfer before the opening and expects exactly one R04 alert, identical to
  the in-time alert, with the opening among its triggering events. The labelled evaluation runs every seed a second
  time with each opening delivered right after the account's first transfer, the worst case for every account, and
  requires exactly the same alerts (`docs/aml-evaluation.md`, "Late openings").
- **Known limits.**
  - Only transfers still in the history are evaluated again: the history remembers transfers for as long as the
    longest rule window (72 hours, R06's) before the account's latest one. An opening later than that, in event
    time, finds the older transfers forgotten, and their R04 alert is missed. The relays publish within seconds; a lag of a day
    means an outage, which the outbox backlog alarms report.
  - R03 is not evaluated again. Its question is whether the account was quiet for 90 days before a transfer, and an
    opening cannot arrive 90 days late in a system whose topics keep 7. Evaluating R03 against a history whose older
    transfers are forgotten could also call an active account dormant.
  - Other events that arrive out of event-time order are still evaluated in the order they arrive: a transfer seen
    after a later transfer of the same account is compared against a history that already holds the later one. R02
    tolerates this (see the open limits of the amendment on rules R01-R04); for R01 the window is measured from the
    transfer that completes the count as it arrives. The synthetic traffic keeps each account's events in order apart
    from the late openings.

## Amendment: rule R06 and pattern overlaps (2026-12-21)

The plan's step 13: round trips, and a change to how the evaluation counts alerts between two patterns.

- **R06, round trip** (`aml-rules.yml` v1): a transfer out of at least 25,000.00 to an account, followed within 72
  hours by transfers back from that same account, in the same currency, of at least 80% of it. The transfers back
  are counted; the threshold is that share. The transfer that completes the share must be the latest activity, so a
  round trip raises its alert when it closes, and each transfer counts towards one alert, as for every rule.
- **Counterparties in the history.** A movement now records the account on its other side, so the history can tell
  where money came back from. It is an account id, like everything else in the store. A movement stored before this
  change has none and can take part in no round trip; such movements leave the history within its window.
- **The window comes from the typology; the party hold follows from it.** Money sent out and brought back within one
  to three days is the pattern, so the window is 72 hours. It is the longest rule window, so the history keeps 72
  hours of an account's transfers, and the party hold grows from 48 to 96 hours, which ADR-0030 explains. A window is
  never shortened to fit the hold: a rule that needs a longer window brings a longer hold in the same change.
- **Blind spots.** Money that comes back through a third account (A to B, B to C, C to A), and money that comes back
  from the account it went to after more than 72 hours. The generator labels both, and the evaluation reports them.
- **Pattern overlaps.** With round trips in the traffic, R02 fell below its precision bound on two seeds (0.75):
  accounts on the other side of two patterns received one scheme's money and paid another scheme's transfer within a
  day. From this change, an alert whose triggering events all belong to labelled patterns (any rule's pattern, near
  miss or blind spot), and that hits no pattern or near miss of its own rule, counts neither as a true nor as a false
  positive. The reason is the one given for blind spots: the activity is suspicious, and real mule accounts serve more
  than one scheme at once, but it is not the rule's labelled pattern. One triggering event of normal traffic, or one
  no label names, keeps an alert a false positive. The bound stays at 0.80. `docs/aml-evaluation.md` reports the
  overlaps per rule and the precision under the earlier definition beside the new one, never held to the bound, and
  says that the definition changed after the bound broke.
- **Options rejected.** Keeping the accounts of one pattern out of every other pattern in the generator would remove
  realistic network behaviour from the data. Making R02 stricter because of the measurement would fit the rule to the
  generator, which is model risk.

## Amendment: rule R05 is judged per name match (2026-12-22)

Sanctions screening joins the rules in force and the labelled evaluation (ADR-0031, amendment of the same day). It is
not a `TransactionRule`: it judges one name of one event and keeps no state. In the evaluation its precision is taken
over distinct pairs of account and listed entry, because that is what an analyst decides, and the bounds stay as they
are. The number of alerts is reported beside the number of pairs. The other rules' definition is unchanged.

## Amendment: customer risk score (2026-12-21)

The plan's step 14 and decision K20: a customer's risk score from the rules' weights, with a stored breakdown.

- **Model.** Every alert on any of a customer's accounts (since model version 2 a sanctions match once, see the last
  amendments) adds its rule version's weight, halved every half-life since
  the alert's window ended: weight × 2^(−age ÷ half-life), six decimal places for the decay, computed with
  `StrictMath` so that a score can be recomputed to the same digits. An alert whose window ends after the time asked
  about counts in full. The model has a version and a half-life in `aml-rules.yml` (`corebank.aml.risk-score.model`,
  v1: 90 days, a proposal for the compliance function to confirm), registered at start-up in the append-only
  `risk_score_model`; a version configured with another half-life stops the start, as a changed rule version does.
  `RiskScoreModelSettingsTest` pins v1, so a changed half-life changes the test with it.
- **The customer.** Alerts name accounts. A plain consumer of its own group (`corebank.aml-monitor.account-customers`,
  ADR-0010) reads `AccountOpened` and records each account's customer in the append-only `aml_account`: account id,
  customer id and opening time only. The event also carries the holder's name and the IBAN, which the reader never
  touches. Detection's state stays without customers. The topic and the group prefix were already granted.
- **Calculation and breakdown.** A score decays, so it is calculated again by a job (`aml-risk-score`, ShedLock,
  hourly, stale after 3 hours) for every customer with alerts, all as of the run's start, each customer in a
  transaction of its own. `customer_risk_score` keeps each customer's latest score, its model version and time, and
  `customer_risk_contribution` its breakdown: per alert, the rule version, weight, detection time, decay and
  contribution, largest first. The breakdown is replaced with the score; the alerts it is computed from are kept for
  good, so any earlier score can be recomputed.
- **Late openings.** An alert on an account whose opening aml-monitor has not seen counts towards no score until the
  opening arrives, and from the next run on. `aml_alerts_without_customer`, read from the database at every scrape,
  shows such alerts: briefly above zero in the race between the two relays, lasting when openings are missing.
- **Not in this step.** The score is not published as an event and has no API yet: the API comes with the AML roles
  and the gateway route, the panel shows score and breakdown later (plan steps 15 and 17). Cases do not change a
  score; a closed false positive still counts, decaying, until a later decision says otherwise.
- **Known limits.** Every customer with an alert is scored on every run, which grows with the number of alerted
  customers; enough for this system, and a run could skip customers whose score has decayed below a floor if it is
  not. The weights are the rules' own (ADR-0028, rule versions) and were not calibrated against outcomes, which P4
  does not have.

## Amendment: AML roles and the AML API's route (2026-12-21)

The plan's step 15: who may use transaction monitoring, and how a request reaches it.

- **Roles.** Two realm roles, held by people only: `AML_ANALYST` reads alerts and risk scores, triages alerts and works
  cases; `AML_SUPERVISOR` approves what an analyst proposes, such as a case's closure or a whitelist entry. The
  realm gets the synthetic staff `amlanalyst1`, `amlanalyst2` and `amlsupervisor1`, one role each; two analysts so
  that the steps that need a second person can be shown. `RealmExportE2EIT` keeps the two roles apart from each
  other and each from `TRANSFER_CREATE`, `TRANSFER_APPROVE` and `TRANSFER_REVERSE` (who moves money never monitors
  it). Users that break these pairs on purpose stay out of the realm file (K13).
- **Their own password.** The AML staff log in with `COREBANK_AML_USER_PASSWORD`, not P1's demo password, so that
  whoever has the demo password for P1's walkthrough does not also open monitoring data. `scripts/update-env.sh`
  adds a random one to an older `.env`.
- **The route.** The gateway routes `/api/v1/aml/**` to aml-monitor under the standard limit (ADR-0015); aml-monitor's
  API listens on 8085, its management endpoints move to their own port, 8096 as before (ADR-0018). Compose, the kind
  overlay and the network policies let only the gateway reach 8085.
- **The token check.** aml-monitor checks every token with libs/security (issuer, signature, audience `aml-monitor`,
  a user subject through `UserTokenConverter`) and its own rules: the AML roles for the AML API, everything else
  denied. The roles are checked in aml-monitor itself; the gateway checks only that a token is valid. The command-line client's tokens name
  aml-monitor; the panel's will when the panel gets its AML screens (step 17), which also add the AML roles to its
  login. aml-monitor has no service account and calls no service with a token.
- **The first endpoint.** `GET /api/v1/aml/customers/{customerId}/risk-score` answers the customer's latest risk
  score with its breakdown (K20), ids, rule versions and numbers only, or 404 `RISK_SCORE_NOT_FOUND`. Each read is
  logged with the reader's and the customer's ids. Alerts and cases come with their own API in step 16.

## Amendment: the whitelist's topics (2026-12-23)

ADR-0031 describes the sanctions whitelist. What it changes here:

- **Three more topics.** `banking.aml.whitelist.v1` is compacted and keyed by account and list entry, the first topic
  that is not keyed by an account or customer alone. `banking.aml.suppressions.v1` is keyed by the account and
  `banking.aml.whitelist-note-revealed.v1` as the whitelist is.
- **aml-monitor publishes through `libs/outbox` too.** Detection still publishes its alerts and suppressions itself, in
  Kafka Streams' own transaction; what staff decide goes through the outbox (ADR-0007).
- **Rights by topic, not by prefix.** The table above gives aml-monitor Read and Write on `banking.aml.`; `acls.sh`
  grants Read and Write on the alert and whitelist topics, and only Write on the other two.
- **A second repartition topic,** `corebank.aml-monitor.detection-sanctions-matches-repartition`, and a table of the
  whitelist in Streams' state. Both hold ids, codes and times, no name.

## Amendment: a sanctions match counts once in the risk score (2026-12-23)

Every payment to a matched party is an R05 alert of its own (ADR-0031), so before the whitelist covered it, one false
match repeated twenty times added twenty weights to a customer's score. The owner's decision:

- **Once per match.** The alerts on one account and one list entry (R05's grouping key) add the weight once. Another
  account, another entry, and every other rule's alerts count as before. It is the unit in which R05's precision is
  measured (`docs/aml-evaluation.md`) and in which an analyst decides.
- **Decay from the latest repeat.** The match counts with its latest alert: that alert's time, rule version and
  weight. A match that keeps recurring stays fresh; one that stopped fades from its last occurrence.
- **The breakdown names that latest alert** and not the repeats, which are found by the grouping key in
  `aml_alert_sanctions_match`.
- **Model version 2**, with version 1's half-life of 90 days: which alerts count is part of the model, so a stored
  score says by which rule it was made. The service calculates with the version in force only; the hourly run replaces
  every score made with version 1.

A whitelisted match raises no further alerts, so its last one fades. Tests: `RiskScoreTest`, `RiskScoreIT`.

## Amendment: every matched entry scores (2026-12-23)

R05 now raises an alert for every listed entry a name matches, not for the best one only (ADR-0031). The score's
formula is the same, each match once by its latest alert, but the same traffic can score higher: a party on two lists
has two matches. Scores from before and after are therefore not comparable, and the model becomes **version 3**, with
the half-life still at 90 days. The hourly run replaces every score made with version 2.

## Amendment: triage and cases (2026-12-23)

ADR-0032 describes how alerts are dismissed or worked as cases, and gives aml-monitor two more topics to write,
`banking.aml.alert-triage.v1` and `banking.aml.cases.v1`, both keyed by the account.

## Amendment: Kafka stopped under detection (2026-12-24)

CI's "Compose upgrade test" once found no alert at all after an update. Detection never reached `RUNNING`: it was
restoring one partition of a changelog and waited there, at the same position, until the run ended.

**Cause.** Detection writes in transactions. A single broker that is told to stop gives up its partitions first, and a
commit it is finishing at that moment finds no leader for them. It then skips the commit markers ("likely deleted
already and hence can be skipped") and notes the transaction as complete. After the restart the partitions still have
it open, nobody will ever end it, and whoever reads only committed records waits for ever: a restore, and a restarted
service just the same. The broker had not been killed: it wrote "shut down completed" within half a second and found
its clean shutdown file on the next start. The same was seen outside Docker with Kafka 4.3.1 while producers committed
all the time: 3 of 6 orderly stops of the broker skipped markers, and none of 5 when the producers had stopped first.
It is a published fault of Kafka, KAFKA-20734 ("Offline
partition can cause loss of transaction markers", a blocker, since 4.3.0); this ADR first said that no report existed,
which was wrong. The fix is merged for 4.3.3, 4.4.1 and 4.5.0, none of them released on 2026-12-24. With only that fix
added to 4.3.1, none of 8 such stops skipped a marker, against 3 of 8 without it.

**Decision.** Detection stops before Kafka.

- `docker compose stop` and `down` do that by themselves, because aml-monitor depends on `kafka-init` and that on
  `kafka`. Not so `docker compose stop kafka`, `docker compose restart` (Kafka first) and a restart of Kafka's
  container alone.
- Kafka and aml-monitor get 60 seconds to stop (`stop_grace_period`, `terminationGracePeriodSeconds`) instead of 10 and
  30. This was not the cause, but a service killed after 10 seconds leaves its transactions to a time-out.
- Kafka's log outlives its container (ADR-0025), and so does a transaction left open. The update therefore stops the
  containers before it recreates them (ADR-0024). The test
  had stopped Kafka alone, "as after a stop of the whole stack", which it was not. It stops both now, in compose's
  order, fails if either was killed, and at the end asks Kafka for hanging transactions.
- An operator ends one with `kafka-transactions.sh` (`docs/inside-the-setup.md`, "A transaction that hangs"), and
  `CorebankConsumerNotConsuming` says so. A transaction is skipped as a whole, its offsets included, so aborting every
  partition of it makes detection read the same events again: nothing is lost or counted twice (tried with a copy of
  14407 records).

**Not automatic.** A script that aborts whatever hangs could end a transaction another service is still working on,
and would hide how often this happens. On Kubernetes `scripts/kind-up.sh` stops detection first (ADR-0027).
Three brokers with three replicas skipped no marker in 6 stops of one broker, and did in 2 of 3 stops of all three
together: replicas help as long as one is up.

## Amendment: detection's state outlives an update (2026-12-24)

Kafka's log is in a volume (ADR-0025), so detection's changelogs, up to 72 hours of windows, survive an update, and a
pattern that spans one raises its alert (`scripts/kafka-continuity.sh`). Two things follow:

- **A change to the topology must fit the state it finds.** Until now every update started from nothing. A renamed or
  restructured store or a changed serialisation needs a new name or a reset of the application
  (`kafka-streams-application-reset.sh`), which is a decision of that change.
- **What is left of KAFKA-20734.** Kafka stopping alone, by a crash or an eviction, can still leave a transaction open
  until this project runs Kafka 4.3.3. `CorebankConsumerNotConsuming` reports it, and an operator ends it.

## Amendment: itgc-controls reads named topics only (2026-12-24)

The table under "Kafka: users and access control lists" gave itgc-controls Read on the prefixes `banking.transfers.` and
`banking.aml.`, and Read on `banking.itgc.`. It has Read on six topics by name instead, and only Write on
`banking.itgc.` (ADR-0033). audit-service gets Read on `banking.itgc.` with the first topic under it.

## Amendment: an alarm when detection falls behind (2026-12-28)

Until now only a detection that does not consume at all raised an alarm. One that is too slow, or fails on the same
event again and again, did not for certain. `CorebankAmlDetectionBehind` (critical) fires when an event has been on
`banking.accounts.opened.v1` or `banking.transfers.posted.v1` for more than 10 minutes and detection has not finished
it.

- **What is measured.** The job `aml-detection-progress` asks Kafka every minute for the offset detection has committed
  in each partition and for the partition's end (`aml_detection_processed_offset`, `aml_detection_end_offset`). The rule
  compares what is committed now with where the partition ended 10 minutes ago. So time decides: one stuck event on a
  quiet day counts, and a burst that is worked off in time does not.
- **With detection's own rights.** The job uses a consumer that names detection's group, joins nothing and reads no
  message. Read on the group and on the topics is enough, so there is no new Kafka user, right or exporter.
- **If the measurement fails**, its series disappear instead of showing old numbers, and `CorebankJobFailing` and
  `CorebankJobStale` name the job.
- **Tried** with an event stamped three hours ahead of the broker's clock (`StuckDetectionIT`): each new thread reports
  that it is running and fails within half a second, and the event stays counted as waiting.

| Option | For | Against |
| --- | --- | --- |
| **Committed offset against the end 10 minutes ago (chosen)** | A time, whatever the traffic; also sees a stuck event | Needs 10 minutes of Prometheus history, so it is blind for the first 10 minutes after a gap |
| The consumers' own metric `records_lag` | Already exported | Follows what was read, not what was finished; a consumer that cannot connect has none; a number of events needs a threshold that fits the traffic |
| Reading the waiting event's timestamp | An age in seconds | Fetches messages with names and IBANs for a number |
| An exporter for all consumer groups | Every consumer at once | One more container with a Kafka user that sees every group |

Open limit: the alarm covers detection's own topics. The alert store has one of its own (next amendment); the other
consumers have none for lag. A consumer that Kafka refuses or that stopped is still `CorebankConsumerNotConsuming`'s.

## Amendment: the same alarm for the alert store (2026-12-29)

While detection runs, an alert that is raised but not stored reaches no analyst's queue, and everything looks healthy.
For AML that is the same as no detection. `CorebankAmlAlertStoreBehind` (critical) fires when an alert has been on
`banking.aml.alerts.v1` for more than 10 minutes and the alert store has not finished it, for example because the
database refuses it or its rule version is unknown to the instance. Every later alert of the partition waits behind it.

- **The same method.** The job `aml-alert-store-progress` measures `aml_alert_store_processed_offset` and
  `aml_alert_store_end_offset` every minute, with the store's own rights, and the rule compares them in the same way.
- **One difference: transaction markers.** Detection writes alerts exactly once, and Kafka puts a marker behind each
  transaction, which takes an offset. The store commits the offset after its last alert, so by offsets alone a finished
  partition stays one short of its end until the next alert, and the alarm would ring on every quiet day. Where
  something seems to wait, the job reads on from the committed offset to the first alert, or to the end if there is
  none. An alert carries ids only, so the reason against reading messages for detection does not apply here.
- **The value counts partitions**, not alerts: offsets would count the markers too.
- **An alert in the dead-letter topic does not wait**; `CorebankEventDeadLettered` reports it.
- **Tried** with an alert of a rule version that is not registered (`AlertStoreProgressIT`): it waits, with the one
  behind it, until the version is registered. A stored alert whose marker follows does not.

| Option | For | Against |
| --- | --- | --- |
| **Read on past the markers (chosen)** | Right after a restart and after an aborted transaction | A second short read a minute |
| Spring Kafka's `fixTxOffsets` | One setting | Corrects only what the running consumer committed itself; after a restart the marker stays, and with it a false alarm |
| Compare the topic with the table `aml_alert` | Counts alerts, not offsets | Reads a week of alerts each time; an alert deleted after 8 years or dead-lettered needs exceptions |

## Amendment: itgc-controls in the standalone P4 project (2026-12-31)

`corebank-p4` runs itgc-controls as well, with a database, a role and a Kafka user of its own. `scripts/p4-standalone.sh`
waits until it has read every synthetic transfer, lets every control run once more and checks each of the nine by name:

| Control | Says | Why |
| --- | --- | --- |
| ITGC-APP-01 | `EFFECTIVE`, over the synthetic transfers | The generator names a checker, never the maker, for each transfer above the threshold |
| ITGC-APP-02, ITGC-DAT-01 | `SOURCE_UNAVAILABLE`, `NOTHING_TO_TEST` | The topics are there and empty: nobody can log in, so nobody decides on a case and nothing falls due |
| ITGC-SOD-01, ITGC-AR-01, ITGC-AR-02 | `SOURCE_UNAVAILABLE`, `NO_TOKEN` | No Keycloak |
| ITGC-OPS-01, ITGC-OPS-02 | `SOURCE_UNAVAILABLE`, `NO_TOKEN` | No gateway, transfer-service, account-service or audit-service, and no token to ask them with |
| ITGC-CM-01 | `SOURCE_UNAVAILABLE`, `NO_TOKEN` | No GitHub token, and the network has no way out |

This is what the project is for: a control that loses its source must say so, and one with nothing to test must not pass
(ADR-0033). In P1's stack every source is there, so nothing showed it for all nine together.

- **Keycloak, the gateway and the panel stay out.** The decision above listed them. They run in P1's stack, where the
  compose smoke test, the end-to-end tests and the browser tests use them with both P4 services. Here they would show the
  same once more, and cost memory and minutes in every run. With Keycloak but without P1's services, only three more
  controls would have a source: the realm, which the end-to-end tests already judge with violations added on purpose.
  The price: the P4 services' APIs cannot be called here, and what the controls said is read from the script or the
  database.
- **An audit period of its own**, set in `docker-compose.p4.yml`: from 2026-08-02, when the everyday synthetic transfers
  begin. P1's period begins on 2026-12-09 (ADR-0033), after the synthetic traffic has ended, so ITGC-APP-01 would have
  nothing to test. The 72 older transfers, of accounts that then fall silent, are reported as from before the period. The
  period is registered in this project's own database and changes nothing in P1's stack.
- **Its secrets.** No Keycloak address, client secret or GitHub token is passed on, also if `.env` has them.
