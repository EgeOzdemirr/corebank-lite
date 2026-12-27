# ADR-0037: What staff look at is on record with a reason, and nothing is shown without the record

- **Status:** Accepted
- **Date:** 2026-12-27
- **Builds on:** ADR-0007 (outbox), ADR-0011 (hash chain), ADR-0012 (who sees which account), ADR-0021 and ADR-0026
  ("no record, no answer"), ADR-0036 (refused requests)

## Context

BSY 13(3) asks that every access to sensitive or secret data stays on record for at least five years
(`docs/control-mapping.md`). Reads of the audit trail and third parties' reads of accounts have been records since
ADR-0021 and ADR-0026. An account administrator could still open any customer's account, balance and ledger entries and
leave nothing but a line in a log.

This is about account-service. transfer-service follows by the same rules in the next step of the plan.

## Decision

### Who has to say why

Whoever may see other people's accounts, which is `ACCOUNT_ADMIN`, names a reason with every read: the query parameter
`reason` of `GET /api/v1/accounts`, `/{id}`, `/{id}/balance` and `/{id}/ledger-entries`. Without one, or with one that is
not on the list, the answer is 400 and nothing is read.

| Code | When |
| --- | --- |
| `CUSTOMER_REQUEST` | the customer asked for something, at the counter, on the phone or in writing |
| `TRANSACTION_REVIEW` | a transaction is checked, whether it is about to be decided on or has been |
| `COMPLAINT` | the customer complained |
| `INVESTIGATION` | an incident, a finding or a suspicion is looked into; checks of the system itself use it too |

A code and never free text, which could name a person in a trail nothing is deleted from. The panel asks once per visit
to the page and sends the reason with every page of the list.

Nobody else is asked. A customer sees only their own accounts, and other staff and services see none (an empty list,
ADR-0012); a reason they send is ignored.

### What is recorded

`AccountViewed` on `banking.accounts.viewed.v1`, by way of the outbox:

| Field | |
| --- | --- |
| `actorUserId` | whoever asked, which is also the partition key |
| `resource` | `ACCOUNT_LIST`, `ACCOUNT`, `BALANCE` or `LEDGER_ENTRIES` |
| `outcome` | `SHOWN`, or `REFUSED` |
| `reasonCode` | the reason; null if refused |
| `accountIds` | the accounts on the page that was shown, or the one asked for |

Never an IBAN, a name, an amount or anything else of the answer. For audit-service only; nobody else may read it.

- **Everything an account administrator is shown is a record,** an empty page too.
- **A customer's look at their own accounts is none.** It is no access by the bank, and a record of each would say when
  customers use their bank and little else.
- **A refusal disguised as "not found" is one.** Somebody who asks for an account that is not theirs is told that it does
  not exist (ADR-0012). The gateway cannot tell that from a wrong id (ADR-0036); account-service can. An id that no
  account has is no access to anything and is not recorded.

### No record, no answer

The event is stored in the transaction that reads the data, before the answer, so what cannot be recorded is not shown.
This is the strict rule of ADR-0021 and ADR-0026, and the reason why ADR-0036 leaves it does not hold here: this answer
does show somebody's data. Kafka may be away, since the outbox keeps the event until it is back (ADR-0007).

The "not found" of a refusal is an exception, and it would undo the record with the transaction. `ViewAccountsService`
therefore commits on that one exception (`noRollbackFor`). It changes nothing else, so there is nothing else to undo.

### People and services read through different classes

`ViewAccountsService` serves people and records. `AccountQueryService` and `LedgerQueryService` keep the reads of other
services over gRPC, which show nobody anything themselves: what open-banking-service passes on is recorded there
(ADR-0026). A read added to the HTTP API gets its record by going through the first one.

## Limits

- **The reason is what staff say.** Nothing checks that a customer asked. It makes a lie a record with a name on it, and
  a reviewer can compare the reasons with the work.
- **Nobody is alarmed.** Somebody who opens a thousand accounts leaves a thousand records and wakes nobody.
- **A record does not say what the data was,** only whose and when. The ledger has the entries; a balance at that time
  can be worked out from them.
- **While records cannot be stored, a refused account answers 500 and an unknown one 404.** The difference tells that the
  account exists. The outbox is in the same database as the accounts, so this takes a fault of that one table.
- **Opening an account is no view.** Its answer shows what the administrator has just typed; `AccountOpened` names them.
- **Direct access to the database** leaves no record here, as before.

## Consequences

- Clients of the account API with `ACCOUNT_ADMIN` have to send `reason`; the panel, the smoke and load tests do.
- A person's read of accounts is no longer a read-only transaction, and an administrator's writes one outbox row.
- No new secret and no new right in Kafka: account-service writes and audit-service reads the prefix
  `banking.accounts.`.
- Tests: `ViewAccountsServiceTest` (the rules, no record and no answer), `AccountControllerTest` (400 without a reason),
  `AccountApiIT` (the event in the outbox, also for a refusal), `StaffViewsE2EIT` from the gateway to the chain.
