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
posted right after account-service came back at a new address. JDBC, Kafka, the token request and the trace exporter
resolve through the JVM, whose cache keeps an answer 30 s. They need no change. Redis was wrongly counted among them:
see the next amendment.

`scripts/compose-smoke.sh` recreates the gateway and account-service while placeholders hold their old addresses, then
checks a request through the panel, one through the gateway and a transfer's gRPC posting. Before the change, the
panel answered 502 and the gateway 500 in the same situation.

## Amendment: a running system takes changed scripts on update (2026-12-09)

Kafka ran the stock image with `start-kafka.sh` mounted from the repository. When the access control lists came
(ADR-0025), the script changed but compose's view of the service did not, so `docker compose up -d --wait` on a
running system kept the old broker, without an authorizer, and the new `kafka-init` stopped with exit code 1 and no
reason: `kafka-acls.sh` prints its errors on standard output, which `acls.sh` discarded. A clean start, all that CI
tested, could not show it. The owner found it on their own stack.

- **Scripts go into images.** Kafka and `kafka-init` (`infra/kafka/Dockerfile`: the start, set-up and ACL scripts),
  Redis (`infra/redis/Dockerfile`: its start script) and Keycloak (`infra/keycloak/Dockerfile`: the realm) run small
  images built from the stock ones. With `pull_policy: build` compose builds them on every `up`, from the build cache
  when nothing changed; a changed file makes a new image, and compose recreates exactly the containers that run it.
  The panel, built from source already, gets `pull_policy: build` too, so its nginx template reaches a running stack
  without `--build`. compose's own `configs` were tried first: outside Swarm they are bind mounts, and a changed file
  does not recreate the container. A content hash in a label would need a wrapper around compose.
- **Failures say why.** `acls.sh` and the retention step of `init-kafka.sh` keep the tools' output and print the
  error line when a step fails; a broker without an authorizer gets the command that recreates it.
- **An upgrade is tested.** `scripts/compose-upgrade-smoke.sh` starts an earlier revision with its demo data in the
  same working tree, then runs this revision's `compose-smoke.sh` over the running containers. In the same working
  tree because compose recreates a container whose bind mount comes from another directory, which would hide such a
  fault. CI's "Compose upgrade test" runs it from the pull request's base, or from main before a push. Run from PR 10
  to PR 11 it fails as the owner's stack did; from main to this change it passes, locally and in CI.

The upgrade test found a second fault at once. Recreating Redis gave it a new address, and transfer-service's Redis
client kept calling the old one, now Kafka's, so every transfer write got 503 from the idempotency check (ADR-0006).
Lettuce 7 does not resolve through the JVM, as the first amendment assumed: it depends on Netty's own DNS resolver,
which keeps an answer for its TTL, ten minutes with Docker's DNS. transfer-service and the gateway now build Lettuce's
resolver as Lettuce does, with its cache capped at 5 s (`RedisAddressCacheConfig`;
`corebank.transfer.redis.address-cache-max-time-to-live`, and for the gateway the routes' own
`corebank.gateway.service-addresses.cache-max-time-to-live`). `compose-smoke.sh` now recreates Redis at a new address
too and posts a transfer after it.

In CI the upgrade test then failed where it had passed locally. CI's Docker Compose 2.38.2 rebuilt every service's
image but recreated only the containers whose settings had changed: the gateway, transfer-service, account-service and
audit-service kept running their old images, so the Redis fix above never ran. The logged image ids showed it; the
containers created by `up --build` there carry no `com.docker.compose.image` label, which compose compares to decide
whether an image changed, while Compose 5.8.1 sets it. So the update command is
`docker compose up -d --build --force-recreate --wait` (README): every container starts from this revision's images and
settings whatever compose's version, at the cost of a few seconds and of Kafka's events, which live in its container
(ADR-0025). `compose-smoke.sh` runs exactly that command and fails, naming the containers, when one still runs an
earlier image than its tag. `pull_policy: build` stays: a plain `up -d` on a Compose that compares images still takes a
changed script.

The monitoring back ends keep their settings mounted from `infra/`: they are read at start, which the update command's
recreation covers, and nothing else depends on them.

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

## Amendment: a stopped stack starts with --no-recreate (2026-12-24)

`docker compose stop` keeps Kafka's log in its container, and `docker compose up -d --wait` was said to start it
again. Compose before 2.39 does not always do that: it records the image a build made under the service's name and
looks it up under the image's, so the first start on a machine labels the container with no image, and an update that
changes the image with the earlier one. The next `up` takes the container for outdated and makes a new one, and
Kafka's events are gone. CI runs 2.38.2; its smoke test had passed all the same, because it did not compare the
containers. README now starts a stopped stack with `--no-recreate`, and the test does the same and fails if Kafka's
container is another one. The update command is unchanged: it makes new containers on purpose.

## Amendment: an update stops the containers first (2026-12-24)

Kafka's log is in a volume now (ADR-0025), which changes both commands above:

- **Update:** `docker compose build`, `docker compose stop`, then `docker compose up -d --build --force-recreate --wait`.
  `up --force-recreate` stops Kafka before aml-monitor (tried with Compose 5.8.1), and a transaction left open that way
  (ADR-0028) would now outlive the update. `docker compose stop` stops aml-monitor first. The build before it keeps the
  pause short.
- **Start after a stop:** `docker compose up -d --wait`, without `--no-recreate`. Whether compose keeps the container or
  makes a new one no longer matters to Kafka's data.

`compose-smoke.sh` replaces the containers of Kafka and aml-monitor and checks what is left of Kafka's data
(`scripts/kafka-continuity.sh`), instead of checking that the container is the same.

## Amendment: the update is one script (2026-12-24)

Four commands in a fixed order are easy to run without the one that matters, the stop. `scripts/update-stack.sh` runs them:
`update-env.sh` first with `--with-env`, then build, stop, and `up --force-recreate --wait` with `COREBANK_REVISION`
set. `compose-smoke.sh` starts the system with it and `compose-upgrade-smoke.sh` updates with `--with-env`, README's
command, so CI tests what a developer runs. A failed build stops the script before it has stopped anything.

**Starting after a stop is `docker compose up -d --wait --no-recreate` again.** The amendment above dropped the option
because Kafka's data no longer needs it. aml-monitor does: without `COREBANK_REVISION` in the shell its settings
differ, compose recreates it, and evidence packs name the revision `unknown` (ADR-0034).

## Amendment: one command makes the .env (2026-12-31)

README listed one line per key, more than forty of them, and `update-env.sh` and CI each had a list of their own: a new
key had to be added in five places. `.env.example` is the only list now. `scripts/create-env.sh` makes a `.env` from it with
a random value for every key left empty there, in the form its name asks for (`scripts/env-file.sh`); a kind of secret
nobody described stops it. On a `.env` that exists it runs `update-env.sh`, which adds what is missing the same way and
never replaces a value. CI's `.env` comes from the same script, and `scripts/check-create-env.sh` checks all of it.
