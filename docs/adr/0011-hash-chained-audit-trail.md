# ADR-0011: The audit trail is an append-only hash chain with a stored head

- **Status:** Accepted
- **Date:** 2026-12-04

## Context

audit-service keeps every published event (ADR-0010). An audit trail is only useful if a change to it can be noticed:
a record edited, removed from the middle, or cut from the end. Database permissions and triggers stop the application
and ordinary users, but not someone who can switch the triggers off. The trail needs evidence of tampering that does
not depend on the database's own guards.

## Decision

**One chain, one record per event.** Every recorded event is one row of `audit_record`, numbered 1, 2, 3, ... without
gaps (`sequence_number`). Each row stores the hash of the row before it (`previous_hash`; the first row points to 64
zeros) and its own hash (`record_hash`), computed over all its other columns and `previous_hash`. Changing any row
changes its hash, so its successor no longer points to it.

**What is stored.** The envelope fields (event id, type, schema version, topic, occurred at, correlation id, actor),
the whole message as `TEXT` exactly as published, and the time it was recorded. The message is not stored as `JSONB`:
JSONB reorders keys and normalises numbers, so the characters read back would differ from those the hash was
computed over.

**Hash format `corebank-audit-chain/v1`:** SHA-256 over, in this order: the format tag, the sequence number, event
id, event type, schema version, topic, occurred at, correlation id, actor, message, recorded at, previous hash. Text
is UTF-8 with its length in bytes as a 4-byte big-endian prefix, so no two different field lists produce the same
bytes. Numbers are 8-byte big-endian integers; instants are microseconds since the epoch, the precision PostgreSQL
stores (the clock ticks in microseconds, and `occurredAt` is cut to microseconds before hashing). A test vector
computed by a separate implementation (Python) pins the layout. Changing the layout breaks every existing chain, so a
new layout needs a new tag. Since ADR-0014 new records use `corebank-audit-chain/v2`, which hashes the encrypted
message instead of the text; v1 records keep v1, and `hash_format` names the layout of each record.

**Appends take turns on the chain head.** `audit_chain_head` is a single row holding the last sequence number and
hash. Recording an event locks it (`SELECT ... FOR UPDATE`), appends the next record linked to it and moves it, in the
transaction that also marks the event as processed (ADR-0010). Concurrent appends therefore form one line: no two
records share a predecessor, and no number is skipped.

**The head is stored apart from the records,** so cutting records from the end is detected: the links of the
remaining records are intact, but the last one no longer matches the head.

**The database refuses changes.** Triggers reject `UPDATE`, `DELETE` and `TRUNCATE` on `audit_record`. The head may
only move forward by exactly one record and cannot be deleted or truncated. This stops the application and anyone
without the rights to switch triggers off; the chain is what catches the rest.

**Verification.** `GET /audit/verify` walks the whole chain from record 1 and stops at the first record that does not
hold. It answers **200 in both cases**, because a broken chain is a finding, not a failed request:

```json
{"status": "BROKEN", "verifiedRecords": 41, "firstBrokenSequenceNumber": 42, "breakReason": "RECORD_HASH_MISMATCH"}
```

| `breakReason` | Meaning |
| --- | --- |
| `SEQUENCE_GAP` | A record is missing; `firstBrokenSequenceNumber` is the missing number |
| `PREVIOUS_HASH_MISMATCH` | The record does not point to its predecessor's hash (the predecessor was changed and re-hashed, or the link itself was changed) |
| `RECORD_HASH_MISMATCH` | The record's content or hash was changed after it was written |
| `HEAD_MISMATCH` | The last record is not the one the head names: records were removed from, or added to, the end |

The walk reads the head and all records in one read-only `REPEATABLE READ` transaction, so events recorded meanwhile
cannot make a sound chain look broken. Records are read 500 at a time. A broken chain is also logged at ERROR level.

**The chain order is the recording order,** not the order in which the facts happened. Events of different accounts
arrive on different partitions in no global order; `occurredAt` keeps the business time.

## Limits

- **Someone who can switch the triggers off and rewrite every record and the head consistently is not detected.**
  The chain proves that the trail was not changed *after a known head*, so the head has to be kept somewhere that
  person cannot write: published periodically to write-once storage, a signed timestamping service or another
  system. This external anchoring is not part of P1. Until then the protection rests on access control: in production
  the service's database user must not own the tables or be a superuser (week 4 hardening).
- **The message contains personal data** (IBANs, names). Resolved by ADR-0014: new records store it encrypted and
  hash the ciphertext, so verifying needs no key and destroying a key does not break the chain; records can never be
  re-encrypted. Erasure is by key and retention period, not per request (ADR-0014).
- **Appends are serialised by one row lock,** so the trail records one event at a time across all instances. Each
  append is a short transaction; the rate is enough for P1, measured in the amendment below.
- **Verification reads the whole chain every time.** With an external anchor it could start from the last anchored
  head instead.
- **Dead-lettered events are not in the chain** and verification cannot see that they are missing (ADR-0010).

## Consequences

- Editing, removing or cutting records with the triggers switched off is reported by `/audit/verify` with the first
  affected sequence number (tested with `session_replication_role = replica` in `AuditChainTamperIT`).
- The application cannot change the trail even by mistake: the database refuses it.
- The audit database grows by one row per event and never shrinks; retention and archiving are a later decision.

## Alternatives considered

- **Hash only the payload, without linking records.** Shows that a record was changed, but not that one was removed.
- **No stored head, only the links.** Cutting the last records would leave a valid shorter chain.
- **One chain per account (partition key).** Appends of different accounts would not wait for each other, but every
  chain would need its own head, and verification would have to know which accounts exist; removing all records of
  an account would leave no trace. One chain is simpler and enough for P1.
- **Hash JSONB content.** PostgreSQL normalises JSONB, so the stored text is not the published text.

## Amendment: the append rate, measured (2026-12-13)

The k6 load test (`scripts/load-test.sh`, docs/performance.md) measured the serialised appends on a MacBook Pro M4
Pro, with Docker given 14 CPUs and 7.7 GiB:

- **Under load the trail kept pace.** It appended 322 records per second while the system posted 107 transfers per
  second (three events each), and was complete a few seconds after the load.
- **The ceiling is about 2 300 records per second.** audit-service was stopped during a load and then appended the
  backlog of 63 395 records in 27.6 s, counted by `recorded_at` from the first record to the last.

At three events per transfer, one chain records about 760 transfers per second. That is far above P1's load, so one
chain stays. If the ceiling ever matters, one chain per account, rejected above for P1, would let appends of different
accounts run in parallel.

## Amendment: one transfer's events may be recorded out of order (2026-12-13)

The chain's order is the order in which audit-service received the events, not the order in which they happened
(above). The end-to-end test `RefusedConsumerE2EIT` showed that this holds within a single transfer as well:

- Its events go to different topics (`banking.transfers.requested.v1`, `...approved.v1`, `...posted.v1`), and Kafka
  keeps order only within a partition of one topic (ADR-0007).
- A consumer that catches up on a backlog reads several topics at once. It recorded the transfer's approval before its
  request.

To read the business order, sort by `occurredAt` and group by `correlationId`; never use `sequenceNumber` for this.
Verification is not affected: it checks that each record links to the one recorded before it, whatever the events
describe.

## Amendment: records without a topic, and what growth costs verification (2026-12-26)

Since reads of the trail are recorded (ADR-0021), not every record comes from Kafka: `topic` then holds
`local:audit-service`. It is hashed like any other, and a direct append takes the same lock on the head.

**`/audit/verify` gets slower as the chain grows.** It reads and hashes every record from the first one, so its time is
proportional to the length of the chain, and the chain has no end: every business event, every read of customer data by
third parties (ADR-0026) and every read of the trail adds to it. Today's chain is short enough for the control that calls
it (ITGC-APP-02) and for the button in the panel. Later it will not be.

**Option for then: incremental verification from checkpoints.** A full run that found the chain valid stores a checkpoint
(sequence number, hash, time), and the next run starts from the latest one. Two conditions make it safe:

- A checkpoint is only as good as the place it is kept in. Whoever can rewrite the trail must not be able to rewrite the
  checkpoints, so they belong with the external anchor named under Limits.
- An incremental run does not see a change before its checkpoint. A full run therefore stays, less often (for example
  weekly), and an answer has to say from which record it checked.

Not built now: it would weaken a check that still takes little time.
