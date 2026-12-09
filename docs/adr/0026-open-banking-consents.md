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
customer id**, so all consent events of a customer stay in order (a revocation never overtakes its grant once those
events exist). One event per account was considered and rejected: the consent is one decision, and splitting it would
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
