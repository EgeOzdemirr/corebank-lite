# ADR-0014: Personal data is encrypted per field, the TCKN is also stored as a keyed blind index

- **Status:** Accepted (account-service, transfer-service with its Redis records, and audit-service implemented)
- **Date:** 2026-12-07

## Context

The databases hold personal data in plaintext: the holder's name and TCKN on every account, the beneficiary name and
both IBANs on every transfer, and the same data again in each service's outbox, in the idempotency records in Redis
and in the audit trail. Anyone who can read a table, a dump or a backup reads all of it. The TCKN is the most
sensitive value (KVKK), and the bank still has to search by it and produce it for KYC and MASAK reports.

## Decision

### What is encrypted

| Service | Encrypted | Readable | Step |
| --- | --- | --- | --- |
| account-service | `account.holder_name`, `account.holder_tckn` (+ blind index), `outbox_event.payload` | IBAN: the account's lookup and unique key | this ADR |
| transfer-service | `transfer.beneficiary_name`, `transfer.source_iban`, `transfer.target_iban`, `outbox_event.payload`; in Redis the fingerprint and stored response of each idempotency record | account ids, amount, currency, channel, user ids; in Redis the record's state and owner token (the Lua scripts compare them) | implemented |
| audit-service | the message of every new record (`audit_record.payload_ciphertext`) | the envelope (event id, type, schema version, topic, occurred at, correlation id, actor), recording time, hash format and chain hashes; records written before this step (see below) | implemented |

The outbox payload is encrypted because otherwise every event would keep the same data readable for seven days after
publication (ADR-0007). The relay decrypts it just before sending, so consumers still get the contract.

### The TCKN

| | AES-256-GCM (Tink) | SHA-256, no key | HMAC-SHA256 (keyed blind index) |
| --- | --- | --- | --- |
| Can be read back | yes, with the key | no | no |
| Search and uniqueness | no (random IV) | yes | yes |
| Brute force | impossible without the key | there are only about 10^9 TCKNs: all hashes in minutes, **unacceptable** | impossible without the key |

The TCKN is stored twice: encrypted, so the bank can read it back, and as an HMAC-SHA256 tag
(`account.holder_tckn_index`, indexed), so a customer's accounts can be found without decrypting any row. Equal TCKNs
have equal tags; that is what makes the index work, and the only thing it reveals.

### How

- **Algorithm and library.** AES-256-GCM through Google Tink 1.24.0 (Apache-2.0), with Tink's output prefix: every
  ciphertext starts with the id of the key that made it. The index uses Tink's HMAC-SHA256 PRF. No home-made crypto.
- **Bound to the row.** The associated data of every value is `table.column:rowId`. A ciphertext copied to another
  row or column does not decrypt, so nobody with write access to the table can give one holder another holder's data
  without the key. An idempotency record in Redis is bound to its Redis key the same way (`redis.idempotency_record:
  <key>`), an audit record's message to its event id (`audit_record.payload:<eventId>`).
- **Keyed hashes in Redis.** transfer-service names its idempotency records and fingerprints requests with
  HMAC-SHA256 (`TRANSFER_IDEMPOTENCY_HMAC_KEY`), so Redis holds neither the user, nor the client's key, nor a hash of
  the request that could be matched by trying candidate IBANs (ADR-0006).
- **In the adapters only.** Entities and the outbox adapter encrypt on write and decrypt on read; the domain still sees
  `HolderName` and `Tckn`. All encrypted columns are listed in one place per service (`ProtectedColumn`). The crypto
  code is copied into each service, like the rest of the infrastructure (only contracts are shared).
- **Existing data.** `V8` adds the ciphertext columns, the Java migration `V9` encrypts every existing row with the
  service's keys, `V10` drops the plaintext columns, makes the ciphertext mandatory and rewrites both tables: a dropped
  column and the row versions V9 replaced stay in the table files until a rewrite. transfer-service does the same in
  `V6`, `V7` and `V8`. Redis needs no migration: old records expire within 24 hours, and records written before this
  change are under keys the service no longer looks up. Audit records are not migrated at all (see the audit trail
  below).
- **Failures.** A value that does not decrypt (unknown key, changed or moved ciphertext) throws an exception that names
  the column and row, never the value. A read fails with a server error; an outbox row stays unpublished and stops
  the relay's round, because events are never skipped (ADR-0010). Both mean a key or data fault an operator must fix.

### Keys

**Locally** (this step): keys come from the environment through `KeyMaterialSource`.

- `ACCOUNT_PII_KEYS`: comma-separated `id:base64` AES-256 keys. The first one encrypts, all of them decrypt.
- `ACCOUNT_TCKN_INDEX_KEY`: a base64 HMAC-SHA256 key that differs from every encryption key.
- `TRANSFER_PII_KEYS`, `TRANSFER_IDEMPOTENCY_HMAC_KEY`: the same for transfer-service. Its keys are its own; no key is
  shared between services.
- `AUDIT_PII_KEYS`: the same `id:base64` list for audit-service, which encrypts the audit records' messages.
- `AUDIT_SUBJECT_INDEX_KEY` (since 2026-12-28): the HMAC-SHA256 key of audit-service's index by subject. Unlike the other
  hash keys it can be replaced at any time: the index is built again from the audit trail (ADR-0039).
- Generate keys with `openssl rand -base64 32`. `.env.example` leaves the values empty and documents the command.
- The service does not start with a missing, malformed or short key, a duplicate id, or an index key reused as an
  encryption key. The message names the setting and never contains key material.
- Tests and the end-to-end run generate new keys on every run, so no key is ever committed.

**In production: envelope encryption.**

- The master key lives in an HSM or KMS inside the bank: Vault Transit backed by an HSM, or a PKCS#11 HSM.
- The data keys are stored wrapped (encrypted under the master key) as Tink keysets in an OpenShift Secret. They are
  delivered by External Secrets or Vault Agent and unwrapped when the service starts. This is a second
  `KeyMaterialSource`; nothing else changes.
- Keys are separated per service and purpose: account PII, TCKN index, transfer PII, audit payload.
- **Rotation:** a new primary key is added and the old ones stay to decrypt. Rows are re-encrypted in the background
  only where policy requires it; audit records never are (see below).
- **HMAC key rotation** changes every tag, so a second index column is filled during the transition and the old one is
  dropped afterwards.
- **Crypto-shredding:** destroying a key makes everything it encrypted permanently unreadable. It is the intended way
  to erase data at the end of its retention period, and the reason keys need their own backup and access control.
  For audit messages the destruction is on record since 2026-12-28: `AUDIT_DESTROYED_KEY_IDS` names the key, and the
  chain gets an `AuditPayloadKeyDestroyed` (ADR-0039). Without it their being unreadable is a finding.
- KMS integration is not implemented: there is no KMS in this stack.

### Audit trail: the hash covers the ciphertext

audit-service encrypts the message of every event before it is chained, and the chain hash is computed over the
ciphertext:

- `/audit/verify` keeps working with no key, so whoever checks integrity (an auditor, P4) never sees personal data.
  Verification has no access to a cipher at all (an ArchUnit rule). The audit viewer reads messages only through
  `/audit/records`, decrypted and with every IBAN and name masked (ADR-0021).
- The chain stays verifiable after a key is destroyed (crypto-shredding).
- A changed ciphertext breaks the chain directly.
- The price is that records can never be re-encrypted, which matches an append-only table. The ciphertext is bound to
  the record's `eventId`.
- Hashing the plaintext was rejected: verification would then need every key that was ever used and the decryption
  of the whole history, and one lost key would make the chain unverifiable.

**Format `corebank-audit-chain/v2`** is the layout of ADR-0011 with its own tag and one field changed: in place of
the message text it hashes the ciphertext bytes as stored, with the same 4-byte length prefix. A test vector computed
by a separate implementation (Python) pins it next to the v1 vector; its ciphertext is not valid UTF-8, so bytes
turned into text on the way would not match.

**Storage.** `V2` adds `hash_format` (existing rows get `v1`, new rows must name theirs) and `payload_ciphertext`,
and makes `payload` nullable. A check constraint allows exactly one form of the message, the one the format hashes:
v1 rows have `payload` and no ciphertext, v2 rows the ciphertext and no `payload`. Constraints hold even with the
triggers switched off, so not even a superuser can give an encrypted record a plaintext message without dropping the
constraint first. No statement of `V2` touches a row, so the append-only triggers are not involved.

**Where it happens.** The application layer encrypts the message through a port (`PayloadEncryptor`) after the event
is marked processed and before the chain head is locked, so appends of other events do not wait for it. The domain
receives only the ciphertext: `AuditRecord.append` accepts nothing else, so a new plaintext record cannot be built.
Nothing in P1 reads messages back yet; the audit viewer (roadmap week 5) will decrypt them with the same keys.

**Records written before this step** cannot be changed, so they keep format `v1`, its verification rule and their
plaintext message. A chain that started before this step goes on with `v2` records and verifies as one chain. Such
records exist only on development machines: a production trail starts encrypted.

**Erasure requests (KVKK).** Destroying a key makes every message it encrypted unreadable while the chain stays
verifiable. Erasing one person's data alone would need a key per person; P1 has one key list for all records. Audit
records are kept because the bank must be able to show what happened, so they are erased at the end of their
retention period, not on request: rotating the primary key on a fixed schedule (for example once a year) and
destroying each key when the newest record it encrypted is past retention erases a whole period at once. The
retention period itself is a decision for the bank's legal and compliance functions, not for this ADR.

## Consequences

- A copy of the account tables (dump, backup, replica, someone with `SELECT`) no longer shows names or TCKNs. Reading
  them needs the service's keys.
- Every account read decrypts one or two values (microseconds). Lookups by name are no longer possible in SQL; nothing
  in P1 needs them.
- Running account-service locally needs the two new variables in `.env`; existing local data is encrypted by `V9` on
  the first start, with no `down -v`.
- Losing the keys loses the data. Locally `.env` is the only copy: keep it.

## Known limits

- **Kafka carries personal data in plaintext.** Topics keep it for 7 days, the dead-letter topics for 30 (ADR-0010).
  Consumers, P4 among them, need the names. Since ADR-0025 it travels only over TLS to authenticated users; the
  broker still stores it unencrypted, and the ACLs follow in roadmap week 6.
- **Older copies keep the plaintext.** WAL, backups and replicas taken before `V10` keep their copies until they expire.
  `V10` rewrites the tables under an exclusive lock, which is short for this data; a large production table would need
  an online tool (for example `pg_repack`) and a maintenance window.
- **The IBAN stays readable** in `account`; it is the account's key, needed for lookups and uniqueness.
- **A transfer cannot be searched by IBAN or beneficiary name in SQL.** Nothing in P1 does; the transfers of an
  account are found by `source_account_id`, which stays readable.
- **Keys in environment variables** are readable by anyone who can inspect the process or the container definition.
  This is acceptable for development only; production uses the wrapped keysets above.
- **One undecryptable outbox row stops the relay** until it is fixed (deleted or re-encrypted by hand). This is
  deliberate: skipping it would lose an event (ADR-0010).
- The index reveals that two accounts belong to the same TCKN. This is its purpose, and the account's `customer_id`
  already shows the same.
- **Audit records written before this step keep their plaintext message** (format v1), because the trail is
  append-only. Only development databases have them.
- **The audit envelope stays readable:** event id, type, topic, times, correlation id and the acting user id. None of
  them is personal data in P1 (user ids are Keycloak ids, not names), and verification and lookups need them.
- **No per-person erasure of audit messages** (see above); erasure is by key and retention period.

## Tests

- The encryption code is the shared library `libs/crypto` since 2026-12-08 (ADR-0001); its tests moved with it:
  - `FieldCipherTest`: round trip; the ciphertext differs every time and does not contain the plaintext. Another
    row, another column or a changed byte does not decrypt, and the error does not contain the value. Key rotation:
    the new primary key encrypts and the old one still decrypts; a removed key or other key material cannot decrypt.
    A ciphertext written with the associated data `table.column:row`, as every stored one was, still decrypts.
  - `KeyedHashTest`: deterministic, 32 bytes (64 hex digits), differs per value and per key, and is not the unkeyed
    SHA-256.
  - `EnvironmentKeysetsTest`: every malformed setting stops the startup, and no message contains key material.
  - `ArchitectureTest`: the library depends on the JDK and Tink only.
- Each service's `EnvironmentKeyMaterialSourceTest` and `CryptoConfigTest`: its own settings stop the startup when
  missing or malformed and are named in the message.
- `PersonalDataAtRestIT`:
  - The raw row contains neither the name nor the TCKN, and the values decrypt with their row.
  - Accounts with one TCKN share the index and are found by it.
  - A ciphertext copied to another row cannot be read.
  - The plaintext columns are gone, and the seeded funding accounts are encrypted.
- `EncryptExistingPersonalDataIT`: a database at `V8` with plaintext rows is migrated. Accounts and outbox rows are
  encrypted and indexed, and the table files themselves no longer contain the old values. Without the rewrite in `V10`
  this test fails (checked by mutation).
- `OutboxRelayIT`: the outbox row does not contain the holder's name, and the Kafka message does (the known limit). A
  row with another row's ciphertext is neither published nor skipped.
- transfer-service has the tests of its own settings (`EnvironmentKeyMaterialSourceTest`, `CryptoConfigTest`) and
  `RequestFingerprintTest`, plus:
  - `PersonalDataAtRestIT`: the transfer row and its outbox rows hold neither IBAN nor name, the values decrypt with
    their row, a ciphertext copied to another row cannot be read, and no Redis key or value holds personal data.
  - `EncryptExistingPersonalDataIT`: a database at `V6` with plaintext transfers and outbox rows is migrated, and the
    table files no longer contain the old values.
  - `RedisIdempotencyStoreIT`, `OutboxRelayIT`: as in ADR-0006 and above.
- audit-service has the tests of its own settings (`EnvironmentKeyMaterialSourceTest`, `CryptoConfigTest`), plus:
  - `AuditRecordHasherTest`: the fixed v1 and v2 test vectors; every envelope field and the message change the hash
    under both formats; the same bytes hash differently under each format. Hashing the ciphertext as UTF-8 text turns
    the v2 vector red (checked by mutation).
  - `AuditTrailIT`: every catalog topic is stored as v2 with no plaintext column, the ciphertext holds no personal
    data and decrypts, bound to its event id, to the message exactly as published.
  - `AuditChainTamperIT`: one flipped ciphertext bit is `RECORD_HASH_MISMATCH` without any key; the check constraint
    refuses a plaintext message, a missing ciphertext and a v1 tag on an encrypted record even with the triggers off.
  - `PlaintextTrailMigrationIT`: a trail written at schema `V1` is migrated; its records keep v1 and their plaintext,
    the chain goes on with v2 records and verifies as one.
  - `ArchitectureTest`: only the crypto adapter knows Tink, and verification depends on no cipher.
- End-to-end: every service runs with keys generated for the run. The audit records of a request are found by its
  correlation id, stored as v2 without the request's names, TCKNs or IBANs, and a flipped ciphertext bit is reported
  by `/audit/verify`.

## Amendment: open-banking-service's payees (2026-12-13)

open-banking-service stores one piece of personal data: the payee (IBAN and name) of a payment that is not final yet
(ADR-0026). Both are encrypted with `libs/crypto` under keys of its own, `OPEN_BANKING_PII_KEYS` (same `id:base64`
format, the first key encrypts), bound to `payment.creditor_iban` or `payment.creditor_name` and the payment's id, and
set to NULL in the same transaction that makes the payment final; check constraints refuse a final payment with a
payee and a payee half erased. No blind index: nothing searches by payee. Its events and outbox rows hold identifiers
only and stay plain. Tested by `JdbcPaymentStoreIT` (no plaintext in the row, a payee copied to another payment does
not decrypt, erasure, the constraints) and end to end (the payee is gone once the payment is authorised, rejected or
failed).

