# ADR-0026: Open banking consents in their own service

- **Status:** Accepted; the section "The database user" is superseded by ADR-0029 (2026-12-18)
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

**The database user: the one the services already share.** (Superseded by ADR-0029: every service now has a role of its
own.) Every service connects to PostgreSQL as the same user (`corebank`, `POSTGRES_USER`), whose password is
`ACCOUNT_DB_PASSWORD`; the other services' `*_DB_PASSWORD` must hold the same value. open-banking-service follows that
arrangement: `OPEN_BANKING_DB_USERNAME=corebank` and `OPEN_BANKING_DB_PASSWORD` set to `ACCOUNT_DB_PASSWORD`'s value. A
new random password would not match the user and the service could not connect. A user per service, each owning only its
database, would be stronger isolation, but it is a change for all six services at once and for the existing data volumes
(owners of existing databases and their tables), not something one new service should start alone; it is left for a
later decision.

**Databases are created on every start, not only on the first.** PostgreSQL's image runs the scripts of its init
directory only when the data volume is empty, so a service with a new database could not start on an existing volume
(the owner's local stack, and CI's Compose upgrade test, which starts the previous revision first). Until now the fix
was `docker compose down -v`, which deletes all local data. Instead a one-shot service, `postgres-databases`, runs
`infra/postgres/create-databases.sh` on every `docker compose up`, before any service starts: it creates each database
of `SERVICE_DATABASES` that is missing, owned by the shared user (by its own role since ADR-0029), and leaves an
existing one as it is without an error. Running it again changes nothing, so it needs no state. Its image contains the
script (`pull_policy: build`), as for Kafka and Redis, so a changed script is never missed. Should the services get
users of their own, this service would create them too. The end-to-end tests run the same script from PostgreSQL's init
directory of their fresh container.

## Consequences

- A new service database is one more name in `SERVICE_DATABASES` and in `.env`; nobody has to delete data for it.
- `open-banking-service` uses the three shared technical libraries: `libs/outbox` for its events, `libs/jobs` for the
  monitoring of its relay and cleanup (ADR-0018), and none of `libs/crypto`, since it stores nothing personal.
- The consent model is tested without Spring (every transition and rule), its storage and its event against real
  PostgreSQL and Kafka, and its Kafka rights in the end-to-end tests (`KafkaAccessControlE2EIT`).
- Until the next step nothing creates or changes a consent outside the tests; the service runs, migrates its database,
  relays an empty outbox and reports its health and metrics.
- The shared database user remains a known limit: a fault in one service's credentials exposes every service's
  database. (Closed by ADR-0029.)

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

### 2026-12-10: account information under a consent

**The reads.** A third party (`OB_TPP`) reads what a customer consented to with `ACCOUNT_INFORMATION`, through the
gateway's open-banking route:

| Request | Endpoint |
| --- | --- |
| the consent's accounts that are still the customer's and open | `GET /api/v1/open-banking/consents/{id}/accounts` |
| an account's current balance | `GET .../consents/{id}/accounts/{accountId}/balance` |
| an account's ledger lines, newest first | `GET .../consents/{id}/accounts/{accountId}/transactions?page&size` |

`page` starts at 0; `size` is 1 to 100 (default 20). Amounts are decimal strings with two fraction digits and a
currency.

**Every read checks again, in this order.** The step before promised it (above); every read now does it:

1. The consent exists and was asked for by this third party, else 404 `CONSENT_NOT_FOUND`.
2. Its scopes include `ACCOUNT_INFORMATION`, else 403 `CONSENT_SCOPE_MISSING`.
3. It is `AUTHORISED` and its validity has not passed, else 403 `CONSENT_NOT_VALID`. The read does not wait for the
   expiry job: a consent past `validUntil` is refused at once.
4. The account is one of the consent's, else 404 `ACCOUNT_NOT_FOUND`, even if it is the customer's.
5. account-service, asked now, says it is the customer's and open, else 409 `CONSENT_ACCOUNT_NOT_AVAILABLE`; if
   account-service does not answer, 503.

**An account no longer available is left out; the consent stays.** A closed account, or one that is no longer the
customer's, is refused with 409 and left out of the account list; the consent and its other accounts keep working, and
no event is published, because nothing about the consent changed. Ending the consent for one closed account would
take away the reads the customer still wants for the others; the customer can revoke it.

**Data kept to a minimum.** The account list carries the account id, the IBAN and the currency; balances and
transactions carry ids, amounts, posting types, directions and times. No answer carries a TCKN or the holder's name:
the third party knows its customer, and the name is personal data it does not need. A transaction shows nothing of
the other account of the transfer. The IBAN is in the account list alone: never stored here, never in a log line, a
metric or a span (the application's `Iban` masks itself in text, and URLs carry only ids). Nothing account-service
answers is stored.

**account-service's reads.** A new gRPC service, `corebank.ledger.v1.AccountInformationService`, has
`GetAccountBalance` and `ListAccountEntries` for customer accounts only (a funding account is NOT_FOUND like an unknown
one). Its methods need `ACCOUNT_LOOKUP`, which only open-banking-service has; transfer-service's `LEDGER_POSTING` does
not reach them (ADR-0013). A service of its own keeps the posting API apart from the reading one; neither returns the
holder's name or TCKN.

**The access record.** KVKK asks who read what under which consent. Until 2026-12-26 every read left one log line and a
count; since then it is an event in the audit trail (the amendment of that day, below). The counter
`corebank.openbanking.reads` is tagged by resource and outcome only.

**Known limits.** The checks are made at each request, not held across a page and the next: a page read just before a
closing is still served. Paging is by offset, so lines posted between two page reads shift the pages.

### 2026-12-10: payment initiation, transfer-service's side and its trust boundary

**What this step adds.** open-banking-service will relay payments that third parties initiate and customers authorise
(the next step stores them and asks the customer). This step builds what transfer-service needs for that and
decides where the trust between the two services ends.

**A payment becomes an ordinary transfer of the customer.** transfer-service serves a second gRPC API,
`corebank.transfers.v1.PaymentInitiationService`, on port 9091 (TLS with a certificate of the development PKI,
`transfer-service.crt`, ADR-0013). `InitiatePayment` creates the transfer through the same use case as the customer
API: the maker is the customer's user id (the subject of the login that authorised the payment), the customer id is
the one whose account is debited, the channel is `OPEN_BANKING`, and ownership, the single and daily limits and
maker-checker apply exactly as for any transfer. The payment id is the idempotency key: a repeated call returns the
transfer it created, as it is now, before any check runs again (the first call may itself have used up the daily
limit); the same id for a different payment is refused with ALREADY_EXISTS `PAYMENT_ID_CONFLICT`. A rule's refusal is
a definite rejection with its code in `google.rpc.ErrorInfo` (for example `DAILY_LIMIT_EXCEEDED`); UNAVAILABLE and
INTERNAL leave the outcome unknown, and the caller asks again with the same payment id. `GetPaymentTransfer` returns a
transfer's status and failure code, only for a transfer this caller initiated; any other is NOT_FOUND. The customer
API refuses the `OPEN_BANKING` channel with 400 `CHANNEL_NOT_ALLOWED`, so monitoring can rely on it.

**The trust boundary.** The customer authorises a payment in open-banking-service with their own login; their token
never reaches transfer-service. transfer-service accepts "this customer authorised this payment" on
open-banking-service's word, proven only by that service's account token with the realm role `PAYMENT_INITIATION`.
That is a real delegation of trust, and it is bounded by these compensating controls:

1. **transfer-service checks the debtor account itself.** It asks account-service whether the account belongs to the
   customer named in the request and is open, as for the customer API; a foreign account is refused with
   PERMISSION_DENIED `SOURCE_ACCOUNT_NOT_OWNED` before anything is recorded (`InitiatePaymentServiceTest`,
   `PaymentInitiationGrpcIT`). open-banking-service cannot debit an account by naming it.
2. **The relaying service is recorded apart from the maker.** The maker stays the customer, so segregation-of-duties
   rules keep comparing people, and the envelope's actor of the payment's events is the customer too. The service
   that relayed the authorisation is the client its token was issued to (`azp`), stored as `initiating_client` on the
   transfer (migration V13, allowed only with `OPEN_BANKING`) and published as the optional field
   `initiatingClientId` of every transfer event (ADR-0001: additive and optional within v1; null for a customer's own
   request). audit-service keeps whole messages, so the audit trail shows it next to the maker; the audit viewer
   does not mask it, since it names a service, not a person.
3. **`PAYMENT_INITIATION` opens two methods and nothing else.** transfer-service's gRPC rules give the role
   `InitiatePayment` and `GetPaymentTransfer`; every other call, health and reflection included, and any method added
   later, is refused until a rule names it. The HTTP API refuses any token carrying the role with 403, even one given
   a person's role by mistake, so open-banking-service cannot list, read, approve or create transfers there. Its
   other role, `ACCOUNT_LOOKUP`, reaches account-service's lookups and reads only (ADR-0013).

**If open-banking-service were taken over.** An attacker with its service account could initiate transfers from any
customer's open account to any account, as that customer, within that customer's limits: transfer-service would
check ownership against the customer id the attacker names, which the attacker can choose. What the attacker could
not do: move money between accounts of different customers without naming the owner, exceed the single and daily
limits, skip a checker above the approval threshold, approve, reject or reverse anything, read transfers, post to the
ledger directly, or hide their path: every such transfer carries `initiatingClientId=open-banking-service` and
channel `OPEN_BANKING`, so monitoring (P4) can watch that channel, and revoking the client's secret or the role in
Keycloak stops it within a token's lifetime. That residual risk is accepted for P1 and is the reason for the controls
above.

**Why not token exchange.** The alternative (b) was to forward the customer's own authority: open-banking-service
exchanges the customer's token for one with the audience transfer-service (OAuth 2.0 Token Exchange, RFC 8693), and
transfer-service checks the customer's signature-backed identity instead of the service's word. It would close the
gap above, since a stolen service account could no longer name any customer. It was not chosen (a) for P1 because:
the customer's authorisation happens at open-banking-service's API and may be followed by an unknown outcome and a
retry from a job, long after the customer's token has expired, so the exchanged token would have to be stored or
refreshed, which is a long-lived credential of the customer in a third service; the realm would have to allow
open-banking-service to exchange every customer's token for transfer-service (Keycloak 26's standard token exchange,
enabled per client and limited by audience), a broad permission of its own; and transfer-service would then accept
customer tokens on its internal path as well as on its HTTP API, with different audiences and lifetimes. The controls
above bound the delegation instead. Token exchange stays the next step if the residual risk is no longer acceptable,
together with a signed authorisation record that transfer-service could verify.

**Known limits.** open-banking-service's token does not yet name transfer-service as an audience and nothing calls the
API yet; the next step adds the audience, the payments and their events (done: next amendment). The relayed
payment's correlation id comes from the caller's `x-correlation-id` metadata, checked like the HTTP header.

### 2026-12-13: payment initiation, open-banking-service's side

**API.** Through the gateway, like the consent API:

| Who | Call | What |
|---|---|---|
| `OB_TPP` | `POST /api/v1/open-banking/payments` (header `Idempotency-Key`, 1 to 64 of `A-Z a-z 0-9 _ -`) | `consentId`, `debtorAccountId`, `creditorIban`, `creditorName`, `amount {amount, currency}`; 201 with the payment RECEIVED, 200 with the same payment for a repeated key |
| `OB_TPP` | `GET /api/v1/open-banking/payments/{id}` | the payment and, once AUTHORISED, its transfer's status and failure code as transfer-service reports them at that moment |
| `CUSTOMER` | `GET /api/v1/open-banking/customer/payments`, `.../{id}` | the customer's payments, with the payee while it is kept |
| `CUSTOMER` | `POST .../{id}/authorisation`, `POST .../{id}/rejection` | the customer's answer |

The third party names neither the customer (it is the consent's) nor itself (it is the token's `azp`); it never gets
the payee back. Another party's payment answers 404, as one that does not exist.

**Statuses.** RECEIVED, then REJECTED (the customer), EXPIRED (nobody answered within the authorisation window, the
consents' 15 minutes) or AUTHORISING (the customer authorised; transfer-service is being asked). AUTHORISING ends as
AUTHORISED with the transfer's id, or FAILED with transfer-service's refusal code (`DAILY_LIMIT_EXCEEDED`,
`SOURCE_ACCOUNT_NOT_OWNED`, ...). An AUTHORISED payment says only that the transfer exists: whether it is waiting for a
checker, posted, failed or reversed is transfer-service's, read live on the third party's every read and never
copied.

**Checks.** At the request: the consent is the third party's (else 404), authorised, valid and with the
`PAYMENT_INITIATION` scope (else 403), and names the debtor account (else 409 `PAYMENT_ACCOUNT_NOT_AVAILABLE`). At
the authorisation, in this order: the payment is the customer's and still RECEIVED within its window (409
`PAYMENT_STATE_CONFLICT` otherwise); its consent is still authorised and valid with the scope (403: a revoked consent
stops its payments too); account-service reports the debtor account as an open account of the customer (409). Only
then is the authorisation stored, with the customer's login (the token's `sub`), and transfer-service asked outside
any database transaction with the payment's id as its idempotency key. transfer-service then checks ownership,
limits and maker-checker itself (previous amendment).

**Idempotency.** `(third party, Idempotency-Key)` names one payment (a unique constraint; a concurrent duplicate
reads the winner). A repeat with the same request returns that payment as it is now, even after it ended; the same
key with another request is 409 `IDEMPOTENCY_KEY_REUSED`. Once the payee is erased, a repeat is compared by the rest
of the request and still returns the payment: it never moves money a second time.

**Unknown outcomes and recovery.** A definite refusal is only a refusal status (`INVALID_ARGUMENT`, `NOT_FOUND`,
`FAILED_PRECONDITION`, `PERMISSION_DENIED`, `ALREADY_EXISTS`) carrying transfer-service's own `ErrorInfo` whose code is
not about this service's token. Anything else (a deadline, UNAVAILABLE, INTERNAL, a proxy's status, a refused token)
leaves the payment AUTHORISING and the customer gets 200 with that status. The expiry job (`system:consent-expiry`,
one ShedLock lock) asks again, with the same payment id, about payments AUTHORISING for longer than
`corebank.payments.transfer-recovery-after` (1 minute; above the 5-second call deadline); transfer-service answers
with the transfer it may already have created. One batch per run, so an unavailable transfer-service only delays
the next run. Of two paths storing an answer, the second finds the payment no longer AUTHORISING and stores nothing.
The same job expires RECEIVED payments past their window.

**Events.** `PaymentInitiated` (`banking.payments.initiated.v1`) when the transfer exists, and `PaymentClosed`
(`banking.payments.closed.v1`, reason REJECTED, EXPIRED or FAILED with the code, and the previous status), through the
outbox in the same transaction as the change, keyed by the debtor account like the transfer's events. Identifiers
only: payment, consent, third party, customer, debtor account and transfer; never the payee or the amount, which the
transfer's own events carry. The actor is the customer for the customer's answers and for an outcome stored during the
customer's request, and `system:consent-expiry` for an expiry and for an outcome the job recovered. The correlation
id of the authorisation request is sent to transfer-service as `x-correlation-id`, so the transfer's events and
`PaymentInitiated` share it.

**Personal data.** The payee's IBAN and name are encrypted with `libs/crypto` under `OPEN_BANKING_PII_KEYS`, bound
to their column and the payment's id (ADR-0014), shown only to the customer, and set to NULL when the payment is
final (the transfer keeps them); check constraints refuse a final payment that still holds them. The payee's IBAN is
a valid Turkish IBAN (`TR`, 24 digits, ISO 7064 check); it is a domain value of its own (`CreditorIban`), while the
IBANs account-service reports stay the application's `Iban`: the plan's move of `Iban` into the domain was not needed.

**Known limits.** Single, domestic (TRY to Turkish IBANs as transfer-service accepts), immediate payments only: no
standing orders, bulk or future-dated payments, no cancellation after authorisation (the transfer's reversal is a
staff process). No third-party registry or eIDAS certificates: a third party is a Keycloak client with `OB_TPP`. The
transfer of a recovered payment carries the job's correlation id, not the customer's request's.

### 2026-12-26: every read is an event in the audit trail

**Why.** The mapping to BDDK's rules (docs/control-mapping.md) brought up that access to customers' data has to stay on
record for at least five years (BSY 13(3)), and a log line had no such rule. This replaces the decision of 2026-12-10 to
keep reads out of the audit chain, because they are many and change nothing.

**The event.** `AccountInformationRead` on `banking.consents.account-information-read.v1`, for every read, answered or
refused: the third party (also the envelope's actor), the consent, which is the reason it may read, the customer who
gave it, the resource (`ACCOUNTS`, `BALANCE`, `TRANSACTIONS`), the accounts, and the outcome (`SERVED` or the error
code). Never an IBAN, a name or an amount. The account list names the accounts it showed. A read under a consent the
third party does not have names no customer. The key is the consent, the one id every read has.

**No record, no answer.** The event is stored in the outbox after the data was read and before the answer is given. If
it cannot be stored, the third party gets a 500 and none of the data. The other way round, an answer can be on record
and lost on its way: the record then says more than happened, never less. The log line is gone; the event replaces it.

**One event per read, not a summary per hour** (the owner's decision). A summary would need a store of its own until the
hour ends, and could not say which read happened when. The price is a chain that grows with the third parties' polling.
Their requests are limited at the gateway (ADR-0015), and one chain appended about 2 300 records per second in the
measurement of ADR-0011.

**Not covered.** Requests refused before the use case are not in the trail: no valid token or role (401, 403), or a
malformed id or page (400). None of them reads anything.
