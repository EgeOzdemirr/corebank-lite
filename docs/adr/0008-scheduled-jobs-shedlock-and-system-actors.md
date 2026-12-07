# ADR-0008: Scheduled jobs run once per cluster under ShedLock and act as named system actors

- **Status:** Accepted
- **Date:** 2026-12-04

## Context

A transfer above the approval threshold must be decided within the Istanbul business day of its request (ADR-0005).
Until now it expired only when a checker acted on it later. A transfer nobody looks at stays PENDING_APPROVAL for
good, its amount stays reserved against the daily limit, and no `TransferFailed` event ever tells audit or the
monitoring component (P4) that it ended.

A job that closes such transfers raises two questions that later jobs (posting recovery, PR 4) share:

1. Several instances of transfer-service run the same schedule. A job that changes state must run on one of them.
2. The event envelope requires an `actorUserId`, but no user caused the expiry. The value must be recognisable as the
   system and must never be confused with, or forged by, a user.

## Decision

**Approval expiry job.** `ApprovalExpiryJob` runs at 00:05 Europe/Istanbul every day
(`corebank.transfer.jobs.approval-expiry.cron`, zone = the business zone). It reads PENDING_APPROVAL transfers whose
stored `business_day` is before today, oldest first, in batches of 100, and expires each one in its own short
transaction under the row lock (`TransferRecorder.expireIfOverdue`). The domain checks again under the lock: a
checker who decided in the meantime wins and the job changes nothing. The expiry is the same as the request-triggered
one: FAILED/`APPROVAL_EXPIRED`, no checker, limit given back. The request-triggered expiry stays, so a checker acting
between midnight and the job still gets 409 `APPROVAL_EXPIRED`.

**One run per cluster with ShedLock** (7.11.0, Apache-2.0): `@SchedulerLock` around the job method, the JDBC
provider on the service's own database (table `shedlock`, migration V4), lock times from the database clock
(`usingDbTime()`). `lockAtMostFor` is 10 minutes (a crashed instance releases the job after that) and
`lockAtLeastFor` 1 minute (an instance whose clock is slightly behind does not run the day's job again right after).

Rejected alternative: a PostgreSQL advisory lock (`pg_try_advisory_lock`). It is tied to a database session, so the
job would have to hold one pooled connection for its whole run while its own transactions use others; it leaves no
visible record of who ran when; and it has no "at least for", so a fast run can be repeated by a slower instance. The
outbox relay needs neither: its rows are claimed with `SKIP LOCKED` (ADR-0007).

**System actors.** User ids never start with the reserved prefix `system:`; values with it name the system:

- `SystemActor.APPROVAL_EXPIRY` publishes as `system:approval-expiry`, `SystemActor.POSTING_RECOVERY` (ADR-0005,
  added in PR 4) as `system:posting-recovery`. Later jobs add their own entries.
- `UserId` rejects `system:` ids, so a request can never make its events look like the system's work. Since week 4
  the acting user is the subject of the validated access token, and a token whose subject starts with `system:` is
  refused with 401 (ADR-0012); the `X-Actor-User-Id` header this rule first guarded is ignored.
- Work that runs neither in a request nor as a named system actor is attributed to `system:unattributed` (previously
  the bare `system`).
- A system actor is never a checker: `checkerUserId` stays null for expiries.
- The job runs each expiry under the **correlation id of the request that created the transfer**, stored in the new
  column `transfer.correlation_id`; audit and P4 can follow one transfer from request to expiry. Transfers stored
  before V4 have none and get a fresh one.

The envelope schema's `actorUserId` description documents the prefix; the schema itself is unchanged (any non-empty
string), so this is not a breaking change.

**Posting recovery** (ADR-0005) uses the same mechanism: `@SchedulerLock(name = "posting-recovery")`, every 30 s,
`lockAtMostFor` 5 minutes, which startup checks against a full batch of posting budgets. It needs no `lockAtLeastFor`:
a second run right after the first finds nothing due, because every transfer it tried is settled or waits for its
backoff. Two instances posting the same transfer would still be safe (same posting id), the lock only spares
account-service the duplicate load.

## Consequences

- A missed run (every instance down at 00:05) is caught up by the next one, which expires everything older than
  today; a request-triggered expiry still covers the gap.
- An unexpected error on one transfer ends the run; Spring's scheduler logs it at ERROR (ids only, no personal data)
  and the remaining transfers wait for the next run or a checker's request. Every run is a metric; a job whose latest
  run failed, or that has not succeeded within its limit, raises an alarm (ADR-0018).
- If the stored `business_day` and the calendar ever disagree (for example after a business zone change), a full batch
  that expires nothing ends the run instead of looping.
- account-service still uses the bare `system` fallback; it has no work outside requests yet and adopts the prefix when
  it gets some.

## Tests

- `ExpireOverdueApprovalsServiceTest`: expiry, limit back, system actor and correlation id, same-day and decided
  transfers left alone, batching, the loop guard.
- `ApprovalExpiryJobIT` (PostgreSQL, through the ShedLock proxy): expiry with the system actor and the original
  correlation id in the outbox event; nothing happens while another instance holds the lock; a finished run keeps its
  lock for a minute. Removing `@SchedulerLock` turns two of them red.
- `UserIdTest`, `RequestContextHeaderFilterTest`, `TransferControllerTest`: `system:` ids are refused or anonymous.
