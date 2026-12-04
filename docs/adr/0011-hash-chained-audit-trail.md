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
new layout needs a new tag.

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
- **The message contains personal data** (IBANs, names). When the payload is encrypted in week 4, the hash can be
  computed over the plaintext or over the ciphertext, and the choice changes verification: over the plaintext,
  verifying needs the key and erasing personal data by destroying a key breaks the chain; over the ciphertext,
  verifying needs no key, but re-encrypting with a new key breaks the chain. The week 4 ADR decides this, together
  with how an erasure request (KVKK) meets an append-only trail.
- **Appends are serialised by one row lock,** so the trail records one event at a time across all instances. Each
  append is a short transaction; the rate is enough for P1 and will be measured with the performance tests (week 6).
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
