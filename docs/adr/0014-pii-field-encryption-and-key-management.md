# ADR-0014: Personal data is encrypted per field, the TCKN is also stored as a keyed blind index

- **Status:** Accepted (account-service, transfer-service and its Redis records implemented; audit-service follows in
  the next step of roadmap week 4)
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
| audit-service | the event payload of every record | | after that |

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
  <key>`).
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
  change are under keys the service no longer looks up.
- **Failures.** A value that does not decrypt (unknown key, changed or moved ciphertext) throws an exception that names
  the column and row, never the value. A read fails with a server error; an outbox row stays unpublished and stops
  the relay's round, because events are never skipped (ADR-0010). Both mean a key or data fault an operator must fix.

### Keys

**Locally** (this step): keys come from the environment through `KeyMaterialSource`.

- `ACCOUNT_PII_KEYS`: comma-separated `id:base64` AES-256 keys. The first one encrypts, all of them decrypt.
- `ACCOUNT_TCKN_INDEX_KEY`: a base64 HMAC-SHA256 key that differs from every encryption key.
- `TRANSFER_PII_KEYS`, `TRANSFER_IDEMPOTENCY_HMAC_KEY`: the same for transfer-service. Its keys are its own; no key is
  shared between services.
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
- KMS integration is not implemented: there is no KMS in this stack.

### Audit trail: the hash covers the ciphertext

When audit-service encrypts payloads, the chain hash will be computed over the ciphertext:

- `/audit/verify` keeps working with no key, so whoever checks integrity (an auditor, P4) never sees personal data.
- The chain stays verifiable after a key is destroyed (crypto-shredding).
- A changed ciphertext breaks the chain directly.
- The price is that records can never be re-encrypted, which matches an append-only table. The ciphertext is bound to
  the record's `eventId`.
- Hashing the plaintext was rejected: verification would then need every key that was ever used and the decryption
  of the whole history, and one lost key would make the chain unverifiable.
- Existing records cannot be changed, so they keep format `corebank-audit-chain/v1` and its verification rule. New
  records use `v2`, and a `hash_format` column records which applies.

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
  Consumers, P4 among them, need the names. Kafka TLS, SASL and ACLs come in roadmap week 6.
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

## Tests

- `FieldCipherTest`:
  - Round trip; the ciphertext differs every time and does not contain the plaintext.
  - Another row, another column or a changed byte does not decrypt, and the error does not contain the value.
  - Key rotation: the new primary key encrypts and the old one still decrypts. A removed key or other key material
    cannot decrypt.
- `BlindIndexTest`: deterministic, 32 bytes, differs per TCKN and per key, and is not the unkeyed SHA-256.
- `EnvironmentKeyMaterialSourceTest`, `CryptoConfigTest`: every malformed setting stops the startup, and no message
  contains key material.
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
- transfer-service has the same tests for its own crypto code (`FieldCipherTest`, `KeyedHashTest`,
  `EnvironmentKeyMaterialSourceTest`, `CryptoConfigTest`, `RequestFingerprintTest`), plus:
  - `PersonalDataAtRestIT`: the transfer row and its outbox rows hold neither IBAN nor name, the values decrypt with
    their row, a ciphertext copied to another row cannot be read, and no Redis key or value holds personal data.
  - `EncryptExistingPersonalDataIT`: a database at `V6` with plaintext transfers and outbox rows is migrated, and the
    table files no longer contain the old values.
  - `RedisIdempotencyStoreIT`, `OutboxRelayIT`: as in ADR-0006 and above.
- End-to-end: every service runs with keys generated for the run.
