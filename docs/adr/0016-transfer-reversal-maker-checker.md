# ADR-0016: A transfer is reversed only through a maker-checker request with a fixed reason code

- **Status:** Accepted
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
  the aggregate cannot see the others, so the request locks the transfer's row and checks, and the partial unique
  index `transfer_reversal_active_ux` stays the last guard. A rejected reversal (by a checker or by the ledger) can
  be followed by a new request. account-service still refuses a second reversal of the same posting (ADR-0009).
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
  Recovery is a second round of the existing `posting-recovery` job, under the same ShedLock lock, with the same
  grace, backoff and attempt limit and the same system actor `system:posting-recovery`; its events carry the
  correlation id of the reversal request. After the last attempt the reversal goes to the review queue
  (`RECOVERY_EXHAUSTED`). The job's lock must now outlast a batch of transfers and a batch of reversals (checked at
  startup).
- **`POSTING_ALREADY_REVERSED`** (the ledger reversed the transfer's posting under another reversal id) cannot
  happen while one reversal per transfer is active, so it points to a bug or a reversal made outside
  transfer-service. Like `POSTING_ID_CONFLICT`, it is logged as ERROR, the reversal goes to the review queue
  (`reversal_review`) and stays APPROVED, and it is never retried; the transfer stays POSTED until a person has
  checked the ledger.
- A **definite refusal** by account-service (for example `INSUFFICIENT_FUNDS` because the beneficiary no longer holds
  the money) rejects the reversal with that code; the checker who approved it stays recorded.
- There is **no automatic expiry** of a pending reversal request; it waits until a checker decides (known limit
  below).

### HTTP API

All under `/api/v1/transfers/{transferId}/reversals`; the three writes need an `Idempotency-Key` with the same
rules as the transfer writes (ADR-0006), and the gateway counts them in its transfer-write limit (ADR-0015).

| Endpoint | Role | Answer |
| --- | --- | --- |
| `POST` with `{"reasonCode": ...}` | `TRANSFER_REVERSE` | 201 + Location, PENDING_APPROVAL (like the creation of a transfer) |
| `POST /{reversalId}/approval` | `TRANSFER_APPROVE` | 200 when POSTED or REJECTED by the ledger; 202 while the posting outcome is unknown |
| `POST /{reversalId}/rejection` | `TRANSFER_APPROVE` | 200, REJECTED with `REJECTED_BY_CHECKER` |
| `GET /{reversalId}` | reviewers only | 200 for `TRANSFER_APPROVE` or `TRANSFER_REVERSE`; 404 for everyone else |

`GET /api/v1/reversals` is the reversal queue across all transfers: newest first, optionally of one `status`, in
pages (`page` from 0, `size` 1-100, default 20). It answers `TRANSFER_APPROVE` or `TRANSFER_REVERSE` and refuses
everyone else with 403: unlike a single reversal, whose 404 must not reveal that one exists, the queue's path reveals
nothing about a customer's transfer, so the usual refusal is enough.

A reversal of another transfer than the one in the path is not found (404). Like a transfer, the database guards the
idempotency key a second time: a key that already created a reversal answers 409 with the Location of that reversal,
before any other rule is checked.

### Who may read a reversal

Only reviewers. The reason code, `FRAUD_SUSPECTED` above all, and the staff ids of requester and checker are never
shown to the customer: a customer must not be able to notice that the bank suspects fraud. This is the tipping-off
principle, the same logic as MASAK's ban on telling a customer about a suspicious transaction report. The customer
sees only that the transfer is REVERSED.

### What the holders are told

notification-service consumes `banking.transfers.reversed.v1` in its existing group and tells both holders that the
money moved back: the sender that it was returned to their account (`TRANSFER_REVERSAL_CREDITED`, e-mail), the
beneficiary that it was taken back from theirs (`TRANSFER_REVERSAL_DEBITED`, e-mail and SMS, like every message about
money leaving an account). The texts carry the masked IBANs, the amount and the transfer id, nothing else. The reason
code and the staff ids are not even read: the outcome a reversal becomes in notification-service has no field for
them, so no template can show them by mistake. Requests, approvals and rejections are internal decisions that move
no money, so they are not notified; a customer must not learn that a reversal was considered.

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
  a second request for the same transfer. `CorebankReversalAwaitingApproval` fires once the oldest request has waited
  24 hours (ADR-0018); the review queue's `POSTING_ALREADY_REVERSED` cases fire `CorebankReviewQueueGrowing`.
- The 30-day window is counted from the posting, not from the business day; the reversal only depends on time.

## Consequences

- transfer-service gains the `domain.reversal` package and the `REVERSAL_WINDOW_CLOSED`,
  `TRANSFER_NOT_REVERSIBLE`, `REQUESTER_CANNOT_DECIDE_REVERSAL`, `ORIGINAL_CHECKER_CANNOT_DECIDE_REVERSAL`,
  `INVALID_REVERSAL_TRANSITION`, `REVERSAL_ALREADY_ACTIVE` and `REVERSAL_NOT_FOUND` error codes.
- Migration V9 adds `transfer_reversal` (no personal data of its own: accounts, IBANs and beneficiary are read from
  the transfer's encrypted row), `reversal_posting_recovery` and `reversal_review`. The window is
  `corebank.transfer.reversal.window` (30 days).
- transfer-service now calls `ReverseTransfer` (ADR-0009) with the reversal id as reversal posting id and the transfer
  id as original posting id.
- `kafka-init` creates the four topics; an existing local setup needs `docker compose up -d` once.
- notification-service migration V2 allows the two reversal templates in `notification.template`.
- The queue and the transfer list (migration V12 adds their indexes on `requested_at` and on status with
  `requested_at`) are read by the management panel (ADR-0020); the gateway routes `/api/v1/reversals` with the standard
  limit.

## Tests

- `TransferReversalTest`: request only for POSTED transfers (a REVERSED one is refused), the window's last instant
  and the first instant after it, both segregation-of-duties rules for approving and rejecting, rejection by a
  checker and by the ledger, posting, every invalid step, restore.
- `ReversalValuesTest`: the state machine, the five reason codes matching the contract, rejection codes, the window.
- `DomainExceptionCodesTest`: the new error codes and categories.
- `EventSchemaConformanceTest`: all four contracts, a checker on a request, a missing or unknown reason code, free
  text instead of a rejection code, a missing posting id, missing transfer details and unknown fields.
- `ReversalServicesTest` (fakes): request rules (unknown, not posted, window, one active, a new request after a
  checker's or the ledger's rejection, a reused key), every ledger outcome, both segregation-of-duties rules, a
  reversal of another transfer, reviewers-only reads, the daily limit kept.
- `RecoverUnknownReversalsServiceTest`: retry with the same id as `system:posting-recovery`, the grace, a refusal,
  the backoff, and the review queue once the attempts are used up (`RECOVERY_EXHAUSTED`).
- `ReversalControllerTest`: 201 + Location on request, 200/202 on approval, roles, reason code validation,
  idempotency key and replay, error mapping, 409 with Location for a reused key.
- `ReversalFlowIT` (PostgreSQL, gRPC): the full lifecycle, all events against their contracts, the one-active index
  including a new request after a rejection, two parallel requests, ledger refusal, `POSTING_ALREADY_REVERSED`,
  reviewers-only reads. `ReversalRecoveryJobIT`: the job's reversal round.
- `GatewayIT.reversalWrites_countAgainstTheTransferWriteLimitOnly`: the three writes fill the transfer-write bucket
  and never the standard one.
- notification-service: `TransferOutcomeReaderTest` reads a `FRAUD_SUSPECTED` reversal built from the contract
  classes, and no message rendered from it contains the reason code or any staff id (turned red by a mutation that
  reads the reversal as a failure with the reason as its code); `NotificationTemplateTest`,
  `NotifyTransferOutcomeServiceTest`, and `NotificationIT` (rows per holder and channel, no reason or staff id in the
  rows or the log).
- `ReversalE2EIT` (the whole system, through the gateway): an approved reversal moves the money back, is audited as
  requested, approved and reversed with the right actors, and notifies both holders; a rejected one leaves the transfer
  POSTED and a new request is accepted; the customer reading a reversal gets exactly the 404 of a reversal that does not
  exist, not a 403; the requester deciding their own reversal gets 403 (the realm gives no one both roles, so the domain
  rule is covered by `TransferReversalTest` and `ReversalServicesTest`); the transfer's checker gets 422
  `ORIGINAL_CHECKER_CANNOT_DECIDE_REVERSAL`; a customer cannot request a reversal; a pending reversal is in checker2's
  queue through the gateway, a customer gets 403 there, and the transfer list holds a customer's own transfer and
  not another customer's; no log holds the personal data.
- The lists: `ListingServicesTest` (fakes: newest first, the status filter, a customer's own transfers only, paging
  totals, no reversals for a non-reviewer), `TransferControllerTest` and `ReversalQueueControllerTest` (parameters,
  defaults, 400 for an invalid page or size, 401, 403), `ListingIT` (PostgreSQL: the optional filters of both queries,
  newest first, a customer's pages), and `GatewayIT.routesTheListsWithTheirQueryUnchanged`.
