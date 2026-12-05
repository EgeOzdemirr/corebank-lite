# ADR-0006: Idempotency keys in Redis, with the database as the second guard

- **Status:** Accepted
- **Date:** 2026-12-04

## Context

A client that sends a transfer and gets no answer (timeout, lost connection, gateway restart) cannot know whether the
transfer was recorded or whether money moved. It will send the request again. Without protection the repetition is a
new transfer with a new id, so a new posting id, and account-service's posting idempotency (ADR-0004) cannot see that
it is the same payment: the money moves twice. Approval and rejection have the same problem in a milder form: a
repeated approval of a transfer that is already POSTED gets 409 from the state machine, and the client reads a failure
where there was a success.

## Decision

Every write (`POST /api/v1/transfers`, `.../{id}/approval`, `.../{id}/rejection`) requires an `Idempotency-Key`
header (`[A-Za-z0-9_-]{1,64}`, otherwise 400). The key is scoped by the acting user, so two users cannot collide with
or probe each other's keys. Two independent layers enforce it.

### Layer 1: Redis, in front of the controller

`IdempotencyInterceptor` runs before the controller and after the response. Each key has one record: state, a
fingerprint of the request (SHA-256 of method, path and the body as canonical JSON, so whitespace and field order do
not matter), an **owner token** (a random UUID per request) and, once finished, the stored response.

| Record found when the request arrives | Answer |
| --- | --- |
| none | claim the key (IN_PROGRESS, 60 s lease) and run the request |
| any record with another fingerprint | 422 `IDEMPOTENCY_KEY_REUSED`, nothing runs |
| IN_PROGRESS, same fingerprint | 409 `IDEMPOTENCY_REQUEST_IN_PROGRESS`, `Retry-After: 1` |
| COMPLETED, same fingerprint | the stored status, `Location`, `Content-Type` and body, plus `Idempotent-Replayed: true` |

Claim, complete and release are Lua scripts, each one atomic in Redis. Claim is "GET, else SET with expiry". Complete
and release first check that the record is still IN_PROGRESS **and carries the caller's owner token**; otherwise they
change nothing. That check is what makes an expired lease safe (below).

**What happens to the key after the response:**

| Response | Key |
| --- | --- |
| 2xx, **including 202** (unknown posting outcome, ADR-0005) | stored with the response for 24 h |
| 4xx | stored for 24 h: the same request would be refused the same way |
| 5xx after something was committed | stored for 24 h |
| 5xx with nothing committed | released: the same key may be sent again |

"Nothing committed" is tracked by `CommitTracker`, a Spring `TransactionExecutionListener` that marks the request
when any transaction commits. A 503 because account-service was unreachable before the transfer was recorded releases
the key; a 500 after the transfer row was committed does not.

**Why the 202 is stored and never released.** After an unknown posting outcome the transfer stays APPROVED and the
money may already have moved (ADR-0005). If the key were released, the client's retry would create a second transfer
with a second posting id, and account-service would post it: a double payment. The stored 202 instead points the
client at the existing transfer (`Location`), whose status it can follow with `GET`. The same reasoning covers every
5xx after a commit: once a transfer exists, the key must lead to it, not to a new one.

**Fail closed.** If Redis cannot be reached when the key is claimed (1 s connect and command timeout), the request is
refused with 503 `IDEMPOTENCY_STORE_UNAVAILABLE` and nothing runs. Running without the store would silently turn
replays into 409s or state errors, and approvals and rejections would lose their protection entirely. If Redis fails
after the response was decided, the response stands, the record stays IN_PROGRESS until its lease ends, and an ERROR
line is logged.

### Layer 2: the database, for creation

`transfer.idempotency_key` with a unique index on `(maker_user_id, idempotency_key)`. A second transfer with the same
maker and key fails at insert, in the same transaction as its limit reservation and outbox events, so all of it rolls
back before any posting is attempted. The client gets 409 `IDEMPOTENCY_KEY_ALREADY_USED` with the `Location` of the
first transfer. This layer does not depend on Redis being right: it holds when the lease expired, when Redis lost its
data, or when a bug let a request through.

Approval and rejection need no extra column: the state machine allows one decision per transfer, the row lock
serialises concurrent decisions (ADR-0005), and the posting id is the transfer id, which account-service posts once.

### The lease

An IN_PROGRESS record expires after 60 s, far above the slowest request (5 s posting budget plus account lookups), so a
crashed instance does not block a key for a day. If a request does outlive its lease (a long GC pause, a stuck
thread), a repetition can claim the key and run. Then:

1. The database guard refuses the repetition's transfer (409 `IDEMPOTENCY_KEY_ALREADY_USED`), and that answer is
   stored under the repetition's owner token.
2. When the first request finishes, its complete fails the owner check, so it cannot overwrite the repetition's
   record (WARN line). Without the token it would replace a later record with an older answer, or delete it.

The result is still one transfer and one posting; only the replayed answer differs (409 pointing to the transfer,
instead of the original 201).

## Consequences

- Tests: `TransferIdempotencyIT` (replay with one transfer, posting and reservation; 422 on another body; the stored
  202 after an unknown outcome with no second transfer; key released after a 5xx with nothing recorded and kept after
  a 5xx with a commit; concurrent identical requests, exactly one processed; repeated approval replayed),
  `IdempotencyLeaseExpiryIT` (lease forced to expire: one transfer, the late request cannot overwrite),
  `IdempotencyDatabaseGuardIT` (the service called twice without Redis), `IdempotencyStoreOutageIT` (Redis stopped:
  503, nothing processed), `RedisIdempotencyStoreIT` (the Lua scripts against Redis 8) and `IdempotencyWebTest`.
- Mutation checks: releasing every 5xx regardless of commits fails the "5xx after a commit" test; dropping the
  state and owner check in the complete script fails the lease test, and dropping the owner check alone fails two
  `RedisIdempotencyStoreIT` tests.
- Log lines name the transfer resource and status, never the store key: the key is chosen by the client and its
  pattern allows an IBAN or a TCKN.
- A client must send a new key for a new request, including after fixing a request that got a 4xx.

## Limits

- **The stored response is the full transfer response** (IBANs, beneficiary name) and stays in Redis for 24 h, as a
  second copy of data the `transfer` table already holds. Data is synthetic here. In roadmap week 4 these stored
  responses come under the same encryption and key management as the TCKN and names in the database, and Redis gets
  AUTH and TLS in that same work. Storing only the transfer id and status and reading the transfer back on replay was
  rejected: a repeated request must get its first answer, not the transfer's current state.
- Local Redis runs without AUTH, TLS or persistence. After a Redis restart, replays are gone: a repeated create gets
  the database guard's 409 with the transfer's `Location`, a repeated approval gets the state machine's 409.
- One Redis instance, no replication; Redis down means no transfer writes (fail closed, by decision).
- ~~The acting user comes from `X-Actor-User-Id` until JWT authentication (week 4), so the key scope is only as
  trustworthy as that header.~~ Resolved in week 4: the key is scoped to the subject of the validated access token
  (ADR-0012), and a request refused for its token or role claims no key.
