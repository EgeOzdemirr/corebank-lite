# ADR-0039: Audit records are found by what they are about, through an index that can be built again

- **Status:** Accepted. Built: the index, filling it from the chain, building it again, the check against the chain with
  ITGC-OPS-02, and the search
- **Date:** 2026-12-28
- **Builds on:** ADR-0011 (hash chain), ADR-0014 (encryption, keyed hashes), ADR-0021 (audit records for viewers),
  ADR-0033 (independent controls), ADR-0037 and ADR-0038 (who looked at what)

## Context

"Who looked at this case?" has its answer in the audit trail (ADR-0038), but nobody can ask for it. The list filters by
event type and correlation id, which are columns; the case's id is inside the message, and messages are encrypted. An
auditor would have to page through every `AmlViewed` record and read it.

## Decision

### An index beside the chain

`audit_record_subject` holds a row for each pair of a subject and an audit record. A subject is an account, a transfer, a
customer, an alert, a case or a whitelist entry. The whitelist entry is there because the event of its note being opened
names nothing else.

- **Written with the record.** `AuditChainRecorder` adds the rows in the transaction that appends the record.
- **Not part of the chain.** The chain proves what was recorded. The index is derived from it: the same records, rules
  and key always give the same rows, so it can be thrown away and built again. Putting it under a hash would freeze
  every mistake in the rules.
- **Old records are in it too.** Their ids are in their messages, so they are filled in from the chain.

### Which field names a subject

`SubjectRules` lists it for every event type, by hand. A field's name does not say it: the `accountId` of
`AccessReviewChanged` is a login of Keycloak's, not a bank account. A test goes through the published schemas and fails
for an event type without an entry and for an id field that is neither a subject nor listed as none, because nobody would
notice the search finding less. The rules have a version, and a test keeps every version's text.

A record whose subjects are not all known is indexed as far as possible and listed in `audit_record_unindexed` with a
reason: `UNREADABLE`, `UNKNOWN_EVENT_TYPE` or `INVALID_ID`. It is never refused: that the event is in the chain matters
more than that it can be found. A search has to say how many such records there are.

### Keyed hashes, not ids

The rows hold an HMAC-SHA256 of the subject's type and id under `AUDIT_SUBJECT_INDEX_KEY`. With plain ids, whoever can
read the table would see which customer has a case of transaction monitoring, which the encrypted messages keep from them.
What it still shows: that two records are about the same unknown subject.

The key differs from every payload key, and the service does not start without it.

### Generations

A generation is one build of the index. A job (`audit-subject-index`, every minute, under ShedLock) compares the newest
one with what the service needs and starts another if they differ:

| Reason | When |
| --- | --- |
| `INITIAL` | there is none |
| `KEY_CHANGED` | `AUDIT_SUBJECT_INDEX_KEY` is another key |
| `RULES_CHANGED` | the version of `SubjectRules` is another one |
| `REBUILD_REQUESTED` | `AUDIT_SUBJECT_INDEX_REBUILD` was raised by one |

1. The generation starts under the lock of the chain's head and remembers the last record. Records up to it are filled in
   by the job; later ones are indexed when they are appended. No record falls between the two.
2. It is filled a page at a time. Each page is a transaction, so a build that stops goes on where it was.
3. It is compared with the chain, record by record (see below). If it differs, it does not become active: the job fails,
   its alarm goes off, and the index before it goes on answering if it has the same key and rules. A raised `AUDIT_SUBJECT_INDEX_REBUILD` starts another.
4. It becomes the active one, the one before it is retired (after a changed key it already is, see below), and **the
   chain gets a record of it** (`AuditSubjectIndexBuilt`, by `system:audit-subject-index`): the generation, the reason,
   the version of the rules, up to which record it was filled, and how many records are not fully indexed. All in one
   transaction.
5. The retired generation's rows are removed. Its line in `audit_subject_generation` stays.

**A changed key.** `AUDIT_SUBJECT_INDEX_KEY` can be replaced at any time; nothing is lost, since the ids are in the chain.
A generation stores the hash of a fixed text, so the service sees at once that its key is another one. It starts a new
generation, and the record in the chain gives `KEY_CHANGED` as the reason. A key that was changed by mistake does the
same: it costs a rebuild and is on record, and no search quietly finds nothing. Until the new generation is complete,
nothing can be found by subject, because the old hashes cannot be computed any more. The old generation is therefore
retired as soon as the new one starts, not when it is complete: if the first key comes back, a generation that lacks the
records since would otherwise answer again, and what it lacks would look hidden.

### The index can lie, so it is checked, and never repaired by itself

A row that is deleted hides a view from every search; a row that is added claims one that never was. The database refuses
both while a generation is in use (triggers), but the service's role owns its tables and could switch them off
(ADR-0029). So the index is checked against the chain, in both directions, and a difference is a finding.

`GET /audit/subjects/verify` reads every record, works out its subjects again and compares them with the index, both in
one snapshot of the database. It answers `MATCHES`, `DIFFERS` or, before the first build is complete, `NOT_BUILT`, with
how many entries are missing and how many have no reason, and the first record of each; ids of subjects are not in the
answer. `AUDIT_READ` and `ITGC_COLLECTOR` may call it. It is an endpoint of its own, because `/audit/verify` needs no key
and has to stay that way (ADR-0014).

**ITGC-OPS-02 reads both, from version 2 on.** If the chain does not hold, it leaves the index's tests without a verdict:
to agree with a broken chain proves nothing. If only the index gives no answer, what the chain's check found stands.

| Finding | What it says |
| --- | --- |
| `AUDIT_INDEX_INCOMPLETE` | The index lacks an entry the chain gives a reason for |
| `AUDIT_INDEX_UNFOUNDED` | The index has an entry the chain gives no reason for |
| `AUDIT_MESSAGE_UNREADABLE` | A message cannot be read, and nothing on record says why |

Each names the first record only. With the count in it, the same fault would be a new finding whenever the count grew.

Nothing repairs it by itself: that would remove the evidence. Somebody raises `AUDIT_SUBJECT_INDEX_REBUILD` after the
finding was looked into, and the record of that rebuild says how many rows were missing (`missingBefore`) and how many
had no reason to be there (`unfoundedBefore`). After a change of the key or the rules both are null: the two generations
cannot be compared.

### A message nobody can read any more

Destroying a payload key is how audit messages are erased at the end of their time (ADR-0014). Afterwards their subjects
cannot be read from the chain, so neither built nor checked. That is not the same as a message that is unreadable for no
known reason:

- **Explained:** the key that encrypted the message is on record in the chain as destroyed, the record of that is later
  than the message, and the service has not got the key. Reported separately, by key (`erased`; `ERASED_AUDIT_MESSAGES` in
  the control's report), and no finding.
- **Unexplained:** everything else, such as a lost key, a changed message, or one encrypted after its key was destroyed.
  A finding.

**The record of a destroyed key** is `AuditPayloadKeyDestroyed`, by `system:audit-payload-keys`. Whoever takes a key out
of `AUDIT_PII_KEYS` for good adds its id to `AUDIT_DESTROYED_KEY_IDS`; the service records each id once when it starts,
with how many messages the key encrypted and when the newest was recorded, so that everybody can see whether their time
was up. An id the service still has a key for stops the start.

The id is in the record's correlation id (`payload-key:1`), not only in its message. The message is encrypted with the
next key, and destroying that one would otherwise take the explanation of the first with it. The correlation id is
plaintext and under the chain's hash.

What the index says about an erased record stays, but cannot be checked any more. An index that is built again has no
entry for it: the record is then found by no subject, which is what erasing means. Such records do not count as
`unfoundedBefore`.

### The search

`GET /audit/records?subjectType=CASE&subjectId=<uuid>` lists what is about the case, newest first, masked, for a reason,
like any other list (ADR-0021). It can be combined with `eventType` and `correlationId`. "Who looked at this case?" is
one request, with `eventType=AmlViewed`. Type and id are needed together, and the id is a UUID only: a name, an IBAN or a
TCKN is refused, so none gets into an address or an access log.

- **It never answers with an empty list when it cannot know.** Without an active index with the service's key and rules
  the answer is 503 `SUBJECT_INDEX_NOT_BUILT`; the job is on it. An index with older rules is not searched either: it may
  find less than there is. What is searched is therefore exactly what `/audit/subjects/verify` checks.
- **It says what it may have missed.** `unindexedRecords` in every answer of a search is the number of records, up to the
  list's `upTo`, whose subjects are not, or not all, known. Erased records are among them once the index is built again.
- **The search is itself found by its subject.** The record of the read (`AuditRecordsRead`, schema version 2) names what
  was searched for in a field of its type, such as `filterCaseId`, and that is a rule like any other. So the next one to
  ask about the case also sees who asked before. This is version 2 of the rules: the index is built again once.
- A search holds the index until it is answered, so that a new generation cannot take it away between two queries.
  Records are appended meanwhile.

The panel's audit page has the same filter, and shows `unindexedRecords` if there are any.

## Steps

Built in three steps, each a change of its own: the index with its generations; the check with ITGC-OPS-02 and the record
of a destroyed key; the search. The check came before the search, so nobody searched an index that nobody checked.

## Limits

- audit-service checks its own index, as it does its chain. Whoever controls the service and its database is not found
  by either.
- Building and checking the index read and decrypt every record, so both take longer as the chain grows, like
  `/audit/verify` (ADR-0011). Measured on 2026-12-28 with PostgreSQL in a container and 100,000 short messages: 16 s to
  build, 1 s to check. ITGC-OPS-02 waits 60 s for each of the two checks.
- The record of a destroyed key says what an operator declared. That no copy of the key is left, nobody can prove, and a
  lost key could be declared as destroyed. That is on record too, with the time of the newest message it took along.
- Two instances with different keys would each build the index for themselves, in turn. Every instance needs the same
  key, as for the payload keys.
- A service that runs with another key for only a few seconds, before its job has started the new generation, leaves the
  records of those seconds out of the older one if the first key then comes back. The check finds them.
- After an update that changes the rules, a search by subject answers 503 until the index is built again: seconds here,
  longer with a long chain. Lists without a subject are not affected.
- Between two runs of ITGC-OPS-02 a hidden entry is missing from a search without notice. Whoever has to rely on one answer
  runs `/audit/subjects/verify` first.
- Who acted is not a subject; it is a column of the record already.

## Options

| Option | Why not |
| --- | --- |
| The ids as columns of `audit_record`, under its hash | Old records could not get them without breaking the chain, and a mistake in a rule could never be put right |
| Plain ids in the index | Shows whoever reads the database which customers are under review |
| Decrypt and search on every request | Reads the whole trail each time, and shows the service's memory every message for one answer |
| Repair a difference at once | Removes the only trace of somebody hiding a record |
| Refuse to start with another key | A key could then only be replaced by deleting the index by hand |

## Tests

`BuildSubjectIndexServiceTest` (every reason, a build that stops, records appended meanwhile), `SubjectRulesTest` (against
the published schemas), `JsonSubjectReaderTest`, `JsonSubjectIndexMessagesTest`, `IndexRequirementsTest`, `CryptoConfigTest`
and `EnvironmentKeyMaterialSourceTest` (the key), and `SubjectIndexIT` with PostgreSQL: old and new records, appends
during a build, a hidden row brought back and counted, another key, what the triggers refuse, hidden and added rows found
by the check, and a lost key before and after its destruction is on record. The check: `SubjectIndexVerifierTest`,
`VerifySubjectIndexServiceTest`, `RecordDestroyedKeysServiceTest`, `DestroyedKeysAtStartupTest`, in itgc-controls
`AuditIndexCheckTest`, `OperationsControlsTest` and `GatewayOperationsTest`, and `ItgcControlsE2EIT` for the whole way
from a hidden row to a finding and its end. The search: `ReadAuditRecordsServiceTest`, `AuditControllerTest`,
`JsonAuditTrailReadMessagesTest`, `AuditRecordsIT`, `SubjectIndexIT` (a rebuild waits for a search), the panel's
`audit-page.spec.ts`, and `AmlCaseFlowE2EIT`, which asks who looked at a case.
