# ADR-0026: Open banking consents in their own service

- **Status:** Accepted
- **Date:** 2026-12-10

## Context

Open banking lets a customer allow a third party provider (TPP) to read some of the customer's accounts or to initiate
payments from them, for a limited time. The bank keeps a record of that consent, checks it on every call of the
third party, and lets the customer withdraw it. Week 6 of the roadmap builds this in steps: this ADR covers the first
step, the service and its consent model with the event it publishes; the consent API, the third party's Keycloak
client, the gateway route and the expiry job follow in the next step.

Transaction monitoring (P4) needs to know when a third party gained access to which accounts: a transfer initiated
through a third party shortly after a new consent is a known fraud pattern.

## Decision

**A service of its own, `open-banking-service`.** Consents are not accounts and not transfers: they have their own life
cycle, their own clients (third parties) and, later, their own scaling needs. The service has its own database
(`corebank_open_banking`), follows the layers of the other services (CLAUDE.md) and is checked by the same ArchUnit
rules. Until its API arrives it serves only its management port, 8095 (ADR-0018), like notification-service.

**The consent's life.** A consent is received with its scopes (`ACCOUNT_INFORMATION`, `PAYMENT_INITIATION`), its
accounts (at least one, none twice) and how long it stays valid. Then:

| From | To | When |
| --- | --- | --- |
| `RECEIVED` | `AUTHORISED` | the customer agrees within the authorisation window |
| `RECEIVED` | `REJECTED` | the customer refuses |
| `RECEIVED` | `EXPIRED` | the authorisation window passes without an answer |
| `AUTHORISED` | `REVOKED` | the customer withdraws it |
| `AUTHORISED` | `EXPIRED` | its validity ends |

`REJECTED`, `REVOKED` and `EXPIRED` are final: nothing changes them again. The authorisation window
(`corebank.consents.authorisation-window`, 15 minutes) and the longest validity a third party may ask for
(`corebank.consents.maximum-validity`, 90 days) come from configuration; the service does not start with a missing,
non-positive or inconsistent value. A consent must stay valid beyond its authorisation window, so an authorised consent
is never born expired. Every change is stored with a version, and an update from an outdated version is refused, so
two answers of the customer cannot both be stored.

**Identifiers only.** A consent holds the customer's id, the accounts' ids and the third party's client id; no name, no
IBAN, no TCKN. The service therefore has no field encryption (ADR-0014): there is nothing personal to encrypt, and the
outbox stores its messages as plain UTF-8 (`OutboxPayloadCodec`, the library's column keeps its name).

**`ConsentGranted` on `banking.consents.granted.v1`.** When a customer authorises a consent, the service writes
`ConsentGranted` to its outbox in the same transaction (ADR-0007, `libs/outbox`): consent id, customer id, third party,
scopes, account ids, validity and the time of the grant, in the usual envelope; identifiers only. The rule that the
partition key is the account id does not fit: one consent covers several accounts. **The partition key is the
customer id**, so a customer's consent events stay in order within their topic. (This sentence first promised that a
revocation would never overtake its grant; it cannot, since closings go to a topic of their own: see the amendment of
2026-12-10.) One event per account was considered and rejected: the consent is one decision, and splitting it would
make a consumer reassemble it. audit-service keeps the topic in its trail like every catalog topic; the service's
Kafka user may write only `banking.consents.` topics (ADR-0025).

**The database user: the one the services already share.** Every service connects to PostgreSQL as the same user
(`corebank`, `POSTGRES_USER`), whose password is `ACCOUNT_DB_PASSWORD`; the other services' `*_DB_PASSWORD` must hold
the same value. open-banking-service follows that arrangement: `OPEN_BANKING_DB_USERNAME=corebank` and
`OPEN_BANKING_DB_PASSWORD` set to `ACCOUNT_DB_PASSWORD`'s value. A new random password would not match the user and the
service could not connect. A user per service, each owning only its database, would be stronger isolation, but it is a
change for all six services at once and for the existing data volumes (owners of existing databases and their tables),
not something one new service should start alone; it is left for a later decision.

**Databases are created on every start, not only on the first.** PostgreSQL's image runs the scripts of its init
directory only when the data volume is empty, so a service with a new database could not start on an existing volume
(the owner's local stack, and CI's Compose upgrade test, which starts the previous revision first). Until now the fix
was `docker compose down -v`, which deletes all local data. Instead a one-shot service, `postgres-databases`, runs
`infra/postgres/create-databases.sh` on every `docker compose up`, before any service starts: it creates each database
of `SERVICE_DATABASES` that is missing, owned by the shared user, and leaves an existing one as it is without an error.
Running it again changes nothing, so it needs no state. Its image contains the script (`pull_policy: build`), as for
Kafka and Redis, so a changed script is never missed. Should the services get users of their own, this service would
create them too. The end-to-end tests run the same script from PostgreSQL's init directory of their fresh container.

## Consequences

- A new service database is one more name in `SERVICE_DATABASES` and in `.env`; nobody has to delete data for it.
- `open-banking-service` uses the three shared technical libraries: `libs/outbox` for its events, `libs/jobs` for the
  monitoring of its relay and cleanup (ADR-0018), and none of `libs/crypto`, since it stores nothing personal.
- The consent model is tested without Spring (every transition and rule), its storage and its event against real
  PostgreSQL and Kafka, and its Kafka rights in the end-to-end tests (`KafkaAccessControlE2EIT`).
- Until the next step nothing creates or changes a consent outside the tests; the service runs, migrates its database,
  relays an empty outbox and reports its health and metrics.
- The shared database user remains a known limit: a fault in one service's credentials exposes every service's
  database.

## Amendments

### 2026-12-10: the consent API, the closing of consents and their expiry

**The API, behind the gateway.** open-banking-service serves its consent API on port 8084, reached only through the
gateway's route `/api/v1/open-banking/**` with the standard rate limit (ADR-0015); its management port stays 8095.
Tokens are checked by `libs/security` with the audience `open-banking-service`.

| Caller | Request | Endpoint |
| --- | --- | --- |
| third party (`OB_TPP`) | ask a customer for a consent | `POST /api/v1/open-banking/consents` |
| third party (`OB_TPP`) | read a consent it asked for | `GET /api/v1/open-banking/consents/{id}` |
| customer (`customer_id`) | list the consents asked of them, newest first (at most 100) | `GET /api/v1/open-banking/customer/consents` |
| customer (`customer_id`) | read one | `GET /api/v1/open-banking/customer/consents/{id}` |
| customer (`customer_id`) | authorise, reject, revoke | `POST .../customer/consents/{id}/authorisation`, `/rejection`, `/revocation` |

The third party is the client its token was issued to (`azp`), never a value of the body; the realm has one synthetic
third party, the confidential client `demo-tpp` with the realm role `OB_TPP`, whose tokens name the gateway and
open-banking-service. The customer is the token's `customer_id`. A consent of another customer, or asked for by another
third party, answers 404 like one that does not exist. A state that forbids the answer (revoking a received consent,
answering a final one) and a consent changed by a concurrent request answer 409; an invalid request 400. Staff have no
endpoint here.

**The third party names the customer and the accounts; the customer's authorisation is checked.** The third party
sends the customer's id and the accounts' ids, which it learned from the customer. Nothing is granted by that: the
consent waits as `RECEIVED`, and the third party learns nothing about the accounts from the answer. When the customer
authorises, open-banking-service asks account-service's `GetCustomerAccount` for every account (ADR-0013, with its own
lookup-only token): each must exist, belong to this customer and be open, or the authorisation is refused with 409
`CONSENT_ACCOUNT_NOT_AVAILABLE`, which names neither the account nor the reason. The answer's IBAN is neither stored nor
logged. If account-service does not answer, nothing changes and the customer gets 503. The lookups run before the
short database transaction that stores the answer and writes the event.

**Every closing is published: one `ConsentClosed` with a reason.** Under KVKK the record must show not only that a
customer gave a consent but also when and by whom it ended, so rejections, revocations and expiries are all events,
written to the outbox in the transaction of the change and kept by audit-service like every catalog topic.
`ConsentClosed` on `banking.consents.closed.v1` carries the consent id, customer id, third party, `reason`
(`REJECTED`, `REVOKED`, `EXPIRED`), `previousStatus` (`RECEIVED` or `AUTHORISED`) and `closedAt`; identifiers only, keyed
by the customer like `ConsentGranted`. One event for all closings was chosen over one per transition: for every
consumer the fact is the same, the third party's access has ended or will never begin, and P4 and the audit trail
react to it the same way whatever the cause; the reason tells them apart where it matters. Three contracts and three
topics would make every consumer subscribe to all of them to learn that access ended, and the cause is already a
value, not a different shape of data. `previousStatus` says whether the third party ever had access: an expired
`RECEIVED` consent never granted anything, an expired `AUTHORISED` one did until `closedAt`.

**The actor is a customer's id or the expiry job.** The use case names the actor of each event: the customer's id
(`customer_id`) for the customer's own answers, `system:consent-expiry` for the job (ADR-0008). The third party's
request publishes nothing, since nothing is granted. The request's correlation id comes from the gateway's
`X-Correlation-Id` (ADR-0019), checked like in the other services; the job's events get one each.

**Order between the two topics.** Kafka keeps order within one partition of one topic. A consent's grant and its
closing are on two topics, so a consumer may see the closing first. Consumers order a consent's events by `grantedAt`
and `closedAt`, and treat a closing as final even if its grant arrives later. The earlier sentence of this ADR that
promised the opposite is corrected above.

**The expiry job.** `ConsentExpiryJob` closes consents whose time is up: received ones past their authorisation window,
authorised ones past their validity. It runs every minute (`corebank.consents.expiry.interval`, first run after
`initial-delay`), once per cluster under a ShedLock lock in the service's database (migration V2, `lock-at-most-for`
5 minutes), reads `batch-size` (100) due consents at a time, earliest deadline first, and expires each in its own
transaction. A consent the customer answered meanwhile is left to that answer, and the run counts it. The job is
monitored like the others (`consent-expiry` stale after 10 minutes, ADR-0018).

**For the next step: every account information read checks again.** A consent says what the customer allowed at the
time; it does not keep the accounts as they were. An account may be closed, or no longer the customer's, after the
grant. The account information reads of the next step must therefore check on every read that the consent is
`AUTHORISED` and not past its validity, and ask account-service again that each account still belongs to the customer
and is open; a consent is never a cached permission.

**Known limits.** A third party may ask in the name of any customer id. The customer sees the request and nothing is
granted without their answer, but a third party could fill a customer's list; the gateway's per-client limits and the
list's cap of 100 bound it, and third party registration and its checks (eIDAS certificates, a directory) are outside
P1. There is one synthetic third party.
