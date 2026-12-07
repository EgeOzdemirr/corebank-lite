# ADR-0016: A transfer is reversed only through a maker-checker request with a fixed reason code

- **Status:** Accepted (contracts and domain; persistence, API, posting and recovery follow in the next step)
- **Date:** 2026-12-07

## Context

account-service can move a transfer's money back with a compensating `REVERSAL` posting, at most once per posting
(ADR-0009). Nothing calls it yet: a reversal is a business decision, and moving money back is as sensitive as moving
it in the first place. transfer-service needs the rules for who may ask, who may decide, what is published, and what a
reversal may and may not do.

## Decision

### What a reversal is

- **Full amount only.** A reversal moves the transfer's whole amount back from the target to the source account.
  There are no partial reversals: a wrong amount is corrected by reversing the transfer and making a new one.
- **Only a POSTED transfer** can be reversed (`TRANSFER_NOT_REVERSIBLE` otherwise). A transfer that is still under
  way, has failed, or is already REVERSED cannot be; there is no reversal of a reversal.
- **Within 30 days of the posting**, configurable; the last instant still counts. Later requests are refused with
  `REVERSAL_WINDOW_CLOSED`. Older cases are a manual, legal process, like money the beneficiary already spent
  (ADR-0009).
- **One active reversal per transfer.** A transfer has at most one reversal in PENDING_APPROVAL or APPROVED at a time;
  the aggregate cannot see the others, so the database enforces it (next step). A rejected reversal can be followed
  by a new request. account-service still refuses a second reversal of the same posting (ADR-0009).
- **The daily limit is not given back.** A REVERSED transfer still counts against its source account's daily limit
  (ADR-0005), so reversing and repeating a transfer cannot be used to exceed the limit.

### Who asks, who decides

- **Always maker-checker**, whatever the amount. The requester holds `TRANSFER_REVERSE`, the checker
  `TRANSFER_APPROVE`; the realm never gives one person both (ADR-0012).
- **The checker is neither the requester** (`REQUESTER_CANNOT_DECIDE_REVERSAL`) **nor the checker of the reversed
  transfer** (`ORIGINAL_CHECKER_CANNOT_DECIDE_REVERSAL`): nobody approves both a payment and its undoing. Both rules
  apply to approving and to rejecting. Below the approval threshold the transfer had no checker, so only the
  requester is excluded.
- **A fixed reason code**, never free text, so no personal data travels with a reversal and P4 can count reversals per
  reason: `DUPLICATE_TRANSFER`, `WRONG_AMOUNT`, `WRONG_BENEFICIARY`, `FRAUD_SUSPECTED`, `CUSTOMER_REQUEST`.

### Lifecycle

`TransferReversal` is its own aggregate with its own state machine:

```
PENDING_APPROVAL --approve--> APPROVED --compensating posting--> POSTED      (transfer: POSTED -> REVERSED)
       |                          |
       +--reject (checker)--------+--definite refusal by the ledger--> REJECTED   (transfer stays POSTED)
```

- An **unknown posting outcome** leaves the reversal APPROVED: the client gets 202, and recovery posts it again with
  the same reversal id, which is also the posting id, so the ledger recognises a repeat (ADR-0005, ADR-0009).
- A **definite refusal** by account-service (for example `INSUFFICIENT_FUNDS` because the beneficiary no longer holds
  the money) rejects the reversal with that code; the checker who approved it stays recorded.
- There is **no automatic expiry** of a pending reversal request; it waits until a checker decides (known limit
  below).

### Events

Four contracts, each on its own topic, all with the reversed transfer's `sourceAccountId` as partition key so a
transfer's reversal events follow its own events in order:

| Event | Topic | When |
| --- | --- | --- |
| `TransferReversalRequested` | `banking.transfers.reversal-requested.v1` | a reversal is requested; `reversalCheckerUserId` is null |
| `TransferReversalApproved` | `banking.transfers.reversal-approved.v1` | a checker approved; recorded even if the posting outcome is unknown |
| `TransferReversalRejected` | `banking.transfers.reversal-rejected.v1` | `rejectionCode` `REJECTED_BY_CHECKER` or the ledger's definite refusal |
| `TransferReversed` | `banking.transfers.reversed.v1` | the compensating posting is in the ledger; `postingId` equals `reversalId` |

Every reversal event carries the transfer's details unchanged (both accounts, IBANs, beneficiary, amount, channel,
and the transfer's own `makerUserId` and `checkerUserId`) plus `reversalId`, `reasonCode`, `reversalRequesterUserId`
and `reversalCheckerUserId`. P4 thus sees both maker-checker pairs. audit-service records all four without a change,
because it follows the event catalog (ADR-0010, ADR-0011).

## Known limits

- A reversal request that nobody decides stays pending; there is no expiry job. It is visible to reviewers and blocks
  a second request for the same transfer.
- notification-service does not yet notify the two holders of a reversal (planned for week 5).
- The 30-day window is counted from the posting, not from the business day; the reversal only depends on time.

## Consequences

- transfer-service gains the `domain.reversal` package and the `REVERSAL_WINDOW_CLOSED`,
  `TRANSFER_NOT_REVERSIBLE`, `REQUESTER_CANNOT_DECIDE_REVERSAL`, `ORIGINAL_CHECKER_CANNOT_DECIDE_REVERSAL` and
  `INVALID_REVERSAL_TRANSITION` error codes.
- The next step adds the reversal table (with the one-active-reversal constraint), the outbox mapping, the endpoints
  (request, approve, reject; each needs an `Idempotency-Key` with the same rules as the transfer write endpoints, and
  the gateway counts them in its transfer-write limit), the `ReverseTransfer` gRPC call and recovery.
- `kafka-init` creates the four topics; an existing local setup needs `docker compose up -d` once.

## Tests

- `TransferReversalTest`: request only for POSTED transfers (a REVERSED one is refused), the window's last instant
  and the first instant after it, both segregation-of-duties rules for approving and rejecting, rejection by a
  checker and by the ledger, posting, every invalid step, restore.
- `ReversalValuesTest`: the state machine, the five reason codes matching the contract, rejection codes, the window.
- `DomainExceptionCodesTest`: the new error codes and categories.
- `EventSchemaConformanceTest`: all four contracts, a checker on a request, a missing or unknown reason code, free
  text instead of a rejection code, a missing posting id, missing transfer details and unknown fields.
