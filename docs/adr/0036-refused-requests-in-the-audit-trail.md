# ADR-0036: Requests refused with 401 or 403 are in the audit trail, and no answer waits for their record

- **Status:** Accepted
- **Date:** 2026-12-27
- **Builds on:** ADR-0011 (hash chain), ADR-0015 (gateway), ADR-0025 (Kafka users), ADR-0035 (refused logins). It makes
  two exceptions: to "no record, no answer" (ADR-0021, ADR-0026) and to the outbox (ADR-0007), both below

## Context

BSY 13(3) counts refused access among the access records to keep for at least five years (`docs/control-mapping.md`).
A refused login has been a record since ADR-0035. A request refused later, because its token is missing or invalid (401)
or its user lacks the role (403), left a number in a metric and nothing that names anybody.

## Decision

### One place: the gateway

Every request from outside passes the gateway, so it sees every refusal: its own, and those of the services behind it.
`RefusedRequestFilter` stands in front of the token check and looks at the status of each answer. The services record
nothing themselves, and a new service is covered on the day it gets a route.

The event is `AccessRefused` on `banking.access.refused.v1`:

| Field | A request with a valid token (`REQUEST`) | Requests without one (`SUMMARY`) |
| --- | --- | --- |
| `actorUserId` | the token's user | `system:refusal-summary` |
| `pathTemplate` | the gateway's route, such as `/api/v1/accounts/**`, or `UNROUTED` | the same |
| `method` | `GET`, `POST`, ..., or `OTHER` for a word HTTP does not define | null |
| `status` | 401 or 403 | 401 or 403 |
| `count` | 1 | how many |
| `firstRefusedAt`, `lastRefusedAt` | when | from when to when |

Never the token, the body, a query, an address or the path as it was sent. A path holds ids, and one nobody routes may
hold anything, a name included. What was asked for exactly can be found by the correlation id in the service's trace, as
long as that is kept.

### Known users one by one, everybody else as a count

A refusal of somebody with a valid token is a record of its own: who it was is the point of it.

A request without a valid token names nobody. What an invalid token says about itself proves nothing, and recording it
would let anybody put an innocent user on record; so it is not read. Without a name one record tells no more than a
count, and one record each would let anybody without a login grow a trail nothing is ever deleted from. So these are
counted, and once a minute there is one event for each path template and status that had any. There are a handful of
templates, so a flood of any size adds a handful of records a minute.

### The count raises an alarm

A flood of requests without a valid token is a sign of brute force or of a scan for tokens, and a count in the trail
wakes nobody. `CorebankGatewayRequestsWithoutToken` fires when one path template has more than 20 a minute for two
minutes. It reads the gateway's own counter, `corebank_gateway_refused_requests_total`, so it does not depend on Kafka
or audit-service. The two older alarms on refusals (ADR-0018) look at all of them together and need a surge or half an
hour; this one is about requests without a token only, is faster, and names the path.

### No answer waits for its record

Staff's reads of the trail and third parties' reads of accounts follow a strict rule: if the record cannot be stored,
there is no answer. **That rule does not hold here, on purpose.** It protects data: without a record nobody gets to see
it. A refusal shows nothing, so holding it back protects nothing. And it would turn the record into a weapon: whoever
sends enough requests to be refused, or waits for Kafka to be away, could make the gateway wait on every one of them,
and with it everybody else's requests. **Keeping records must not become a way to deny the service.**

So the request's thread only puts the refusal into memory, and a thread of its own sends it to Kafka and sends it again
until Kafka takes it, under the same event id, which the audit trail recognises (`processed_events`). What that costs is
bounded and visible:

- **Memory has a limit.** 10,000 refusals of known users wait (`corebank.gateway.refusals.queue-capacity`); what comes
  after that is lost. The counts of the others need no more room however long Kafka is away.
- **A stopping gateway tries for five seconds more** (`shutdown-drain`). What Kafka does not take then is lost, and so is
  what waits in a gateway that is killed.
- **A loss is counted:** `corebank_gateway_refusals_lost_total` and `CorebankGatewayRefusalsLost` (critical, for a day).
  Before that, `CorebankGatewayRefusalsNotRecorded` says for five minutes that Kafka does not take the records. A loss
  at shutdown is an ERROR line with the number; the metric ends with the process.

### Without an outbox, with a Kafka user that can do one thing

Everything else that is published goes through an outbox, in the transaction of the change it is about (ADR-0007). The
gateway has no database and changes nothing, so there is no transaction to join, and a database for this alone would be
one more thing a request depends on. `ArchitectureTest` keeps Kafka and the event contracts inside the one package that
records refusals.

The gateway is also the one service everybody outside can reach. Its Kafka user, `gateway`, may write
`banking.access.refused.v1` and nothing else: no business event, no dead-letter topic; it reads no topic, its own
included, and is in no consumer group. Nobody else may write that topic, since a forged refusal would put an innocent
user on record. `KafkaAccessControlE2EIT` holds all of it.

## Limits

- **Access answered with 404 is not seen here.** Whoever asks for somebody else's account or transfer is told that it
  does not exist (ADR-0012), and the gateway cannot tell that from a wrong id. account-service records these itself, with
  what staff look at (ADR-0037); transfer-service will (the next step of the plan).
- **The route, not the endpoint.** `POST` on `/api/v1/transfers/**` may be an approval or a new transfer.
- **A logged-in user can still add many records,** as many as the rate limits allow (ADR-0015). Each one names them, and
  `CorebankGatewayAuthFailuresHigh` reports it.
- **Only what passes the gateway.** The internal gRPC APIs refuse without a record, and so does a service's own port,
  which only `compose.debug.yml` publishes.
- **429 is not a refused access.** Too many requests are counted by the metrics only.

## Consequences

- The gateway depends on `contracts` and a Kafka producer. It starts and answers without Kafka
  (`RefusedRequestsWithoutKafkaIT`).
- One more secret, `KAFKA_GATEWAY_PASSWORD`, in `.env`, and in the containers of the gateway and of kafka-init.
- Tests: `RefusedRequestsIT` (the gateway's and the services' refusals, no name from a forged token, nothing of the
  path), `RefusedRequestsWithoutKafkaIT`, `RefusalPublisherTest` (the same message again, the limit, the shutdown),
  `RefusalSummariesTest`, the alarms' rule tests, and `RefusedRequestsE2EIT` from the gateway to the chain.
