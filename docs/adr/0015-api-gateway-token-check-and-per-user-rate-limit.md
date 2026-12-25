# ADR-0015: One API gateway checks the token first, then limits requests per user in Redis

- **Status:** Accepted
- **Date:** 2026-12-07

## Context

Clients call account-service (`8080`), transfer-service (`8081`) and audit-service (`8082`) directly. Each service
validates Keycloak access tokens itself (ADR-0012), but nothing limits how many requests a user sends: one client in a
loop can keep a service and its database busy, and transfer writes can be repeated as fast as the network allows. The
roadmap puts a gateway in front of the public APIs: a single address, token validation before routing, and a rate
limit per user.

## Decision

### Routing

`services/gateway` is Spring Cloud Gateway 5.0 (WebFlux, Apache-2.0) on port `8083` (`GATEWAY_PORT`). It routes by
path and passes the path, the body and the `Authorization` header on unchanged:

| Path | Service | Limit |
| --- | --- | --- |
| `POST /api/v1/transfers`, `POST /api/v1/transfers/**` (create, approve or reject a transfer; request, approve or reject a reversal) | transfer-service | transfer-write |
| other `/api/v1/transfers`, `/api/v1/transfers/**` | transfer-service | standard |
| `/api/v1/reversals` (the reversal queue, ADR-0016; nothing below it) | transfer-service | standard |
| `/api/v1/accounts`, `/api/v1/accounts/**` | account-service | standard |
| `/audit/**` | audit-service | standard |

Every other path is refused with 403 `FORBIDDEN`, even with a valid token, so a service's actuator or Swagger UI is
never reachable through the gateway. The gateway also removes `X-Actor-User-Id` (the actor is the token's subject,
ADR-0012) and sets `X-Correlation-Id`: a safe one from the client is kept, otherwise a new one is made, and the id is
returned on every answer, refusals included.

### Token check first

Requests pass two filter stages in a fixed order: Spring Security's filter chain, then the route's filters. The
security chain validates the token against the realm's keys, the issuer, the expiry and `aud` containing `gateway` (a
new audience mapper on the `corebank-cli` client of the realm). A subject that is not a user id or starts with
`system:` (ADR-0008) is refused like an invalid token. Any failure ends the request with 401 `UNAUTHENTICATED` before
a route is chosen.

The gateway does not check roles: what an endpoint needs is the service's business, and the service validates the
token again, with its own audience and roles (ADR-0012). The gateway is an extra layer, not a replacement.

### Rate limit per user

- **Key: the token's subject.** Not the token, so a fresh login does not refill the bucket; not the client IP,
  because many users can share one address (NAT, a branch office) and one user can have many.
- **Token bucket** with Spring Cloud Gateway's own Lua script, run atomically in Redis on Redis's clock, so all
  gateway instances share one bucket per user. The filter is our own (`UserRateLimitFilter`): it answers with 429
  problem details and `Retry-After: 1`, uses our key prefix and logs a Redis failure as WARN (Spring Cloud Gateway's
  `RedisRateLimiter` logs ERROR and has neither).
- **Limits** (`corebank.gateway.rate-limit`): standard 20 requests per second with a burst of 40; transfer writes 5 per
  second with a burst of 10, in a bucket of their own. A refill below one per second is refused at startup, so one
  second in `Retry-After` is always enough. The script reads Redis's clock in whole seconds, so a bucket refills in
  steps of one second: a user may get up to burst + rate requests through when the first ones fall just before a
  second boundary. The tests allow for that step instead of expecting the exact request that is refused.
- **Redis** is the one transfer-service uses (TLS, ACL, ADR-0006). The gateway logs in with its own ACL user
  (`REDIS_GATEWAY_USERNAME`), which may only run the script's commands (`EVAL`, `EVALSHA`, `GET`, `SETEX`, `TIME`) on
  keys under `corebank:gateway:rate-limit:*`. It can neither read nor change idempotency records, and
  transfer-service's user cannot touch the buckets. Buckets expire on their own and are not persisted.

### Why the limit runs after the token check

The key is the subject, and a subject can be trusted only after the token's signature is verified. A limiter in front
of the token check would count requests under whatever subject a forged token names, so anyone could empty another
user's bucket and lock them out. In this order a request with an invalid token never reaches the limiter and leaves
no key in Redis. `GatewayIT.rateLimit_appliesOnlyAfterTokenValidation` shows this: many requests with forged and
wrong-audience tokens naming one user get only 401, Redis has no bucket for that user, and the user's first valid
requests still get the full burst.

### Redis down: the limiter fails open, idempotency fails closed

If Redis does not answer within 250 ms, the request is let through and one WARN line names the limit and the error
type, never the user or the token. Each such request is counted per limit, and an alarm fires when it goes on for two
minutes (`CorebankRateLimitFailingOpen`, ADR-0018). The two Redis uses protect different things:

| | Rate limit (this ADR) | Idempotency store (ADR-0006) |
| --- | --- | --- |
| Protects against | load: too many requests from one user | a payment made twice |
| Without Redis | the services run unprotected from load for a while | a replay would move money again |
| So it | **fails open**: the request passes, WARN | **fails closed**: 503 `IDEMPOTENCY_STORE_UNAVAILABLE` |

A Redis outage must not take the whole public API down with it: reads (balances, transfer status, audit verification)
keep working. Money is not at risk, because transfer writes already need Redis for their idempotency check: while
Redis is down they get 503 from transfer-service whatever the gateway lets through.

## Known limits

- **Requests without a valid token were not rate limited** until the limit per client address (amendment below).
- **Only the gateway reaches the services in docker compose (amended with ADR-0024).** The services sit on an
  internal network, `backend`, that publishes nothing and has no route out (itgc-controls alone has one, on a network
  of its own that nobody else is on; ADR-0033); people reach the gateway, the panel,
  Keycloak and the monitoring UIs on `edge`, and only the gateway (with Keycloak, Prometheus and Jaeger) is on both.
  `scripts/compose-smoke.sh`, a CI job, checks that no service port is published and that the panel's container on
  `edge` reaches the gateway but none of the services. Two ways around it remain, both deliberate and local:
  `compose.debug.yml` publishes the service ports on loopback for debugging, and a service run on the host listens
  on its own ports. Such a call is not rate limited, but it is still protected: every service validates the token,
  its own audience and the roles itself (ADR-0012), and the internal gRPC API needs TLS and transfer-service's token
  (ADR-0013). The end-to-end tests go through the gateway, except one that calls a service directly without a token
  to show the service's own check. A container platform enforces the same rule with network policies.
- The limits are per user and per gateway cluster, not per account or per amount; limits on money are
  transfer-service's daily limits.

## Consequences

- One public address (`8083`) for clients; the service ports are open only to tests, the debug compose file and
  services run on the host.
- A new Redis user and password (`REDIS_GATEWAY_USERNAME`, `REDIS_GATEWAY_PASSWORD`) that `infra/redis/start-redis.sh`
  requires; Redis must be recreated after adding them.
- The realm export gains the `gateway` audience; Keycloak must be restarted to import it.
- Tests: `GatewayIT` (routing, headers, 401/403, 429, buckets per user and per limit, limit after the token check),
  `RedisUnavailableIT` (fail open with a WARN line naming no user), `GatewayRedisAccessControlIT` (the two Redis
  users cannot reach each other's keys), `ArchitectureTest`, `RealmExportE2EIT` (audiences) and `GatewayE2EIT` (all
  three services through the gateway with realm tokens, 401, 429). Every other end-to-end test also goes through a
  gateway with the application's own limits, so a 429 there is a finding and is never retried; the limit test uses a
  second gateway with small buckets and a Redis of its own, since one Redis would share the buckets.

## Amendment: a limit per client address before the token check (2026-12-09)

The limit per user cannot see a request without a valid token, so nothing limited how many of those arrived. Each one
cost a signature check and a 401. A second limit now runs in front of the token check, keyed by the client's address,
not by anything the request claims. That order would be wrong for the limit per user (see above) but is right here:
the key is checked before anything else, and nobody can spend another client's bucket without sending from its
address.

- **Filter** `ClientAddressRateLimitFilter`, a WebFilter right after the correlation id filter and before Spring
  Security's chain, so a refused request still carries `X-Correlation-Id`. Every request counts except the management
  endpoints, which Prometheus and the container platform call all the time. It uses the same token bucket script
  (`TokenBucketLimiter`, formerly `UserRateLimiter`) and the same 429 `RATE_LIMITED` with `Retry-After: 1`. Over the
  limit, a request is refused with 429 even with a valid token, and never reaches a service.
- **Limit** (`corebank.gateway.rate-limit.client-address`): 50 per second with a burst of 100. It is generous because
  one address may carry many staff (an office's NAT), and locally every browser reaches the panel from Docker's one
  bridge address. It is a guard against floods, not a fairness rule; fairness is the limit per user.
- **Who is the client.** The connection's peer, unless it is a trusted proxy
  (`corebank.gateway.client-address.trusted-proxies`, `GATEWAY_TRUSTED_PROXIES`). Then `X-Forwarded-For` is read
  from the right as long as each hop is trusted; the first untrusted hop is the client. Entries left of it were
  written by the client and are ignored, so a client cannot pick a fresh bucket. A hop that is not an IP literal stops
  the walk at the last trusted proxy, and no header value is ever looked up in DNS. Compose trusts only the panel's
  nginx, by host name, looked up again every 5 seconds because a recreated container gets a new address (ADR-0024).
  An unresolved name trusts nothing. The panel replaces the browser's own header with `$remote_addr` rather than
  appending to it. Nothing else is trusted: a client calling the gateway directly is counted under its own address,
  whatever header it sends.
- **IPv6** clients are counted per /64, since one host may use any address of its /64 and would otherwise multiply
  its limit.
- **Personal data (owner's decision K11).** An IP address is personal data. The raw address is used only in the Redis
  key `corebank:gateway:rate-limit:{client-address:<address>}`, which the script expires with its bucket (at most
  four seconds with these limits), and Redis keeps nothing on disk. It is in no log line, metric label or span: the
  fail-open WARN line names the limit and the error type only, and the gateway's server spans carry the URL. Hashing
  the key (a new secret) would add nothing while the key lives for seconds in a Redis that only the gateway's ACL user
  may read.
- **Redis down**: fails open like the user limits, counted under `limit="client-address"`; the existing
  `CorebankRateLimitFailingOpen` alarm covers it.
- **Tests**: `ClientAddressRateLimitIT` (429 instead of 401 over the limit, a valid token does not get past it, a
  bucket per client, a client's own `X-Forwarded-For` entries ignored, management endpoints not counted),
  `ClientAddressResolverTest` and `TrustedProxiesTest` (whose header is believed, no DNS for header values, /64,
  ranges, host names that move), `GatewayRedisAccessControlIT` (the key is the gateway user's) and `RedisUnavailableIT`
  (fails open per limit).
