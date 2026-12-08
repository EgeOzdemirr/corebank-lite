# ADR-0024: The services run in docker compose, built from source inside Docker

- **Status:** Accepted
- **Date:** 2026-12-09

## Context

Until now docker compose ran only the infrastructure (PostgreSQL, Redis, Kafka, Keycloak, Prometheus, Grafana,
Jaeger, the panel), and the five services ran on the host with `./mvnw spring-boot:run`, one terminal each, with a
JDK on the host. The project guide asks for the whole system with one command. The end-to-end tests already run the
services as containers, built from their jars with `services/<name>/Dockerfile` (CLAUDE.md, "Tests").

Running the services in the compose network changes three addresses that assumed the host: Prometheus scraped the
management ports through `host.docker.internal`, the panel's nginx forwarded to the gateway the same way, and a token
names Keycloak as the browser reaches it, `http://localhost:8180`, which inside a container is the container itself.

## Decision

**One command, only Docker on the host.** `docker compose up -d --build --wait` builds and starts everything and
returns once every service is healthy. The root `Dockerfile` builds the services from source: a `build` stage runs
Maven once for all five (`package`, without tests and quality gates, which CI runs) with the local Maven repository
in a BuildKit cache mount, so dependencies and Maven itself are downloaded once; a `runtime` stage holds the runtime
lines; and one target per service adds its ports and copies its jar. `.dockerignore` lets only the Maven wrapper,
the poms and the modules' sources into the build context, never `target/`, `.env`, `infra/tls/generated` or `.git`.

**The runtime lines live in two places and a check keeps them equal.** The end-to-end tests keep building
`services/<name>/Dockerfile` from the jar Maven has just built, so they test exactly that jar and need no second
Maven run inside Docker. `scripts/check-service-images.sh` (CI, "Documentation checks") fails when a service's
Dockerfile, apart from its jar's `COPY`, differs from the root's `runtime` stage followed by the service's stage.
Both images therefore run the same base image, user, settings and entry point.

**Each service gets only its own secrets.** The services list their variables one by one instead of reading `.env`
with `env_file`, so a service never sees another's keys or passwords; a missing key stops `docker compose up` with
the variable's name. Shared, non-secret settings (Kafka, Jaeger, sampling, the token issuer) come from YAML anchors.
The development certificates reach the services through two volumes that `certs-init` fills on every start: the CA
certificate for transfer-service and the gateway, and account-service's gRPC certificate and key for account-service
only, readable by the services' user (uid 10001, group 0) and nobody else.

**Addresses inside the network.** The services reach the infrastructure by service name: PostgreSQL, Redis (TLS; its
certificate already names `redis`), Kafka on its existing in-network listener `kafka:29092`, Jaeger at
`jaeger:4318`, and account-service's gRPC API at `account-service:9090` (its certificate already names it).
Prometheus scrapes `<service>:<management port>`, and the panel forwards to `gateway:8083`. Keycloak keeps
`KC_HOSTNAME=http://localhost:8180`, so every token names that issuer however it was requested, and the services
check it; they fetch the realm's keys from `http://keycloak:8080` (`KEYCLOAK_JWK_SET_URI`), and transfer-service asks
for its own token there (`KEYCLOAK_TOKEN_URI`). The issuer is a value to compare, never an address the services call,
which is how the end-to-end tests already ran.

**Health decides the order.** Each service has a compose health check on its management port's readiness group,
`/actuator/health/readiness`, with `curl` from the runtime image. gRPC health would need a service token (ADR-0013), so
the probes use HTTP. `depends_on` with `service_healthy` starts a service only once what it calls is ready:
PostgreSQL, Kafka's topics (kafka-init), Keycloak and the certificates first; then account-service, audit-service
and notification-service; transfer-service after account-service and Redis; the gateway after the three APIs; the
panel after the gateway.

**Ports and networks.** The services listen on their usual ports inside their containers. Only the gateway's port
(8083) is published, on the host's loopback interface like the infrastructure's ports; the services and their
management ports are on the internal `backend` network, which publishes nothing (ADR-0015, amended).
`compose.debug.yml` publishes the service APIs and the gRPC port on loopback for debugging. Docker publishes no port
of a container whose networks are all internal, so PostgreSQL, Redis and Kafka, kept on loopback as developer tools,
join a second network, `infrastructure-ports`, that holds nothing else.

**A service can still run from the IDE.** Stop it in compose (`docker compose stop transfer-service`) and run it on
the host as before: it reads `.env` and reaches the infrastructure on the loopback ports. The gateway reaches a
service on the host through `host.docker.internal` once its address is set in `.env`
(`TRANSFER_SERVICE_URI=http://host.docker.internal:8081`, then `docker compose up -d gateway`). Prometheus does not
scrape a service on the host: its management port listens on the host's loopback interface only.

## Consequences

- One command runs the whole system on any machine with Docker; the first build downloads Maven's dependencies once,
  later builds reuse the cache.
- Running everything takes more memory than before (five JVMs in containers); each JVM sizes its heap from the
  container's limit (`-XX:MaxRAMPercentage=75`); with no limit set, that is the Docker VM's memory.
- A change of runtime lines needs both Dockerfiles; CI names the service whose lines differ.
- The compose build skips tests and quality gates; an image built locally is not a verified build, CI's is.

## Amendment: a recreated container is found at its new address (2026-12-09)

A container that compose recreates (a rebuild, a change of networks, `docker compose up -d <service>`) may get a new
address while its callers keep running. Docker's DNS answers with a ten-minute TTL, and two callers kept the old
address:

- **The gateway** answered 500 until its cache expired: Reactor Netty's resolver keeps an answer for its TTL.
  `ServiceAddressConfig` now caps that at `corebank.gateway.service-addresses.cache-max-time-to-live` (5 s).
- **The panel's nginx** answered 502 until it restarted: a host name written into `proxy_pass` is resolved once, at
  start-up. It now resolves the gateway's name per request through Docker's DNS (`resolver`, `PANEL_DNS_RESOLVER`,
  default `127.0.0.11`, answers kept 5 s), with the address in a variable.

The other calls between containers were checked too. transfer-service's gRPC channel to account-service resolves the
name again when its connection fails (grpc-java's DNS resolver, through the JVM's cache of 30 s), and a transfer
posted right after account-service came back at a new address. JDBC, Kafka, Redis (Lettuce), the token request and
the trace exporter resolve through the JVM, whose cache keeps an answer 30 s. They need no change.

`scripts/compose-smoke.sh` recreates the gateway and account-service while placeholders hold their old addresses, then
checks a request through the panel, one through the gateway and a transfer's gRPC posting. Before the change, the
panel answered 502 and the gateway 500 in the same situation.

## Known limits

- The gateway fetches Keycloak's keys with its own client, which keeps Keycloak's address for Docker's TTL. The keys
  themselves are cached, so only a new signing key published within ten minutes of recreating Keycloak would wait.
- Compose runs one instance of each service, with no replicas, rolling updates or resource limits; those belong to a
  container platform.
- A service run on the host is not scraped by Prometheus, and the gateway reaches it only after its address is set.
- account-service from the IDE also needs transfer-service on the host (or its gRPC target changed), because
  transfer-service in compose calls `account-service:9090`; transfer-service from the IDE reaches account-service's
  gRPC port only with `compose.debug.yml`.

## Tests

- `scripts/check-service-images.sh` runs in CI's "Documentation checks" job and fails, naming the service and the
  differing lines, when the root `Dockerfile` and a service's own Dockerfile drift apart.
- The end-to-end tests keep building `services/<name>/Dockerfile` from the jars and run the whole system as before.
- Before this change was merged it was checked locally from a clean clone: `docker compose up -d --build --wait`,
  a login to the panel and an approval through it, the five services up in Grafana, and one transfer's trace in
  Jaeger.
- CI's "Compose smoke test" job runs `scripts/compose-smoke.sh` on every change: one command from a generated `.env`,
  everything healthy, a token request through the gateway, no service port published, the edge network cut off from
  the services, and the panel's settings. Its images are built with the Maven repository of the dependencies job as
  the named build context `maven-seed` (`compose.ci.yml`, an empty stage of the root `Dockerfile` otherwise), so it
  downloads nothing from Maven Central (ADR-0017).
