# ADR-0010: Event consumers deduplicate on the event id, retry without skipping, and dead-letter only invalid events

- **Status:** Accepted
- **Date:** 2026-12-04

## Context

audit-service is the first consumer of the versioned topics. notification-service follows, and the transaction
monitoring component (P4, `aml-monitor`) will read the same topics later. The relays publish at least once and in
order per partition key (ADR-0007), so a consumer must expect the same event twice and must keep one account's events
in order. Topics keep events for 7 days.

Every consumer has to answer the same questions: which consumer group, how a second delivery is recognised, what
happens when an event cannot be processed now, and what happens when it can never be processed. This ADR fixes the
answers for all consumers; the audit-service parts are marked.

## Decision

**Consumer groups** are named `corebank.<service>.<purpose>`: `corebank.audit-service.audit-trail`,
`corebank.notification-service.transfer-notifications`, and `corebank.aml-monitor.*` reserved for P4. Each group reads
independently and starts from the oldest event still in the topic (`auto-offset-reset: earliest`), so a new consumer
or a restored database receives everything the topics still keep. The group id is set in
`spring.kafka.consumer.group-id`. audit-service listens to every topic of `EventCatalog`, so an event added to the
catalog is audited without a code change.

**Deduplication on `eventId`.** Each consumer keeps `processed_events(event_id PRIMARY KEY, processed_at)` in its own
database and inserts the event id with `ON CONFLICT DO NOTHING` in the same transaction as its effect. If nothing was
inserted, the event was handled before and the delivery is skipped. A concurrent second delivery waits on the first
one's uncommitted row and then inserts nothing, so exactly one of them takes effect. The offset is committed only
after the transaction.

**The envelope is checked against the topic.** The event type and schema version in the message must be the ones
`EventCatalog` names for the topic it came from, and every envelope field must be present and well formed. A message
that fails is invalid: retrying cannot change it. audit-service does not validate the payload, because the audit
trail keeps what was published, not what should have been. notification-service also refuses a payload that lacks
a field it needs (account ids, IBANs, amount, failure code) or has one in the wrong form.

**Two kinds of failure:**

| Failure | Handling |
| --- | --- |
| Invalid event (`InvalidAuditEventException`, and Spring Kafka's own fatal errors such as a deserialization failure) | Sent to the service's dead-letter topic at once, one ERROR log line |
| Anything else, typically the database being away | Retried with a growing wait (1, 2, 4, 8, 16 s, then every 30 s) and no limit; one WARN log line per attempt |

Retrying without a limit keeps the partition waiting while the database is away. That is deliberate: the alternative
is to skip the event, and an audit trail with a silent hole is worse than one that is late. A waiting partition shows
up as consumer lag and catches up, in order, once the cause is gone. The longest wait (30 s) stays well below
`max.poll.interval.ms` (5 min), so the broker does not take the partitions away while the consumer waits. Spring
Kafka's error handler retries silently, so a retry listener logs each failed attempt; without it a database outage
would stall the consumer without a trace.

**Dead-letter topics** are named `banking.dlt.<service>` (`banking.dlt.audit-service`,
`banking.dlt.notification-service`). They are not versioned: one topic holds failed messages of every source topic,
with Spring Kafka's headers naming the original topic, partition and offset (`kafka_dlt-original-*`) and the exception
(`kafka_dlt-exception-*`). The message keeps its key, value and headers, including `eventId`. Kafka picks the
partition from the key. They keep messages for 14 days, longer than the event topics, so there is time to fix the
cause (see the amendment below; first 30 days). A message counts as handled only once the dead-letter topic acknowledged it
(`acks=all`, idempotent producer); if the dead-letter topic cannot be reached, the event stays in place and is tried
again.

**One ERROR log line per dead-lettered event,** written after the dead-letter topic acknowledged it:

```
Event sent to the dead-letter topic; it is missing from the audit trail until reprocessed:
eventId=<uuid> topic=<source topic> errorType=<type>
```

notification-service's line says "its holders are not notified until it is reprocessed" instead; the fields are the
same. `errorType` is the violation for invalid events (for example `InvalidAuditEventException/EVENT_TYPE_MISMATCH`) and
the class of the innermost cause otherwise. Nothing else is logged. The event id comes from the message header and is
logged only if it is a UUID, so a malformed header cannot carry message content into the log.

**No message content in any log.** Messages hold IBANs and names. Spring Boot's producer listener, which logs the
contents of a failed send, is replaced by one without contents (as in the relays, ADR-0007). Spring Kafka formats
consumer records in its own log lines as `topic-partition@offset`. Parse errors keep their cause's type and stack
trace but not its message, because parsers quote the text they failed on. PostgreSQL's row details are switched off
in error messages (`logServerErrorDetail=false`).

## The audit gap and how to close it (audit-service)

**A dead-lettered event is missing from the audit trail.** The hash chain stays valid, because it never contained the
event: `/audit/verify` (ADR-0011) cannot show this gap. The ERROR line above names the event; the counter
`corebank_consumer_dead_lettered_total` and the alarm `CorebankEventDeadLettered` report it (ADR-0018). The gap lasts
until the event is reprocessed.

**Reprocessing a dead-lettered message:**

1. **Find it.** The ERROR line names the event id and the source topic. Read the dead-letter topic with its headers
   and look for that `eventId`:

   ```bash
   docker compose exec kafka /opt/kafka/bin/kafka-console-consumer.sh --bootstrap-server kafka:29092 \
     --topic banking.dlt.audit-service --from-beginning \
     --formatter-property print.headers=true --formatter-property print.key=true
   ```

2. **Find the cause.** `errorType` and the `kafka_dlt-exception-fqcn` header say why. Either the consumer is wrong (a
   bug, or a new event version that `EventCatalog` in this service does not know yet), or the message itself is wrong
   (the producer published an event that does not match its topic).
3. **Fix the cause first.** If the consumer is wrong, deploy the fix. If the message is wrong, do not edit and
   republish it as if it were the original: the producing service publishes a corrected event with a new event id
   through its outbox, and the dead-lettered message stays as evidence until its retention ends.
4. **Republish unchanged** (consumer was wrong): send the message to its original topic (`kafka_dlt-original-topic`)
   with the same key, value and `eventId` header. With the console producer, each input line is
   `eventId:<id>`, a tab, the key, a tab and the value:

   ```bash
   docker compose exec -T kafka /opt/kafka/bin/kafka-console-producer.sh --bootstrap-server kafka:29092 \
     --topic <original topic> --reader-property parse.key=true --reader-property parse.headers=true
   ```

   audit-service records it with today's `recorded_at` and the original `occurredAt`. Other consumer groups receive it again too and skip it, because they deduplicate on the
   event id.
5. **Check:** the event id is in `audit_record`, and `GET /audit/verify` answers `VALID`.
6. **Record** who reprocessed which event ids, when and why, in the incident record. The alarm is `CorebankEventDeadLettered`
   (ADR-0018); a reprocessing command is still to come.

## Consequences

- No event is skipped silently: an event is either recorded, waiting (visible as lag and WARN lines) or in the
  dead-letter topic (visible as an ERROR line).
- A database outage stops the consumer; the events wait in Kafka for up to the topic retention (7 days). An outage
  longer than that loses events for this consumer.
- One invalid event does not block its partition; it goes to the dead-letter topic and the next event is processed.
- The dead-letter topic holds the same personal data as the source topics, and its exception headers may quote the
  message. Access to it must be restricted like access to the event topics (week 4: Kafka ACLs and encryption).
- Dead-lettered events are counted and alarmed (`CorebankEventDeadLettered`, ADR-0018). Failed attempts are WARN
  lines only, and consumer lag has no metric yet.

## Alternatives considered

- **A limited number of retries for every error, then the dead-letter topic.** A database outage longer than the
  retries would send valid events to the dead-letter topic: gaps for a temporary problem, and manual work to close
  them.
- **Spring Kafka's non-blocking retry topics (`@RetryableTopic`).** They move a failing event to a retry topic and go
  on with the next one, so one account's events would be recorded out of order.
- **Logging and skipping invalid events.** The event would be gone; the dead-letter topic keeps a copy that can be
  examined and reprocessed.

## Amendment: dead-letter topics keep 14 days and only their service writes them (2026-12-09)

The dead-letter topics kept messages for 30 days, configurable. A dead-lettered transfer event holds the holder's and
the beneficiary's names and IBANs unencrypted (ADR-0014), and KVKK's storage limitation asks to keep personal data no
longer than its purpose needs. The purpose here is to fix the cause and reprocess; 14 days covers that even when a long
public holiday (up to nine days with the bridge days) falls between the failure and the operator's return. The
retention is fixed at 14 days in docker-compose.yml, no longer a setting, and kafka-init applies it to an existing
topic as well. Since ADR-0025's access control lists, only the consuming service writes its dead-letter topic and
nobody but Kafka's admin reads one.

## Amendment: a consumer that Kafka refuses waits and retries, and never stops (2026-12-13)

Spring Kafka stops a listener container for good the first time Kafka refuses its credentials or its access (an
`AuthenticationException` or `AuthorizationException`), unless the container has a retry interval. The load test
(docs/performance.md) hit that: Kafka, recreated under running services, refused them until kafka-init had created
their users again, and audit-service and notification-service stopped consuming while their health stayed UP. That
broke this ADR's rule that everything but an invalid event is retried without limit.

**Every consumer now waits 10 seconds after a refusal and polls again** (`corebank.consumers.auth-retry-interval`,
shared library `libs/consumers`, ADR-0001). It continues from its committed offset, so nothing is skipped, and it
never stops on its own. The end-to-end test `RefusedConsumerE2EIT` shows it with Kafka's real SCRAM users:

1. audit-service starts while its user does not exist, and two accounts and a transfer are made meanwhile.
2. For 25 seconds the consumer records nothing, reports that it is not consuming and does not stop.
3. Once the user exists again, all five events are in the trail, the chain is valid, and the metric says it is
   consuming again.

That it is not consuming is reported, not just retried (ADR-0018, amendment of 2026-12-13).

## Amendment: a Kafka Streams application follows the same rules (2026-12-17)

P4's aml-monitor detects with Kafka Streams (ADR-0028). A stream thread that throws dies, and Kafka Streams' default
answer shuts the whole application down for good: a refused credential or a missing ACL would stop it while the
service stays healthy, the failure this ADR's previous amendment fixed for listener containers.

`libs/consumers` now gives every Streams application of a service that has Kafka Streams on its class path an
uncaught exception handler and a state listener (`StreamsConsumerMonitor`, through Spring Kafka's
`StreamsBuilderFactoryBeanConfigurer`):

- A failed thread waits `corebank.consumers.auth-retry-interval` (10 s) and is replaced, whatever the cause. The new
  thread continues from the committed offsets, so nothing is skipped. A refusal by Kafka and any other failure are
  told apart in the WARN line, which names exception classes only, never a message.
- Invalid events must not reach that handler: each Streams application sends them to its dead-letter topic with its
  own deserialization and processing handlers, as listeners do (aml-monitor's, ADR-0028). Otherwise an invalid event
  would be retried for ever instead of dead-lettered.
- A failure that repeats on the same record (a bug) is retried every 10 seconds without limit, like a database outage
  for a listener: the partition waits and the metric shows it.

Services without Kafka Streams are unchanged: the dependency is optional in the library, and its configuration is
loaded only when Kafka Streams is present.
