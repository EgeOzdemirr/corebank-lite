# ADR-0037: What staff look at is on record with a reason, and nothing is shown without the record

- **Status:** Accepted
- **Date:** 2026-12-27
- **Builds on:** ADR-0007 (outbox), ADR-0011 (hash chain), ADR-0012 (who sees which account), ADR-0021 and ADR-0026
  ("no record, no answer"), ADR-0036 (refused requests)

## Context

BSY 13(3) asks that every access to sensitive or secret data stays on record for at least five years
(`docs/control-mapping.md`). Reads of the audit trail and third parties' reads of accounts have been records since
ADR-0021 and ADR-0026. An account administrator could still open any customer's account, balance and ledger entries, and
a checker or a reverser any transfer and reversal, and leave nothing but a line in a log.

This is about account-service and transfer-service, which follow the same rules.

## Decision

### Who has to say why

Whoever may see other people's accounts, which is `ACCOUNT_ADMIN`, names a reason with every read: the query parameter
`reason` of `GET /api/v1/accounts`, `/{id}`, `/{id}/balance` and `/{id}/ledger-entries`. Without one, or with one that is
not on the list, the answer is 400 and nothing is read.

The same holds for whoever may see other people's transfers, which is `TRANSFER_APPROVE` or `TRANSFER_REVERSE`, at
`GET /api/v1/transfers`, `/{id}`, `/{id}/reversals/{reversalId}` and `GET /api/v1/reversals`.

| Code | When |
| --- | --- |
| `CUSTOMER_REQUEST` | the customer asked for something, at the counter, on the phone or in writing |
| `TRANSACTION_REVIEW` | a transaction is checked, whether it is about to be decided on or has been |
| `COMPLAINT` | the customer complained |
| `INVESTIGATION` | an incident, a finding or a suspicion is looked into; checks of the system itself use it too |

A code and never free text, which could name a person in a trail nothing is deleted from. The panel asks once per visit
to the page and sends the reason with every page of the list.

**Looking at the approval queue is `TRANSACTION_REVIEW`.** That is `GET /api/v1/transfers?status=PENDING_APPROVAL`, and
the reversals that wait for a decision too: whoever opens them checks transactions before deciding on them. The panel's
page "Approvals" has no other purpose, so it does not ask. It sends `TRANSACTION_REVIEW` by itself and says so on the
page. The pages "Transfers" and "Reversals" serve more than one purpose and ask. The API takes any reason of the list for
a queue: a checker may also open it because of a complaint.

Nobody else is asked. A customer sees only their own accounts and transfers, and other staff and services see none (an
empty list, ADR-0012); a reason they send is ignored.

Each service has the list in its own code, since domain code is not shared (ADR-0001). A new reason is added to both.

### What is recorded

`AccountViewed` on `banking.accounts.viewed.v1`, by way of the outbox:

| Field | |
| --- | --- |
| `actorUserId` | whoever asked, which is also the partition key |
| `resource` | `ACCOUNT_LIST`, `ACCOUNT`, `BALANCE` or `LEDGER_ENTRIES` |
| `outcome` | `SHOWN`, or `REFUSED` |
| `reasonCode` | the reason; null if refused |
| `accountIds` | the accounts on the page that was shown, or the one asked for |

`TransferViewed` on `banking.transfers.viewed.v1` has the same fields but for these:

| Field | |
| --- | --- |
| `resource` | `TRANSFER_LIST`, `TRANSFER`, `REVERSAL_LIST` or `REVERSAL` |
| `transferIds` | the transfers on the page that was shown, those its reversals are of, or the one asked for |
| `reversalIds` | the reversals on the page that was shown, or the one asked for; empty if it was about transfers |

Never an IBAN, a name, an amount, a reversal's reason or anything else of the answer. For audit-service only; nobody
else may read either.

- **Everything these members of staff are shown is a record,** an empty page too.
- **A customer's look at their own accounts and transfers is none.** It is no access by the bank, and a record of each would say when
  customers use their bank and little else.
- **A refusal disguised as "not found" is one.** Somebody who asks for an account or transfer that is not theirs is told
  that it does not exist (ADR-0012), and so is a customer who asks for the reversal of their own transfer (ADR-0016). The
  gateway cannot tell that from a wrong id (ADR-0036); the services can. An id that nothing has, or a reversal under
  another transfer's address, is no access to anything and is not recorded.

### No record, no answer

The event is stored in the transaction that reads the data, before the answer, so what cannot be recorded is not shown.
This is the strict rule of ADR-0021 and ADR-0026, and the reason why ADR-0036 leaves it does not hold here: this answer
does show somebody's data. Kafka may be away, since the outbox keeps the event until it is back (ADR-0007).

The "not found" of a refusal is an exception, and it would undo the record with the transaction. `ViewAccountsService`
therefore commits on that one exception (`noRollbackFor`), and so do `TransferQueryService` and `ReversalQueryService`.
They change nothing else, so there is nothing else to undo.

### People and services read through different classes

`ViewAccountsService` serves people and records. `AccountQueryService` and `LedgerQueryService` keep the reads of other
services over gRPC, which show nobody anything themselves: what open-banking-service passes on is recorded there
(ADR-0026). A read added to the HTTP API gets its record by going through the first one.

transfer-service needs no such split: only people read through its query services. They take a `Viewer`, which cannot be
made for a reviewer without a reason, and pass what they found to `ViewRecorder`.

## Limits

- **The reason is what staff say.** Nothing checks that a customer asked. It makes a lie a record with a name on it, and
  a reviewer can compare the reasons with the work.
- **Decisions are no views.** The answer to an approval, a rejection or a reversal request shows the transfer or the
  reversal. Its own event already names who decided on what, so no second record is made.
- **Other staff pages are not covered.** What AML staff look at in aml-monitor are reads of customers' data without a
  record in the trail; `docs/control-mapping.md` lists them. The runs of the reconciliation are no such reads: they show
  no balance (ADR-0023).
- **Nobody is alarmed.** Somebody who opens a thousand accounts leaves a thousand records and wakes nobody.
- **A record does not say what the data was,** only whose and when. The ledger has the entries; a balance at that time
  can be worked out from them.
- **While records cannot be stored, a refused account or transfer answers 500 and an unknown one 404.** The difference
  tells that it exists. The outbox is in the same database, so this takes a fault of that one table.
- **Opening an account is no view.** Its answer shows what the administrator has just typed; `AccountOpened` names them.
- **Direct access to the database** leaves no record here, as before.

## Consequences

- Clients of the account API with `ACCOUNT_ADMIN`, and of the transfer API with `TRANSFER_APPROVE` or
  `TRANSFER_REVERSE`, have to send `reason` with every read; the panel, the smoke and load tests do.
- A person's read is no longer a read-only transaction, and a recorded one writes one outbox row.
- No new secret and no new right in Kafka: the services already write, and audit-service reads, the prefixes
  `banking.accounts.` and `banking.transfers.`.
- Tests: `ViewAccountsServiceTest` (the rules, no record and no answer), `AccountControllerTest` (400 without a reason),
  `AccountApiIT` (the event in the outbox, also for a refusal), `StaffViewsE2EIT` from the gateway to the chain.
  In transfer-service `RecordedViewsTest`, `TransferControllerTest`, `ReversalQueueControllerTest` and
  `RecordedViewsIT` hold the same.
