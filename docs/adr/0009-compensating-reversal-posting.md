# ADR-0009: A transfer is reversed by a compensating posting, at most once

- **Status:** Accepted
- **Date:** 2026-12-04

## Context

The transfer state machine has a REVERSED status (ADR-0005), and ledger rows are never changed (ADR-0002): money
that moved can only be moved back by a new posting. The roadmap needs that mechanism in account-service before
transfer-service can offer reversals.

Two questions come first:

1. **Does anything trigger a reversal automatically?** A transfer is one atomic posting in account-service, so there
   is no half-finished saga to compensate. An unknown posting outcome is resolved forward: the posting is repeated
   with the same posting id until the outcome is definite (ADR-0005, posting recovery). Reversing on doubt would be
   wrong, because the money may not have moved.
2. **What stops a transfer from being reversed twice?** Two reversal requests with different ids, for example two
   operators or a retry that made up a new id, would otherwise move the money back twice.

## Decision

**No automatic trigger.** In roadmap week 3 account-service only gets the mechanism. A reversal is a business
decision. The API for it, with maker-checker approval, the transfer-service side (APPROVED/POSTED -> REVERSED) and the
`TransferReversed` event contract come in week 4.

**`ReverseTransfer` gRPC call** in `LedgerService` (a backward-compatible addition to `corebank.ledger.v1`):

- The request has `reversal_posting_id` (new id chosen by the caller) and `original_posting_id`.
- The reversal is a new posting of type `REVERSAL` with the opposite lines of the transfer: same accounts and amounts,
  directions swapped. The original posting stays as it is. Its header names the original in
  `posting.reverses_posting_id` (V7).
- Only `TRANSFER` postings are reversible: an opening deposit or a reversal is not (`POSTING_NOT_REVERSIBLE`).
- **Idempotent on the reversal id**, like `PostTransfer`: a repeated call returns the original result with
  `already_posted = true`.
- **At most one reversal per posting**, enforced in the database by `UNIQUE (reverses_posting_id)`. A check constraint
  ties `posting_type = 'REVERSAL'` to a non-null `reverses_posting_id` that is not the posting itself. The claim insert
  uses `ON CONFLICT DO NOTHING` without a target, so a concurrent second reversal waits for the first and then finds
  the posting reversed. Afterwards the service tells the two cases apart:
  - The reversal id exists with the same movement: a retry.
  - The reversal id exists with a different movement: `POSTING_ID_CONFLICT`.
  - The reversal id does not exist, but the original is reversed: `POSTING_ALREADY_REVERSED`.
- **Same rules as any posting:** both accounts must be active and customer accounts, and the reversal never overdraws.
  If the credited account no longer holds the money, the reversal is a definite rejection (`INSUFFICIENT_FUNDS`) and
  leaves no trace. Recovering money that was already spent is a manual, legal process outside the ledger.

Errors, added to the table in ADR-0004:

| Cause | gRPC status | `ErrorInfo.reason` | Outcome for the caller |
| --- | --- | --- | --- |
| Original posting unknown (`PostingNotFoundException`) | `NOT_FOUND` | `POSTING_NOT_FOUND` | Definite rejection |
| Original is not a transfer (`PostingNotReversibleException`) | `FAILED_PRECONDITION` | `POSTING_NOT_REVERSIBLE` | Definite rejection |
| Reversal id equals the original id (`InvalidPostingException`) | `FAILED_PRECONDITION` | `INVALID_POSTING` | Definite rejection |
| Original already reversed under another id (`PostingAlreadyReversedException`) | `ALREADY_EXISTS` | `POSTING_ALREADY_REVERSED` | Definite: the money was moved back once, by the other reversal. transfer-service does not treat it as a rejection: the reversal stays `APPROVED` and goes to the review queue (ADR-0016) |

## Consequences

- The ledger keeps the full history: transfer and reversal are both visible in an account's ledger entries, as
  `TRANSFER` and `REVERSAL` lines.
- account-service publishes no posting events at all. transfer-service calls `ReverseTransfer` for an approved
  reversal and publishes `TransferReversed` and the other reversal events (ADR-0016).
- A reversal reserves nothing back on transfer-service's daily limit; ADR-0005 already decided that REVERSED keeps its
  usage.

## Tests

- `PostingReversalTest`: opposite lines, only transfers are reversible, no self-reversal, the reversed posting is part
  of "same movement".
- `ReverseTransferServiceTest` (fakes): reversal, retry, second reversal, id conflict, unknown posting, reversal of a
  reversal, insufficient funds.
- `ReverseTransferGrpcIT` (PostgreSQL, in-process gRPC): balances restored with the original kept, retry, eight
  concurrent reversals with different ids of which exactly one succeeds, every documented rejection, and an
  overdrawing reversal leaving no trace.
- `LedgerIntegrityIT`: the database constraints on their own, without the application.
