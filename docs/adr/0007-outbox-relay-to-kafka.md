# ADR-0007: Outbox relay to Kafka

- **Status:** Accepted
- **Date:** 2026-12-04

## Context

Every business change writes its events to the `outbox_event` table in the same transaction (ADR-0001), so an event
exists if and only if the change was committed. Publishing straight to Kafka from the business transaction would
break that: the broker can be down while the database commits, or the transaction can roll back after Kafka accepted
the event. Something has to move committed rows to the versioned topics.

Requirements: delivery at least once; the events of one partition key (the account id) arrive in the order they were
written; several instances of a service run the relay at the same time without a leader; a Kafka outage loses
nothing, and the events written meanwhile are published in order once Kafka is back.

## Decision

**Each service runs its own relay** (`infrastructure.outbox.relay`), polling its own outbox. The relay code is
duplicated per service rather than shared: CLAUDE.md allows only the contract modules to be shared, and the relay is
small. Business code never talks to Kafka (ArchUnit: only the relay package depends on Kafka).

**Order comes from the database.** `outbox_event.sequence_number` is an identity column assigned at insert (V6 in
account-service, V3 in transfer-service). `occurred_at` cannot order events: it is business time, can tie, and may come from another
service's clock.

**One round, one transaction:**

1. Claim up to `batch-size` unpublished rows in sequence order with `FOR UPDATE SKIP LOCKED`. Rows another instance
   holds are skipped, not waited for.
2. Per partition key of the claim, find the oldest unpublished row that is *not* in the claim. Such a row is held by
   another instance (or was committed after the claim). Every claimed row of that key behind it is dropped from this
   round; otherwise the two instances could publish one key's events out of order.
3. Send in waves: each wave carries the next event of every key still going, so keys travel in parallel, and a key's
   next event leaves only after Kafka acknowledged the previous one. A failed send stops that key for the round.
4. Set `published_at` on what Kafka acknowledged and commit. Kafka acknowledged before the commit, so a row another
   instance sees as published is already in Kafka.

The message key is the partition key, the value is the stored message unchanged, and the headers carry `eventId`,
`eventType` and `schemaVersion`. The producer uses `acks=all` with idempotence, so its own retries neither duplicate
nor reorder within a partition. A round with a full batch is followed by another one at once; otherwise the relay
waits for the poll interval (500 ms).

**Published rows are marked, then deleted.** Marking keeps recent history for diagnosis and lets the relay commit
cheaply; a cleanup job deletes rows published more than 7 days ago (`retention`), in small statements. Unpublished
rows are never deleted. Kafka keeps the events themselves for consumers (topic retention, 7 days).

**No message content in logs.** Spring Boot's default producer listener logs the key and the whole message of a
failed send at ERROR level, and outbox messages carry IBANs and holder names. It is replaced by one that logs the
error without contents; the relay logs the event id, topic and error type. The test checks that no contents are
logged at all, not only that the personal data is absent: the default listener cuts contents after 100 characters,
which hides the personal data of a transfer event but not of `AccountOpened`, so a check for the data alone would pass
in transfer-service by chance.

## Consequences

- At least once, not exactly once: if an instance dies after Kafka acknowledged but before the commit, the event is
  sent again. Consumers deduplicate on `eventId` (`processed_events`). A duplicate never overtakes an earlier event of
  its key: the key restarts from its oldest unpublished row.
- Order is guaranteed per partition key for events whose transactions committed one after the other, which covers
  every causally related pair (the same aggregate is changed under a row lock). Two concurrent transactions on the
  same key are not ordered by the business either; their events keep the sequence order of their inserts.
- An outbox row lock is held while Kafka answers, at most `send-timeout` (15 s, above the producer's 10 s delivery
  timeout). It locks outbox rows only; business inserts are never blocked.
- During a Kafka outage every round waits for the delivery timeout of its first wave and publishes nothing; the backlog
  grows in the outbox and drains in order afterwards (`OutboxRelayIT`).
- A key whose oldest event keeps failing (for example a deleted topic) holds back that key only, and is logged on
  every round. The age of the oldest unpublished event is a metric, alarmed above 5 minutes
  (`CorebankOutboxBacklogOld`); a relay run in which Kafka left an event unacknowledged counts as a failed run
  (ADR-0018).

## Amendment: the relay is a shared library (2026-12-10)

"Each service runs its own relay" still holds: every service that publishes events runs the relay over its own
outbox, with its own settings. The code is no longer copied into each service: it is `libs/outbox` (ADR-0001,
amendment of the same day), wired by Spring Boot auto-configuration, so a service gets the writer and the relay by
depending on the library and providing `OutboxPayloadCodec` and `OutboxJobs`. The outbox row is now written with JDBC
by `OutboxWriter`, inside the business transaction as before (it refuses to write outside one), instead of through
each service's JPA entity; the table, its columns and the order of the rows are unchanged. The services' ArchUnit
rule is now "no class of the service depends on Kafka". `OutboxRelayIT`, `OutboxRelayConcurrencyIT`,
`OutboxWriterIT` and `KafkaOrderedSenderTest` run in the library against PostgreSQL and Kafka in containers; the
services' `OutboxRelayIT` checks their own events through it.

## Amendment: the gateway publishes without an outbox (2026-12-27)

The gateway publishes one event, `AccessRefused`, straight to Kafka. It has no database and changes nothing, so there is
no transaction an outbox could join. What it cannot deliver it keeps in memory, up to a limit, and counts what it loses;
ADR-0036 says why that is acceptable for a refusal. Every event about a business change still goes through an outbox.
