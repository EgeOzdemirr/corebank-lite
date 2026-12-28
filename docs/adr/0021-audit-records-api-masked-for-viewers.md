# ADR-0021: Audit records are listed for viewers with IBANs and names masked, and every read is recorded

- **Status:** Accepted; amended on 2026-12-26 (every read is a record of the chain and needs a reason)
- **Date:** 2026-12-08

## Context

The management panel gets an audit viewer (week 5). Until now the audit trail answered one question: is the chain
sound (`GET /audit/verify`, ADR-0011)? That check needs no key, because the chain hash covers the ciphertext
(ADR-0014), so whoever verifies integrity never sees personal data.

A viewer needs more: what happened, to which transfer or account, and who did it. That is in two places:

- The envelope columns (event id, type, topic, times, correlation id, actor), which are stored readable.
- The message, which is stored encrypted (ADR-0014) and holds personal data: IBANs (`iban`, `sourceIban`,
  `targetIban`) and names (`holderName`, `beneficiaryName`). Events never carry a TCKN (ADR-0001).

An auditor checks a trail; they do not need a customer's full IBAN or name for that. Reading personal data from a
trail must also leave a trace of its own, as KVKK expects of access to personal data (week 5 decision K3).

## Decision

**`GET /audit/records`, for `AUDIT_READ` only**, newest first (highest sequence number first):

- Optional filters `correlationId` (the gateway's correlation id format) and `eventType` (letters only). Both are
  envelope columns, so filtering never decrypts a message.
- Paging: `page` from 0, `size` 1-100 (default 20). The answer carries `totalRecords`.
- Invalid values answer 400 `INVALID_REQUEST`. A request without the role answers 403 and one without a token 401
  (ADR-0012).
- The gateway already routes `/audit/**` (ADR-0015).

**Each record is shown with its envelope, its place in the chain and its message, masked.** The response holds:

- the envelope fields;
- `recordedAt`, `hashFormat` and `recordHash`;
- `messageReadable`, and `message`: the published JSON with every personal value masked.

The message is decrypted bound to its event id (ADR-0014). A plaintext v1 message is taken as stored. The masking
rule is in the domain (`PersonalDataMask`); the JSON walk that applies it is in the infrastructure:

- **An IBAN keeps its last four digits** (`TR** **** **** **** **** ** 1234`), as in customer notifications. Any
  string of the Turkish IBAN form is masked, whatever its field, so an IBAN under a field that a later contract adds
  is masked too. A value under a field whose name ends in `iban` that is not a valid IBAN is hidden completely
  (`****`).
- **A name keeps the first letter of each part** (`Ayşe Yılmaz` → `A*** Y***`): every field whose name ends in
  `name`.
- Everything else is shown as published: ids, amounts, channel, codes (a reversal's reason code included: viewers
  are staff with `AUDIT_READ`), and the staff user ids, which a viewer needs to see who did what.

A message that cannot be decrypted (an unknown key, a changed ciphertext) or parsed is listed with
`messageReadable: false` and `message: null`, and logged as a WARN line with the sequence number and the error type
only. The viewer still lists the record. Finding a changed record is the job of `/audit/verify`.

**Every list leaves one INFO access log line, never any content** (until 2026-12-26; now a record of the chain, see the
amendment):

```
Audit records read: reader=<token subject>, page=0, size=20, correlationId=<filter or any>, eventType=<filter or any>, returned=<n>
```

The filter values are safe to log because the API accepts only the formats above.

## Options considered

- **The decrypted message, unmasked, for `AUDIT_READ`.** Rejected: the viewer does not need it, and a trail reader
  would then see more personal data than a checker approving a transfer.
- **A list of known personal fields per contract.** Rejected as the only rule: a new contract field would be shown in
  full until someone updated the list. The field-name rules plus the IBAN form keep a new IBAN or name masked by
  default.
- **The access trace as an audit event in the chain itself.** Not now: the audit trail records the events of the
  catalogue, and the reads would need a contract and a topic of their own. A log line is what K3 asked for. If reads
  must be kept as long as the trail, a `banking.audit.read.v1` event is the next step.
- **An unmasked view behind a further role (for example, for an investigation).** Out of scope for P1. If one is
  needed, it should be a separate endpoint and role whose reads are recorded the same way.

## Consequences

- audit-service now decrypts messages: it already held `AUDIT_PII_KEYS` to encrypt, so no new key is needed.
  `/audit/verify` still needs no key (ADR-0014).
- Migration V3 adds `audit_record_event_type_ix (event_type, sequence_number DESC)`. The primary key serves the
  unfiltered list, and the correlation index from V1 serves a correlation's few records.
- A viewer sees the staff user ids and the reason codes of reversals. Those are not customer personal data, and they
  are what an audit is for. The customer still never sees them (ADR-0016).
- The access lines are as durable as the logs. Keeping them is part of the log retention policy, not of the trail.

## Tests

- `PersonalDataMaskTest`: an IBAN under any field, a non-IBAN under an IBAN field, Turkish names with extra spaces,
  an empty name, and values that stay as they are.
- `MaskingMessageReaderTest` (real cipher): an encrypted transfer message comes back with no IBAN or name, including
  an IBAN inside an array; amounts, nulls, booleans and user ids are kept; a v1 plaintext message is masked too. A
  message encrypted for another event, or that is not JSON, is unreadable, and its WARN line holds no content.
- `ReadAuditRecordsServiceTest` (fakes): newest first, both filters, paging totals, an unreadable record listed
  without a message, and the access line, with no content in the output.
- `AuditControllerTest`: the mapping with the message as JSON, `messageReadable: false`, 400 for every invalid
  filter or page value, 403 without `AUDIT_READ`, 401 without a token.
- `AuditRecordsIT` (PostgreSQL): the optional filters of the query, newest first, paging, a stored v2 record
  decrypted and masked, and the access line.
- `TransferAuditNotificationE2EIT`, through the gateway:
  - a posted transfer's three records are listed newest first, each readable;
  - the source IBAN is shown with its last four digits;
  - no name, TCKN or full IBAN of the run is in the answer;
  - accountadmin1 gets 403;
  - audit-service's log holds auditor1's access line.

## Amendment: every read is a record of the chain, with a reason (2026-12-26)

BSY 13(3) asks that access to sensitive or secret data stays on record for at least five years (docs/control-mapping.md).
The access line above ended whenever the logs did, and whoever could change a log could remove it. The owner decided
that the reads go into the chain, with ids and a reason only.

- **The read and its record are one transaction.** `GET /audit/records` lists the page and appends an
  `AuditRecordsRead` record to the chain; if that fails, nothing is answered. The access line is gone.
- **The record says** who read (`actorUserId`), when, the reason, the filter, `upTo`, `page`, `size`, how many records
  were returned and how many the list has. The chain never changes, so filter, `upTo` and page name exactly the records
  that were shown, without copying them. It holds no IBAN, name or IP address. Its message is encrypted like any other.
- **`reason` is mandatory** and one of `AUDIT_SAMPLING`, `INVESTIGATION` and `EVIDENCE_VERIFICATION`; anything else
  answers 400. A code and no free text, because a text could name a person. The panel asks once per visit to the page,
  before it lists anything, and says that every page is recorded. `scripts/verify-evidence-pack.sh` reads for
  `EVIDENCE_VERIFICATION`.
- **`upTo` keeps a list still.** Every read adds a record on top of the list, so the second page would repeat the end of
  the first. The first page's answer carries `upTo`, the chain's newest record at that moment; sent with the later
  pages, it cuts them from the same list. A request without it starts a new list. Because a read is recorded after its
  list was cut, no list shows its own read; the next one does.
- **Written directly, not through Kafka.** audit-service is where the record has to be, and only the same database
  transaction ties it to the read. A detour through a topic would need a producer, an outbox and a right to write to
  Kafka in the one service that has none. The record therefore names no topic: its `topic` is `local:audit-service`, a
  value no Kafka topic can have (a colon is not allowed in a topic's name) and one the event catalogue does not hold.
- **`GET /audit/verify` is not recorded.** It answers whether the chain is sound and shows nothing of a record. Its
  callers include a control that runs by itself (ADR-0033).

A refused read (401 or 403) is a record too, written by way of the gateway (ADR-0036). What this does not cover: somebody with direct access to the
database reads without one, as before; the messages are encrypted there.

Option rejected: **the event `banking.audit.read.v1`** named above. It would arrive after the answer, or never, and the
service would consume its own event.

Tests: `ReadAuditRecordsServiceTest` (the record, a list that stays the same over its pages, no answer without a
record), `AuditControllerTest` (400 without a known reason), `AuditRecordsIT` (PostgreSQL: the next page is not shifted,
the chain with its reads verifies), `JsonAuditTrailReadMessagesTest`, the panel's `audit-page.spec.ts`,
`VerifyEvidencePackScriptTest` in itgc-controls (the digest on a second page) and `TransferAuditNotificationE2EIT`.

## Amendment: a filter by what a record is about (2026-12-28)

`subjectType` and `subjectId` restrict the list to the records about one account, transfer, customer, alert, case or
whitelist entry (ADR-0039). The record of the read names the subject, so `AuditRecordsRead` has schema version 2; a
filter by subject that is not set is left out of it. For such a list, which records were shown also depends on the index
by subject, which is not under the chain's hash: ITGC-OPS-02 compares the two.
