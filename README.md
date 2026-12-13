# corebank-lite

[![CI](https://github.com/EgeOzdemirr/corebank-lite/actions/workflows/ci.yml/badge.svg?branch=main)](https://github.com/EgeOzdemirr/corebank-lite/actions/workflows/ci.yml)
[![Quality gate](https://sonarcloud.io/api/project_badges/measure?project=EgeOzdemirr_corebank-lite&metric=alert_status)](https://sonarcloud.io/summary/new_code?id=EgeOzdemirr_corebank-lite)

A bank must never lose or invent money. Every transfer has to be booked twice (debit and credit) and balance to
zero, two concurrent requests must not overwrite each other's balance, every business change has to leave an auditable
event behind, and a later compliance component has to be able to read those events without anyone rewriting the
producers. **corebank-lite** is a small core banking system built around those guarantees: Spring Boot
microservices with a double-entry ledger, optimistic locking, a transactional outbox and versioned event contracts
designed from the first week for a transaction monitoring component that will live in the same repository.

> **No personal data is processed.** All names, TCKNs and IBANs are synthetic. TCKNs and IBANs satisfy their check
> digit algorithms but are generated at random, and IBANs use the unassigned bank code `99999`.

## Architecture

```mermaid
flowchart LR
    client([Client]) -->|REST| gateway[gateway<br/><i>week 4</i>]
    staff([Staff]) --> panel[frontend/panel<br/>Angular on nginx]
    panel -->|/api, /audit| gateway
    keycloak -. PKCE login .-> panel
    gateway --> account[account-service]
    gateway --> transfer[transfer-service]
    gateway --> customer[customer-service]
    gateway --> audit
    gateway --> openBanking
    transfer -. gRPC .-> account
    openBanking -. gRPC lookups .-> account
    openBanking -. gRPC payment initiation .-> transfer
    keycloak[Keycloak<br/>realm corebank] -. JWT .-> gateway

    account --> accountDb[(PostgreSQL<br/>account, ledger_entry,<br/>outbox_event)]
    transfer --> transferDb[(PostgreSQL<br/>transfer, daily usage,<br/>outbox_event)]
    accountDb -->|outbox relay| kafka{{Kafka KRaft<br/>banking.*.v1 topics}}
    transferDb -->|outbox relay| kafka

    kafka --> audit[audit-service]
    audit --> auditDb[(PostgreSQL<br/>audit_record hash chain,<br/>processed_events)]
    kafka --> notification[notification-service]
    notification --> notificationDb[(PostgreSQL<br/>notification,<br/>processed_events)]
    openBanking[open-banking-service] --> openBankingDb[(PostgreSQL<br/>consent, payment,<br/>outbox_event)]
    openBankingDb -->|outbox relay| kafka
    kafka -. own consumer group .-> aml[services/aml-monitor<br/><i>reserved for P4</i>]
    generator[tools/synthetic-generator<br/><i>reserved for P4</i>] -.-> aml

    contracts[[contracts<br/>JSON Schema + DTOs]] -.- account
    contracts -.- aml
    grpcContracts[[contracts-grpc<br/>.proto + stubs]] -.- account
    grpcContracts -.- transfer
```

| Module | State | Responsibility |
| --- | --- | --- |
| `contracts` | done | Versioned event schemas (JSON Schema) and generated DTOs, shared with `aml-monitor` |
| `contracts-grpc` | done | Versioned `.proto` of the internal ledger, account information and payment initiation APIs and generated gRPC stubs |
| `libs/crypto` | done | Field encryption, keyed hashes and key loading (ADR-0014), shared by account-, transfer- and audit-service; JDK and Tink only (ADR-0001) |
| `libs/consumers` | done | Kafka consumers that wait and retry when Kafka refuses them instead of stopping, and a metric per consumer that the alarm `CorebankConsumerNotConsuming` reads (ADR-0010, ADR-0018), shared by the services that consume events (ADR-0001) |
| `libs/jobs` | done | Metrics of scheduled jobs: runs, outcomes, last success and failure, staleness limit (ADR-0018), shared by the services that run scheduled jobs (ADR-0001) |
| `libs/security` | done | Access tokens of the servlet services: token rules and decoder, realm roles, 401/403 problem details, management chain, service account token for internal gRPC (ADR-0012, ADR-0013) |
| `libs/outbox` | done | The transactional outbox writer and its relay to Kafka, in order per partition key, with cleanup and backlog metric (ADR-0007), shared by the services that publish events (ADR-0001) |
| `services/account-service` | done | Account opening, double-entry ledger, balances, transactional outbox and its relay to Kafka, internal gRPC posting API |
| `services/transfer-service` | in progress | Transfers, state machine, maker-checker, limits, idempotency keys, posting via gRPC, outbox relay to Kafka, daily approval expiry, recovery of unknown posting outcomes, reversals with maker-checker |
| `services/customer-service` | skeleton | Customers, KYC status, synthetic TCKN validation |
| `services/gateway` | done | Single entry point: routing, rate limits per client address and per user in Redis, token check |
| `services/audit-service` | done | Append-only, hash-chained audit trail of every event, chain verification endpoint, dead-letter topic |
| `services/notification-service` | done | Notifies both account holders of posted, failed and reversed transfers by simulated e-mail and SMS; no HTTP API |
| `services/open-banking-service` | implemented | Customers' consents for third party providers: the consent API for third parties and customers, ownership checked with account-service at authorisation, expiry job, granted and closed consents published, account information (accounts, balances, transactions) checked again against the consent and account-service on every read, and payment initiation: payments the customer authorises become transfers through transfer-service's payment initiation API, followed live, with the payee encrypted and erased once final (ADR-0026) |
| `frontend/panel` | in progress | Management panel for staff: Angular on unprivileged nginx, PKCE login, gateway on its own origin (ADR-0022) |
| `services/aml-monitor` | reserved | Transaction monitoring and IT general controls (P4); added later, consumes `contracts` |
| `tools/synthetic-generator` | reserved | Synthetic event generator so `aml-monitor` can run without P1 (P4) |

## Run it

Prerequisites: Docker with Compose, and `openssl` for the keys. A JDK 21 is needed only to run the tests or a service
outside Docker; `curl` and `jq` only for the API examples below.

### Start everything

Create `.env` from the example and generate every key and password it leaves empty. Each line adds its key only if
`.env` has no value for it yet, so running the lines again never replaces one:

```bash
[ -f .env ] || cp .env.example .env
grep -q "^ACCOUNT_DB_PASSWORD=." .env || echo "ACCOUNT_DB_PASSWORD=$(openssl rand -hex 24)" >> .env
grep -q "^TRANSFER_DB_PASSWORD=." .env || echo "TRANSFER_DB_PASSWORD=$(grep '^ACCOUNT_DB_PASSWORD=.' .env | tail -n 1 | cut -d= -f2-)" >> .env
grep -q "^AUDIT_DB_PASSWORD=." .env || echo "AUDIT_DB_PASSWORD=$(grep '^ACCOUNT_DB_PASSWORD=.' .env | tail -n 1 | cut -d= -f2-)" >> .env
grep -q "^NOTIFICATION_DB_PASSWORD=." .env || echo "NOTIFICATION_DB_PASSWORD=$(grep '^ACCOUNT_DB_PASSWORD=.' .env | tail -n 1 | cut -d= -f2-)" >> .env
grep -q "^OPEN_BANKING_DB_PASSWORD=." .env || echo "OPEN_BANKING_DB_PASSWORD=$(grep '^ACCOUNT_DB_PASSWORD=.' .env | tail -n 1 | cut -d= -f2-)" >> .env
grep -q "^ACCOUNT_PII_KEYS=." .env || echo "ACCOUNT_PII_KEYS=1:$(openssl rand -base64 32)" >> .env
grep -q "^ACCOUNT_TCKN_INDEX_KEY=." .env || echo "ACCOUNT_TCKN_INDEX_KEY=$(openssl rand -base64 32)" >> .env
grep -q "^TRANSFER_PII_KEYS=." .env || echo "TRANSFER_PII_KEYS=1:$(openssl rand -base64 32)" >> .env
grep -q "^TRANSFER_IDEMPOTENCY_HMAC_KEY=." .env || echo "TRANSFER_IDEMPOTENCY_HMAC_KEY=$(openssl rand -base64 32)" >> .env
grep -q "^AUDIT_PII_KEYS=." .env || echo "AUDIT_PII_KEYS=1:$(openssl rand -base64 32)" >> .env
grep -q "^OPEN_BANKING_PII_KEYS=." .env || echo "OPEN_BANKING_PII_KEYS=1:$(openssl rand -base64 32)" >> .env
grep -q "^REDIS_TRANSFER_SERVICE_PASSWORD=." .env || echo "REDIS_TRANSFER_SERVICE_PASSWORD=$(openssl rand -hex 24)" >> .env
grep -q "^REDIS_GATEWAY_PASSWORD=." .env || echo "REDIS_GATEWAY_PASSWORD=$(openssl rand -hex 24)" >> .env
grep -q "^KEYCLOAK_ADMIN_PASSWORD=." .env || echo "KEYCLOAK_ADMIN_PASSWORD=$(openssl rand -hex 24)" >> .env
grep -q "^COREBANK_DEMO_USER_PASSWORD=." .env || echo "COREBANK_DEMO_USER_PASSWORD=$(openssl rand -hex 24)" >> .env
grep -q "^TRANSFER_SERVICE_CLIENT_SECRET=." .env || echo "TRANSFER_SERVICE_CLIENT_SECRET=$(openssl rand -hex 24)" >> .env
grep -q "^OPEN_BANKING_SERVICE_CLIENT_SECRET=." .env || echo "OPEN_BANKING_SERVICE_CLIENT_SECRET=$(openssl rand -hex 24)" >> .env
grep -q "^DEMO_TPP_CLIENT_SECRET=." .env || echo "DEMO_TPP_CLIENT_SECRET=$(openssl rand -hex 24)" >> .env
grep -q "^GRAFANA_ADMIN_PASSWORD=." .env || echo "GRAFANA_ADMIN_PASSWORD=$(openssl rand -hex 24)" >> .env
grep -q "^KAFKA_ADMIN_PASSWORD=." .env || echo "KAFKA_ADMIN_PASSWORD=$(openssl rand -hex 24)" >> .env
grep -q "^KAFKA_ACCOUNT_SERVICE_PASSWORD=." .env || echo "KAFKA_ACCOUNT_SERVICE_PASSWORD=$(openssl rand -hex 24)" >> .env
grep -q "^KAFKA_TRANSFER_SERVICE_PASSWORD=." .env || echo "KAFKA_TRANSFER_SERVICE_PASSWORD=$(openssl rand -hex 24)" >> .env
grep -q "^KAFKA_AUDIT_SERVICE_PASSWORD=." .env || echo "KAFKA_AUDIT_SERVICE_PASSWORD=$(openssl rand -hex 24)" >> .env
grep -q "^KAFKA_NOTIFICATION_SERVICE_PASSWORD=." .env || echo "KAFKA_NOTIFICATION_SERVICE_PASSWORD=$(openssl rand -hex 24)" >> .env
grep -q "^KAFKA_OPEN_BANKING_SERVICE_PASSWORD=." .env || echo "KAFKA_OPEN_BANKING_SERVICE_PASSWORD=$(openssl rand -hex 24)" >> .env
```

The appended lines override the empty ones copied from `.env.example`. The five database passwords are equal because
every service uses the one PostgreSQL user (ADR-0026). Keep the keys: data encrypted with a lost key cannot be read again
(ADR-0014). Then start everything with one command:

```bash
docker compose up -d --build --wait
```

It builds the six services from source and starts them with PostgreSQL 18, Redis 8 (TLS, ACL), Kafka 4 (KRaft), the
versioned topics, Keycloak 26, the development certificates, Prometheus, Grafana, Jaeger and the management panel, and
returns once every one is healthy. The services are built inside Docker by the root `Dockerfile` (ADR-0024); the first
build downloads Maven's dependencies into a build cache and takes a few minutes, later ones reuse it. Each service gets
only its own keys and passwords from `.env`, and compose waits for each one's readiness before starting those that
call it. [Demo](#demo) walks through the system from here.

| Open | Address | Sign in with |
| --- | --- | --- |
| Management panel (staff) | <http://localhost:4200> | `checker1`, `reverser1`, `accountadmin1`, `auditor1` and `COREBANK_DEMO_USER_PASSWORD` |
| Gateway (the API for clients) | <http://localhost:8083> | a token of a demo user (Identity, below) |
| Keycloak admin console | <http://localhost:8180> | `admin` and `KEYCLOAK_ADMIN_PASSWORD` (master realm) |
| Grafana | <http://localhost:3000> | `admin` and `GRAFANA_ADMIN_PASSWORD` |
| Prometheus (alert rules under Alerts) | <http://localhost:9095> | - |
| Jaeger (traces) | <http://localhost:16686> | - |

The passwords are in `.env`: `grep '^COREBANK_DEMO_USER_PASSWORD=.' .env | tail -n 1 | cut -d= -f2-` prints the demo
users' one.

### Update after `git pull`

```bash
docker compose up -d --build --force-recreate --wait
```

This updates a running system and keeps its data volumes: compose rebuilds what changed and recreates every container
from this revision's images and settings. `--force-recreate` is needed: Docker Compose 2.38 rebuilt the services'
images but left their containers running the old ones, so they ran the old code (Compose 5.8 recreated them). Kafka,
Redis and Keycloak run small images with the repository's scripts and realm inside (`infra/kafka`, `infra/redis`,
`infra/keycloak`), so a changed script or realm is part of the new image (ADR-0024); Prometheus, Grafana and the
blackbox exporter read their settings from `infra/` when they start. Kafka keeps its events inside its container, so
it starts empty after an update (Known limits); the databases keep the outbox and what each consumer has processed.
CI's "Compose upgrade test" starts the previous revision with its demo data, runs this command over it and checks
that every container runs the image just built.

### Stop and clean up

```bash
docker compose stop        # stops everything; `docker compose up -d --wait` starts it again with its data
```

```bash
docker compose down        # removes the containers and networks, keeps the data volumes
```

```bash
docker compose down -v     # also deletes the volumes: the databases and Prometheus's and Grafana's data
```

Kafka and Keycloak keep nothing in a volume: removing Kafka's container deletes its events (`kafka-init` creates the
topics again), and Keycloak imports its realm again on every start. The development certificates stay
in `infra/tls/generated/` until they are renewed or deleted.

### On Kubernetes (kind)

The same images also run on a local [kind](https://kind.sigs.k8s.io/) cluster from the Kustomize manifests in
`infra/k8s/` (ADR-0027): the services under the restricted Pod Security Standard with read-only root file systems,
probes on the management ports, requests and limits, and network policies that let only the gateway reach the
services. Needs `kind` and `kubectl` and the same `.env`. kind publishes the gateway and Keycloak on the ports compose
uses, so stop the compose stack first:

```bash
docker compose stop
```

```bash
./scripts/kind-up.sh
```

It creates the cluster `corebank-lite`, builds and loads the images, creates the Secrets from `.env` (nothing is
written to a file) and waits until everything is ready, about five to ten minutes the first time; run it again after
a change. The gateway answers on `http://localhost:8083` and Keycloak on `http://localhost:8180`, so the Demo's
commands work unchanged. `kubectl -n corebank get pods` shows the pods; Prometheus is reached with
`kubectl -n corebank port-forward deploy/prometheus 9095:9090`. Remove the cluster, its databases included, and start
the compose stack again:

```bash
kind delete cluster --name corebank-lite
```

```bash
docker compose up -d --wait
```

### Inside the setup

Only the gateway reaches the services (ADR-0015): they sit on an internal network that publishes nothing, so clients
use the gateway at `localhost:8083`. Every port docker compose publishes (the gateway, the panel, Keycloak, Prometheus,
Grafana, Jaeger, and PostgreSQL, Redis and Kafka as developer tools) listens on 127.0.0.1 only, so the local network
cannot reach them; Kafka tells clients on the host to connect to `localhost`. To call a service directly while
debugging, add `compose.debug.yml`, which publishes the services' APIs and the gRPC ports of account-service and
transfer-service on loopback:

```bash
docker compose -f docker-compose.yml -f compose.debug.yml up -d
```

Name the same files for `docker compose down` while it runs, or its extra network stays behind.

**One service from the IDE.** Stop its container and run it on the host, where it reads `.env` and reaches the
infrastructure on the loopback ports:

```bash
docker compose stop transfer-service
./mvnw -q install -DskipTests                          # once: contracts, libraries and services
./mvnw -pl services/transfer-service spring-boot:run   # or its Application class in the IDE
```

The gateway in compose reaches it once its address is in `.env` (likewise `ACCOUNT_SERVICE_URI` with port 8080 and
`AUDIT_SERVICE_URI` with 8082); delete the line and recreate the gateway to go back:

```bash
grep -q "^TRANSFER_SERVICE_URI=." .env || echo "TRANSFER_SERVICE_URI=http://host.docker.internal:8081" >> .env
docker compose up -d gateway
```

transfer-service in compose calls account-service's gRPC API at `account-service:9090`, so run both on the host to
debug account-service; transfer-service on the host reaches account-service in compose only with
`compose.debug.yml`. For the gateway itself, run the panel with `npm start` in `frontend/panel`, which forwards to
`localhost:8083`. Prometheus does not scrape a service on the host. `docker compose up -d` brings the containers back.

The one-shot service `postgres-databases` creates the other services' databases (`TRANSFER_DB_NAME`, `AUDIT_DB_NAME`,
`NOTIFICATION_DB_NAME`, `OPEN_BANKING_DB_NAME`) on every `docker compose up`, before any service starts: a database that
is missing is created for the shared database user, one that exists is left as it is (ADR-0026). A data volume created
before a service existed therefore gets that service's database without losing anything.

The internal gRPC APIs, Redis and Kafka use TLS (ADR-0013, ADR-0006, ADR-0025). The one-shot service `certs-init`
creates a development CA and the account-service, transfer-service, Redis and Kafka certificates (90 days) in
`infra/tls/generated/`, which git ignores; it keeps valid files, so a certificate added later is signed by the CA the
clients already trust, and renews a certificate within 14 days of expiry, so run `docker compose up -d` (or
`docker compose run --rm certs-init`) again and restart the services that read them
(`docker compose restart redis account-service transfer-service open-banking-service gateway`) when it is due.
transfer-service gets its token with `TRANSFER_SERVICE_CLIENT_SECRET`, open-banking-service its token for
account-service's lookups and transfer-service's payment initiation with `OPEN_BANKING_SERVICE_CLIENT_SECRET`.

account-service stores the holder's name and TCKN, transfer-service both IBANs and the beneficiary name, both
their outbox messages, audit-service the message of every audit record, and open-banking-service the payee of a
payment until it is final, encrypted (ADR-0014); none of them starts without its keys. Rows written before ADR-0014 are encrypted by a migration on the next start; audit records
are the exception: the trail is append-only, so records written before stay as they are (format v1) and only new
records are encrypted (v2).

Redis accepts only TLS and named users; the `default` user is disabled (ADR-0006). To look inside, set the optional read-only
`REDIS_INSPECTOR_USERNAME` and `REDIS_INSPECTOR_PASSWORD`, recreate Redis, and use
`redis-cli --tls --cacert infra/tls/generated/ca.crt --user <name> --askpass`.

| Service | HTTP | gRPC |
| --- | --- | --- |
| gateway | `8083`: the public entry point for the four APIs below (ADR-0015) | - |
| account-service | `8080`, published only with `compose.debug.yml` (Swagger UI: <http://localhost:8080/swagger-ui.html>) | `9090` (internal, TLS + service token, ADR-0004, ADR-0013; same) |
| transfer-service | `8081`, published only with `compose.debug.yml` (Swagger UI: <http://localhost:8081/swagger-ui.html>) | `9091` payment initiation (internal, TLS + `PAYMENT_INITIATION` token, ADR-0026; same); client of account-service |
| audit-service | `8082`, published only with `compose.debug.yml` (Swagger UI: <http://localhost:8082/swagger-ui.html>) | - |
| open-banking-service | `8084`, published only with `compose.debug.yml` | - (client of account-service's lookups and account information, and of transfer-service's payment initiation) |
| Keycloak | `8180` (admin console: <http://localhost:8180>, master realm, `KEYCLOAK_ADMIN_*` from `.env`) | - |
| Prometheus | `9095` (<http://localhost:9095>, alert rules under Alerts) | - |
| Grafana | `3000` (<http://localhost:3000>, user `admin`, `GRAFANA_ADMIN_PASSWORD` from `.env`) | - |
| Blackbox exporter | not published; Prometheus reaches it in the compose network to probe Redis's TLS certificate | - |
| Jaeger | `16686` (<http://localhost:16686>, traces); `4318` receives the services' spans (OTLP/HTTP) | - |

**Metrics (ADR-0018).** Every service serves health and Prometheus metrics on a management port of its own, without
a token: account-service `8090`, transfer-service `8091`, audit-service `8092`, gateway `8093`, notification-service
`8094`, open-banking-service `8095` (for example `docker compose exec account-service curl -s localhost:8090/actuator/health`). Nothing else of
Actuator is exposed, and the API ports and the gateway serve none of it. Compose publishes none of these ports;
Prometheus scrapes them inside the compose network (ADR-0024), and a service run on the host binds its port to
127.0.0.1. Prometheus evaluates the alert rules in `infra/prometheus/rules`: a service down, a scheduled job failing
or not succeeding within its limit, an outbox event
waiting more than 5 minutes for Kafka, the gateway's rate limiter failing open, an event sent to a dead-letter topic,
a review queue growing, a reversal request waiting more than a day for a checker, a certificate expiring within 14
days, a failing TLS handshake with Redis, a nightly reconciliation that found the balances and the ledger apart
(ADR-0023), or at the gateway more than 5% server errors, a p95 above one second, or a surge of refused requests (401
and 403, a security alarm). Grafana's dashboard "corebank-lite
overview" shows the services, the firing alerts, HTTP traffic, latency and errors, memory, database connections, Kafka
consumer lag, the scheduled jobs, the outbox backlog, the rate limiter, dead letters, the review queues, the
oldest pending reversal, the certificates, the latest reconciliation and the gateway's refused requests per minute. Locally no alert is delivered; in
production Alertmanager would route them.

**Traces and logs (ADR-0019).** Every service sends its spans to Jaeger, so one transfer can be followed from the
gateway through transfer-service and the gRPC posting to account-service, and on through the outbox and Kafka to
audit-service and notification-service: the outbox stores the trace context with each event and the relay passes it
on as a `traceparent` header. Search by service in the Jaeger UI, or paste a `traceId` from a log line. The services
log one JSON object per line (Elastic Common Schema) with `traceId` and `spanId`; pipe the output through `jq` to read
it. A service started without Jaeger running keeps working and drops its spans.

**Identity (ADR-0012).** Keycloak imports the realm `corebank` from `infra/keycloak/realm-export.json` on every start.
It has one synthetic login per role, all with the password `COREBANK_DEMO_USER_PASSWORD` from `.env`:

| Login | Role | Notes |
| --- | --- | --- |
| `customer1`, `customer2` | `TRANSFER_CREATE` (through the `customers` group) | `customer_id` `c1000000-0000-4000-8000-00000000000{1,2}` |
| `checker1`, `checker2` | `TRANSFER_APPROVE` | |
| `reverser1` | `TRANSFER_REVERSE` | |
| `accountadmin1` | `ACCOUNT_ADMIN` | |
| `useradmin1` | `USER_ADMIN` | manages members of `customers` only; cannot grant roles |
| `auditor1` | `AUDIT_READ` | |

The synthetic third party provider `demo-tpp` is a confidential client with the role `OB_TPP` and the secret
`DEMO_TPP_CLIENT_SECRET` (ADR-0026). account-service, transfer-service, audit-service and open-banking-service accept
only these tokens; the acting user is always the token's
subject, and an `X-Actor-User-Id` header is ignored. A token for scripts (development only; the password grant
is disabled in production; tokens live 5 minutes; needs `jq`):

```bash
token() { curl -s -d client_id=corebank-cli -d grant_type=password -d username="$1" \
  --data-urlencode password="$COREBANK_DEMO_USER_PASSWORD" \
  http://localhost:8180/realms/corebank/protocol/openid-connect/token | jq -r .access_token; }
```

The management panel logs in through its own client, `corebank-panel` (ADR-0020): authorization code with PKCE, for
staff only. Its tokens carry only `TRANSFER_APPROVE`, `TRANSFER_REVERSE`, `ACCOUNT_ADMIN` or `AUDIT_READ`; a customer
or the user administrator is refused at the login form. Keycloak sends its logins back only to `COREBANK_PANEL_URL`
(default `http://localhost:4200`). Refresh tokens work once.

Without a token the APIs answer 401, without the role 403, both as problem details with an `errorCode`. Swagger UI
needs a token too, except on a developer machine: account-service opens it with `SPRING_PROFILES_ACTIVE=local`,
transfer-service with `TRANSFER_PUBLIC_API_DOCUMENTATION=true`, audit-service with
`AUDIT_PUBLIC_API_DOCUMENTATION=true`.

**Gateway (ADR-0015).** Clients call `http://localhost:8083` with the same paths as the services
(`/api/v1/accounts/**`, `/api/v1/transfers/**`, `/api/v1/reversals`, `/audit/**`); any other path gets 403. The
gateway first limits requests per client address (50 per second with a burst of 100, the panel's users by the address
its nginx forwards), then validates the token (`aud` must contain `gateway`; 401 otherwise), then limits requests per
user (the token's subject) in Redis: 20 per second with a burst of 40, transfer writes (every POST under
`/api/v1/transfers`) 5 per second with a burst of 10. Over a limit the answer is 429 `RATE_LIMITED` with
`Retry-After: 1`. If Redis is down, requests pass and a WARN line says so; transfer writes are still refused with 503
by transfer-service's idempotency check. The services check the token again, so the gateway adds a layer and replaces
none:

```bash
curl -s -H "Authorization: Bearer $(token accountadmin1)" localhost:8083/api/v1/accounts/<id>/balance
```

Ports can be changed in `.env` (`GATEWAY_PORT`, and `ACCOUNT_SERVICE_PORT`, `ACCOUNT_SERVICE_GRPC_PORT`,
`TRANSFER_SERVICE_PORT`, `AUDIT_SERVICE_PORT`, `OPEN_BANKING_SERVICE_PORT` for `compose.debug.yml` and the host; the
gateway finds the services through `ACCOUNT_SERVICE_URI`, `TRANSFER_SERVICE_URI`, `AUDIT_SERVICE_URI` and
`OPEN_BANKING_SERVICE_URI`), and `KAFKA_BOOTSTRAP_SERVERS` tells the outbox relays and the
consumers where Kafka is (default `localhost:9093`).

**Kafka (ADR-0025)** accepts only TLS with a SCRAM-SHA-512 user on both of its listeners, `kafka:19093` inside the
compose network and `localhost:9093` (`KAFKA_HOST_PORT`) for the host; no port accepts plaintext, and the controller
listens inside Kafka's container only. Each service connects as its own user with its password from `.env` and trusts
only the development CA; `certs-init` makes Kafka's certificate along with the others. Access control lists let each
service write only its own topics and read only those it consumes, in groups under its own prefix; only admin reads
the dead-letter topics, which keep 14 days (ADR-0010). Published events can be watched
as admin, whose client settings Kafka's container keeps:
`docker compose exec kafka /opt/kafka/bin/kafka-console-consumer.sh --bootstrap-server kafka:19093
--command-config /tmp/kafka/admin.properties --topic banking.accounts.opened.v1 --from-beginning
--formatter-property print.key=true`.

gRPC reflection is off by
default; run with `SPRING_PROFILES_ACTIVE=local` to let tools such as `grpcurl` discover the internal API. Port 9090 is
published only with `compose.debug.yml`. Every gRPC call, reflection included, needs the CA and the service account's
token:

```bash
SERVICE_TOKEN=$(curl -s -d client_id=transfer-service -d grant_type=client_credentials \
  --data-urlencode client_secret="$TRANSFER_SERVICE_CLIENT_SECRET" \
  http://localhost:8180/realms/corebank/protocol/openid-connect/token | jq -r .access_token)
grpcurl -cacert infra/tls/generated/ca.crt -H "authorization: Bearer $SERVICE_TOKEN" localhost:9090 list
```

- Open an account with an opening deposit:

```bash
curl -s -X POST localhost:8083/api/v1/accounts \
  -H "Authorization: Bearer $(token accountadmin1)" \
  -H 'Content-Type: application/json' -H 'X-Correlation-Id: demo-1' \
  -d '{"customerId":"c1000000-0000-4000-8000-000000000001","holderName":"Zeynep Arslan",
       "holderTckn":"10000000146","currency":"TRY","openingDeposit":"2500.00"}'
```

Then `GET /api/v1/accounts/{id}/balance` and `GET /api/v1/accounts/{id}/ledger-entries`, with the token of
`accountadmin1` or of `customer1`, whose `customer_id` owns this account; `customer2` gets 404.
`GET /api/v1/accounts` lists accounts newest first, one page at a time (`page` from 0, `size` 1-100, default 20; the
answer carries `totalAccounts`): `accountadmin1` sees every account, the bank's funding accounts with their
ledger-derived balance included, a customer only their own, and other staff none (an empty page, not 403).

- Transfer money: `customer1` may debit only an account of its `customer_id` (403 `SOURCE_ACCOUNT_NOT_OWNED`
  otherwise, and nothing is recorded); above the approval threshold a checker approves:

```bash
curl -s -X POST localhost:8083/api/v1/transfers \
  -H "Authorization: Bearer $(token customer1)" -H 'Idempotency-Key: demo-transfer-1' \
  -H 'Content-Type: application/json' \
  -d '{"sourceAccountId":"<accountId>","targetIban":"<IBAN of another account>","beneficiaryName":"Mehmet Demir",
       "amount":{"amount":"1500.00","currency":"TRY"},"channel":"INTERNET_BANKING"}'
```

```bash
curl -s -X POST localhost:8083/api/v1/transfers/<transferId>/approval \
  -H "Authorization: Bearer $(token checker1)" -H 'Idempotency-Key: demo-approval-1'
```

`GET /api/v1/transfers/{id}` answers the maker and users with `TRANSFER_APPROVE` or `TRANSFER_REVERSE`; anyone else
gets 404.

`GET /api/v1/transfers` lists transfers newest first, optionally of one `status` (`?status=PENDING_APPROVAL` is the
approval queue), one page at a time (`page` from 0, `size` 1-100, default 20; the answer carries `totalTransfers`).
Users with `TRANSFER_APPROVE` or `TRANSFER_REVERSE` see every transfer; anyone else sees only the transfers they made:

```bash
curl -s "localhost:8083/api/v1/transfers?status=PENDING_APPROVAL&size=50" -H "Authorization: Bearer $(token checker1)"
```

A posted transfer can be reversed within 30 days, always with maker-checker (ADR-0016): `reverser1` asks with a fixed
reason code, and a checker who neither asked nor approved the transfer decides. Above the approval threshold
`checker1` approved the transfer, so `checker2` decides its reversal:

```bash
curl -s -X POST localhost:8083/api/v1/transfers/<transferId>/reversals \
  -H "Authorization: Bearer $(token reverser1)" -H 'Idempotency-Key: demo-reversal-1' \
  -H 'Content-Type: application/json' -d '{"reasonCode":"DUPLICATE_TRANSFER"}'
```

```bash
curl -s -X POST localhost:8083/api/v1/transfers/<transferId>/reversals/<reversalId>/approval \
  -H "Authorization: Bearer $(token checker2)" -H 'Idempotency-Key: demo-reversal-approval-1'
```

The reversal is then `POSTED` and the transfer `REVERSED`. Reversals are readable by reviewers only: the reason code
and the staff ids are never shown to the customer, who sees only the transfer's `REVERSED` status. The reversal queue
`GET /api/v1/reversals` lists them across all transfers with the same paging and `status` filter, for
`TRANSFER_APPROVE` or `TRANSFER_REVERSE` only (403 for everyone else).

- Check the audit trail: every event above is recorded once in a hash chain, and
  `curl -s -H "Authorization: Bearer $(token auditor1)" localhost:8083/audit/verify` answers `{"status":"VALID","verifiedRecords":...}` (or `BROKEN` with the first broken record, ADR-0011).
- Read the audit records (ADR-0021): `GET /audit/records` lists them newest first for `AUDIT_READ`, optionally of
  one `correlationId` or `eventType`, in pages like the other lists. Each message is decrypted and shown with every
  IBAN cut to its last four digits and every name to the first letter of each part, and each read leaves one access
  log line in audit-service (who, which page and filter, how many; never content):
  `curl -s -H "Authorization: Bearer $(token auditor1)" "localhost:8083/audit/records?correlationId=<id>"`.
- Read the nightly reconciliation runs (ADR-0023): `GET /ops/reconciliation-runs` lists them newest first for
  `AUDIT_READ`, in pages, each with `balanced` and its number of imbalances per check, and
  `GET /ops/reconciliation-runs/{runId}` shows every difference found. Locally the job runs at 02:00; set
  `RECONCILIATION_CRON` (a Spring cron, e.g. `0 */5 * * * *`) in `.env` to see runs sooner:
  `curl -s -H "Authorization: Bearer $(token auditor1)" localhost:8083/ops/reconciliation-runs`.
- Open banking consents (ADR-0026): `demo-tpp` asks `customer1` for a consent to read an account of theirs, with its
  client credentials token; the third party is the token's client, never a value of the body:

```bash
TPP_TOKEN=$(curl -s -d client_id=demo-tpp -d grant_type=client_credentials \
  --data-urlencode client_secret="$DEMO_TPP_CLIENT_SECRET" \
  http://localhost:8180/realms/corebank/protocol/openid-connect/token | jq -r .access_token)
curl -s -X POST localhost:8083/api/v1/open-banking/consents -H "Authorization: Bearer $TPP_TOKEN" \
  -H 'Content-Type: application/json' \
  -d '{"customerId":"c1000000-0000-4000-8000-000000000001","scopes":["ACCOUNT_INFORMATION"],
       "accountIds":["<accountId>"],"validUntil":"<an instant within 90 days, e.g. 2027-01-31T00:00:00Z>"}'
```

  `customer1` lists the consents asked of them (`GET /api/v1/open-banking/customer/consents`) and answers within 15
  minutes with `POST /api/v1/open-banking/customer/consents/<consentId>/authorisation` (or `/rejection`), later
  `/revocation`; open-banking-service first asks account-service that every account is theirs and open. An unanswered
  consent expires. Each grant and each closing (with its reason) reaches the audit trail as `ConsentGranted` or
  `ConsentClosed`, with the customer's id or `system:consent-expiry` as actor. The third party follows the status with
  `GET /api/v1/open-banking/consents/<consentId>`; another customer or third party gets 404.
- Account information under an authorised consent: the third party reads the accounts (id, IBAN, currency; no name
  or TCKN), a balance and the transactions. Each read checks the consent and asks account-service again that the
  account is still the customer's and open: a closed one answers 409 and leaves the list, the others stay readable.
  Every read is logged with ids only (`Account information read: ...`) and counted in
  `corebank_openbanking_reads_total`.

```bash
curl -s localhost:8083/api/v1/open-banking/consents/<consentId>/accounts -H "Authorization: Bearer $TPP_TOKEN"
curl -s localhost:8083/api/v1/open-banking/consents/<consentId>/accounts/<accountId>/balance \
  -H "Authorization: Bearer $TPP_TOKEN"
curl -s "localhost:8083/api/v1/open-banking/consents/<consentId>/accounts/<accountId>/transactions?page=0&size=20" \
  -H "Authorization: Bearer $TPP_TOKEN"
```

- Payment initiation under an authorised consent with the `PAYMENT_INITIATION` scope (ADR-0026): the third party
  initiates a payment with an `Idempotency-Key` (the same key returns the same payment), `customer1` sees it with
  the payee (`GET /api/v1/open-banking/customer/payments`) and answers within 15 minutes with
  `POST /api/v1/open-banking/customer/payments/<paymentId>/authorisation` (or `/rejection`). Authorising asks
  transfer-service for an ordinary transfer with `customer1` as maker and channel `OPEN_BANKING`, under its limits and
  maker-checker: above 50 000.00 TRY a checker approves it as any other. The third party follows the payment and its
  transfer with `GET /api/v1/open-banking/payments/<paymentId>`; a refused payment is `FAILED` with transfer-service's
  code (e.g. `DAILY_LIMIT_EXCEEDED`). `PaymentInitiated` and `PaymentClosed` reach the audit trail with identifiers
  only, and the payee is erased from open-banking-service once the payment is final.

```bash
curl -s -X POST localhost:8083/api/v1/open-banking/payments -H "Authorization: Bearer $TPP_TOKEN" \
  -H "Idempotency-Key: $(uuidgen)" -H 'Content-Type: application/json' \
  -d '{"consentId":"<consentId>","debtorAccountId":"<accountId>","creditorIban":"<a TR IBAN, e.g. another account'"'"'s>",
       "creditorName":"<the payee'"'"'s name>","amount":{"amount":"125.50","currency":"TRY"}}'
curl -s localhost:8083/api/v1/open-banking/payments/<paymentId> -H "Authorization: Bearer $TPP_TOKEN"
```

- Watch the notifications: notification-service logs one `Notification sent (simulated)` line per message, with
  identifiers only; the `notification` table in `corebank_notification` lists who was notified, how and of what.

**Read `status`, not only the HTTP code.** 201 (create) or 200 (approval) means the transfer is finished: `POSTED`, or
`FAILED` with a `failureCode` such as `INSUFFICIENT_FUNDS`. **201 does not mean success.** 202 means it is not finished:
`PENDING_APPROVAL` (waits for a checker) or `APPROVED` (the posting outcome is unknown; the transfer is completed later
and its limit stays reserved). A request rejected before recording (4xx, 503) leaves nothing behind.

**Every transfer write needs an `Idempotency-Key`** (create, approval, rejection, and the request, approval and
rejection of a reversal; letters, digits, `-` and `_`, at most 64). Sending the same request again with the same key returns the first answer with `Idempotent-Replayed: true`, also
a 202; it never creates or posts a second transfer. The same key with another body gets 422, and a key whose first
request is still running gets 409 with `Retry-After`. Use a new key for every new request (ADR-0006).

**Management panel** (staff only, ADR-0020, ADR-0022): <http://localhost:4200> once the gateway and the services run.
Sign in as `checker1`, `reverser1`, `accountadmin1` or `auditor1` with the demo password; a customer is refused. The
menu shows only the pages the person's roles open:

- **Accounts** (`ACCOUNT_ADMIN`): every account with its balance.
- **Transfers** (`TRANSFER_APPROVE`, `TRANSFER_REVERSE`): every transfer, filtered by status. Reversers can request
  the reversal of a posted transfer, with a fixed reason code.
- **Approvals** (`TRANSFER_APPROVE`): the transfers waiting for a checker, to approve or reject.
- **Reversals** (`TRANSFER_APPROVE`, `TRANSFER_REVERSE`): the reversal queue; checkers decide the pending ones.
- **Audit trail** (`AUDIT_READ`, at `/audit-trail`): the audit records newest first, filtered by correlation id or
  event type, each message as audit-service masks it, and a button that verifies the hash chain.

Every decision asks once more and sends an `Idempotency-Key`, which is reused when the outcome is unknown. Lists are
paged and filtered through the address bar (`?page=`, `?status=`, `?correlationId=`, `?eventType=`), so a link opens
the same view. The panel's nginx forwards `/api/` and `/audit/` to the gateway, so the browser talks to one origin;
see [frontend/panel/README.md](frontend/panel/README.md) for development with live reload.

## Demo

A walk through the system after [Run it](#run-it), about ten minutes, with synthetic data only.

**1. Load the demo data.** One command opens three accounts and makes four transfers through the gateway, as a client
would ([scripts/demo-data.sh](scripts/demo-data.sh)); it runs in a container of its own, so the host needs no tools:

```bash
docker compose --profile demo run --rm demo-data
```

It prints each account and transfer with its id and status: `accountadmin1` opens two accounts for `customer1`
(Zeynep Arslan) and one for `customer2` (Mehmet Demir); `customer1` sends 1250.00 and 750.00 TRY to Mehmet, both below
the approval threshold of 50000.00 TRY and therefore `POSTED` at once, and 60000.00 TRY to her own savings account,
which waits for a checker (`PENDING_APPROVAL`); Mehmet sends 300.00 TRY back (`POSTED`). Every request carries a
correlation id starting with the run's `demo-<time>` prefix, printed first. Each run opens new accounts, so running it
again adds another set.

**2. Approve the large transfer (maker-checker).** Open the panel at <http://localhost:4200> and sign in as
`checker1` with the demo password. **Approvals** lists the 60000.00 transfer; approve it, confirm, and it is `POSTED`.
The maker can never approve their own transfer, and a customer cannot sign in to the panel at all.

**3. Reverse a transfer (maker-checker again, ADR-0016).** Sign out, sign in as `reverser1`, open **Transfers**,
filter by `POSTED`, and request the reversal of the 750.00 transfer with the reason `DUPLICATE_TRANSFER`. Sign in as
`checker2`: **Reversals** shows the pending request; approve it. The reversal is `POSTED` and the transfer `REVERSED`:
a new posting moves the money back, and the ledger keeps both (ADR-0002).

**4. See the balances.** As `accountadmin1`, **Accounts** shows every account with its balance, Zeynep's and Mehmet's
after the four transfers and the reversal.

**5. Check the audit trail (ADR-0010, ADR-0011, ADR-0021).** As `auditor1`, **Audit trail** lists every event of the
steps above, newest first, IBANs cut to their last four digits and names to initials. Filter by a correlation id the
script printed (for example `demo-<time>-duplicate`) to see one transfer's events, then **Verify the chain**:
`VALID`, with the number of records checked.

**6. Follow a transfer in Jaeger (ADR-0019).** At <http://localhost:16686>, search service `gateway` for
`POST /api/v1/transfers`: one trace runs from the gateway through transfer-service and the gRPC posting in
account-service, then through the outbox and Kafka to audit-service and notification-service.

**7. Look at Grafana (ADR-0018).** At <http://localhost:3000> (user `admin`, `GRAFANA_ADMIN_PASSWORD`), the dashboard
"corebank-lite overview" shows the traffic of the steps above, latency, the outbox, the review queues and the firing
alerts; Prometheus at <http://localhost:9095> lists the alert rules.

**8. Run the reconciliation (ADR-0023).** It compares every balance with the ledger at 02:00. To see a run now, let it
run every five minutes and recreate account-service:

```bash
grep -q "^RECONCILIATION_CRON=." .env || echo "RECONCILIATION_CRON=0 */5 * * * *" >> .env
docker compose up -d --wait account-service
```

Within five minutes Grafana shows the latest run as balanced, and so does the API (with the `token` helper of
Identity, below, and `COREBANK_DEMO_USER_PASSWORD` exported from `.env`):

```bash
curl -s -H "Authorization: Bearer $(token auditor1)" localhost:8083/ops/reconciliation-runs | jq '.runs[0]'
```

Delete the `RECONCILIATION_CRON` line from `.env` and recreate account-service to go back to the nightly run.

## Technical decisions

- [ADR-0001: Event contracts are designed for the transaction monitoring component](docs/adr/0001-event-contracts-designed-for-transaction-monitoring.md)
- [ADR-0002: Ledger immutability is enforced in the database as well as in the application](docs/adr/0002-ledger-immutability-enforced-in-database.md)
- [ADR-0003: Funding balances are derived from the ledger; customer accounts are row-locked in id order](docs/adr/0003-hot-account-contention.md)
- [ADR-0004: transfer-service calls account-service over gRPC; postings are idempotent on a caller-chosen id](docs/adr/0004-internal-posting-api-grpc.md)
- [ADR-0005: Transfer lifecycle across a remote posting](docs/adr/0005-transfer-lifecycle-across-a-remote-posting.md)
- [ADR-0006: Idempotency keys in Redis, with the database as the second guard](docs/adr/0006-idempotency-keys-in-redis-and-the-database.md)
- [ADR-0007: Outbox relay to Kafka](docs/adr/0007-outbox-relay-to-kafka.md)
- [ADR-0008: Scheduled jobs run once per cluster under ShedLock and act as named system actors](docs/adr/0008-scheduled-jobs-shedlock-and-system-actors.md)
- [ADR-0009: A transfer is reversed by a compensating posting, at most once](docs/adr/0009-compensating-reversal-posting.md)
- [ADR-0010: Event consumers deduplicate on the event id, retry without skipping, and dead-letter only invalid events](docs/adr/0010-event-consumers-deduplication-retries-and-dead-letter-topics.md)
- [ADR-0011: The audit trail is an append-only hash chain with a stored head](docs/adr/0011-hash-chained-audit-trail.md)
- [ADR-0012: Identity comes from Keycloak; the actor is the token's subject, roles are fixed and separated](docs/adr/0012-identity-keycloak-roles-and-actor.md)
- [ADR-0013: The internal gRPC API needs TLS and transfer-service's service account token](docs/adr/0013-internal-grpc-authentication-and-tls.md)
- [ADR-0014: Personal data is encrypted per field, the TCKN is also stored as a keyed blind index](docs/adr/0014-pii-field-encryption-and-key-management.md)
- [ADR-0015: One API gateway checks the token first, then limits requests per user in Redis](docs/adr/0015-api-gateway-token-check-and-per-user-rate-limit.md)
- [ADR-0016: A transfer is reversed only through a maker-checker request with a fixed reason code](docs/adr/0016-transfer-reversal-maker-checker.md)
- [ADR-0017: CI resolves dependencies in one job and builds offline](docs/adr/0017-ci-resolves-dependencies-once-and-builds-offline.md)
- [ADR-0018: Metrics on a separate management port, Prometheus rules and Grafana](docs/adr/0018-metrics-on-a-separate-management-port.md)
- [ADR-0019: Distributed tracing with OpenTelemetry, across the outbox, and JSON logs](docs/adr/0019-distributed-tracing-and-json-logs.md)
- [ADR-0020: The management panel logs staff in with its own public client, authorization code and PKCE](docs/adr/0020-management-panel-login-pkce-staff-only.md)
- [ADR-0021: Audit records are listed for viewers with IBANs and names masked, and every read is logged](docs/adr/0021-audit-records-api-masked-for-viewers.md)
- [ADR-0022: The panel is served by nginx, which forwards the gateway's paths and reads its settings at start-up](docs/adr/0022-panel-served-by-nginx-on-the-gateway-origin.md)
- [ADR-0023: A nightly reconciliation compares the balances with the ledger and records every run](docs/adr/0023-nightly-reconciliation-of-balances-and-ledger.md)
- [ADR-0024: The services run in docker compose, built from source inside Docker](docs/adr/0024-services-run-in-compose-built-from-source.md)
- [ADR-0025: Kafka accepts only TLS with a SCRAM user per service](docs/adr/0025-kafka-tls-and-scram-users.md)
- [ADR-0026: Open banking consents in their own service](docs/adr/0026-open-banking-consents.md)
- [ADR-0027: Kubernetes manifests with Kustomize, run locally on kind](docs/adr/0027-kubernetes-manifests-for-kind.md)

Further decisions in code, each enforced by a test:

- **Money** is a value object: `BigDecimal`, scale 2, `HALF_EVEN`, always with a currency. `double`/`float` fail the
  build (Checkstyle).
- **Double-entry ledger:** every posting has at least two lines that sum to zero. The domain rejects unbalanced
  postings, and a deferred PostgreSQL constraint trigger rejects them at commit even if application code is bypassed.
  Ledger rows are append-only: UPDATE, DELETE and TRUNCATE are rejected by triggers (ADR-0002).
- **Balances** depend on the account type (ADR-0003). Customer accounts keep a materialised balance that cannot go
  below zero; postings lock them in account id order (`SELECT ... FOR NO KEY UPDATE`), so concurrent postings neither
  lose updates nor deadlock, and `@Version` remains as a second guard. The bank's funding accounts (the contra side of
  opening deposits) may go negative and do not store a balance at all: it is derived from the ledger, so concurrent
  openings never contend for their row.
- **Internal posting API (gRPC, ADR-0004):** transfer-service looks up customer accounts and posts transfers through
  `LedgerService`. `PostTransfer` is idempotent on the caller's posting id, also for concurrent retries, so a timeout
  can be retried without moving money twice. Errors carry a stable code in `google.rpc.ErrorInfo`. `ReverseTransfer`
  moves a transfer's money back with a compensating `REVERSAL` posting, idempotent on its own id and at most once
  per transfer (enforced by the database, ADR-0009); transfer-service calls it only for an approved reversal
  (ADR-0016).
- **Payment initiation API (gRPC, ADR-0026):** transfer-service's `PaymentInitiationService` turns a payment that a
  customer authorised in open-banking-service into an ordinary transfer: the customer is the maker, the channel is
  `OPEN_BANKING`, ownership, limits and maker-checker apply, and the payment id is the idempotency key. Only the
  realm role `PAYMENT_INITIATION` reaches its two methods, and a token with that role is refused by the transfer HTTP
  API. The relaying service is recorded as `initiatingClientId` on the transfer and in every transfer event, so the
  audit trail shows it next to the maker. The customer API refuses the `OPEN_BANKING` channel (400
  `CHANNEL_NOT_ALLOWED`).
- **Transactional outbox and relay (ADR-0007):** events are written in the same transaction as the business change
  (`AccountOpened` with the account, transfer events with the transfer). Every instance of both services runs a relay that claims outbox rows with `FOR UPDATE SKIP LOCKED` in insertion
  order and publishes them at least once; one partition key's events never overtake each other, also with several
  instances, and events written during a Kafka outage are published in order once Kafka is back. Published rows are
  deleted after 7 days. Payloads never reach a log, not even on a failed send.
- **Transfer state machine:** CREATED -> PENDING_APPROVAL (above the approval threshold) -> APPROVED -> POSTED, with
  FAILED and REVERSED as error paths. One table in `TransferStatus` defines every allowed step; any other step throws
  `InvalidStateTransitionException`, and a test covers all 36 status pairs.
- **Maker-checker:** a transfer needs a checker only if its amount is **strictly greater than** the approval
  threshold; an amount equal to the threshold is approved automatically and has no checker (`checkerUserId` is null in
  events). The maker can neither approve nor reject; a rejection is FAILED/`REJECTED_BY_CHECKER`. Approval must happen
  within the Istanbul business day of the request; later the transfer expires (FAILED/`APPROVAL_EXPIRED`), either when
  someone acts on it or at 00:05 the next day by a job that runs on one instance only (ShedLock) and is published as
  the system actor `system:approval-expiry` (ADR-0008).
- **Limits per currency:** approval threshold, single transaction limit and daily limit come from configuration and
  must satisfy threshold <= single <= daily (checked at startup). The daily total counts per Europe/Istanbul business
  day, is reserved atomically per source account, and is given back only when a transfer fails (ADR-0005).
- **Idempotency (ADR-0006):** two layers. Redis holds each key with a request fingerprint, an owner token and the
  stored response for 24 h (a running request holds it for at most 60 s); only the owner may store the answer or
  release the key, checked atomically in Lua. Key names and fingerprints are HMACs, the fingerprint and response are
  encrypted and bound to their key, and Redis speaks only TLS to named ACL users. The key is released only after a 5xx with nothing committed; a 202 for
  an unknown posting outcome is stored, because a retry that created a second transfer could pay twice. The database
  is the second guard: `(maker_user_id, idempotency_key)` is unique, so a second transfer with the same key is refused
  even if Redis is bypassed. Redis down means 503 (fail closed).
- **Posting outcomes (ADR-0005):** the transfer is recorded before account-service is called and updated after it,
  never inside one transaction. Only a definite rejection fails a transfer; an unknown outcome (timeout, internal
  error, 5 s budget spent) leaves it APPROVED with HTTP 202, because failing it could make the client pay twice.
  A recovery job posts such transfers again with the same posting id, 30 s after approval and then with growing waits
  (1 min up to 1 h); after 10 unknown outcomes the transfer goes to the review queue as `RECOVERY_EXHAUSTED`.
- **Reversals (ADR-0016):** only a POSTED transfer, within 30 days of its posting, for its full amount, and never
  twice. A user with `TRANSFER_REVERSE` asks with one of five reason codes (no free text); a checker with
  `TRANSFER_APPROVE` who is neither the requester nor the transfer's checker approves or rejects. One reversal per
  transfer may be pending or approved at a time (a partial unique index); after a rejection a new one may be asked
  for. Approval posts the compensating posting with the reversal id as posting id: POSTED reverses the transfer, a
  definite refusal (for example `INSUFFICIENT_FUNDS`) rejects the reversal, an unknown outcome answers 202 and the
  recovery job posts it again with the same id. The daily limit is not given back. Four events
  (`TransferReversalRequested`, `...Approved`, `...Rejected`, `TransferReversed`) carry both maker-checker pairs.
- **Audit trail (ADR-0010, ADR-0011):** audit-service consumes every catalog topic as
  `corebank.audit-service.audit-trail` and records each event once (`processed_events`), with the message exactly as
  published, in a SHA-256 hash chain. The message is stored encrypted and the hash covers the ciphertext, so the chain
  is verified without any key (ADR-0014). Appends take turns on one locked chain head, triggers refuse UPDATE, DELETE and
  TRUNCATE, and `GET /audit/verify` reports the first changed, missing or cut-off record. Invalid events go to
  `banking.dlt.audit-service` with an ERROR line (event id, topic, error type); database errors are retried without
  limit, so nothing is skipped silently.
- **Nightly reconciliation (ADR-0023):** at 02:00 Istanbul time, on one instance under ShedLock, account-service
  compares every customer account's stored balance with the sum of its ledger lines and adds up the ledger per
  currency and per posting, all in one repeatable-read snapshot, so postings running meanwhile are never reported.
  Each run is recorded once, append-only, with every difference by account id, currency or posting id; nothing is
  corrected automatically. `CorebankLedgerImbalance` fires while the latest run found a difference. Auditors read
  the runs at `/ops/reconciliation-runs` through the gateway.
- **Notifications (ADR-0010, ADR-0016):** notification-service consumes the posted, failed and reversed topics as
  `corebank.notification-service.transfer-notifications`. A posted transfer notifies the sender (e-mail and SMS) and
  the beneficiary (e-mail), a failed one only the sender; a reversed one tells the sender the money came back
  (e-mail) and the beneficiary it was taken back (e-mail and SMS), never why or by whom. The channels per message are
  configuration. Texts show
  masked IBANs (last four digits), the amount and the transfer id, never a name. Addresses are synthetic and
  unreachable (`.invalid`, `+999`), the senders only log, and the `notification` table keeps no address or text.
  A redelivered event notifies once; invalid events go to `banking.dlt.notification-service`.
- **Layering** (`api -> application -> domain`, infrastructure behind ports) is enforced by ArchUnit.

## Tests and quality

`./mvnw verify` runs everything below except the panel's checks, which run with npm in `frontend/panel`. Any violation fails the build, locally and in CI.

| Gate | Tool |
| --- | --- |
| Style, naming, no magic numbers, no floating point money | Checkstyle |
| Code smells, copy-paste detection | PMD, CPD |
| Bug patterns | SpotBugs |
| Unit and slice tests | JUnit 5, AssertJ, Mockito, Spring `@WebMvcTest` |
| Integration tests against real PostgreSQL, Redis and Kafka | Testcontainers |
| Layer rules | ArchUnit |
| Event contract conformance | JSON Schema validation of the outbox payload |
| Line coverage of at least 80% | JaCoCo |
| Secrets | gitleaks (pre-commit hook and CI) |
| Prometheus configuration, alert rules and their unit tests | promtool (CI job "Monitoring rules") |
| Documentation names only configuration that exists; `.env` commands add a key only if missing | `scripts/check-documented-env-names.sh` (CI job "Documentation checks") |
| The services' images in compose and in e2e have the same runtime lines | `scripts/check-service-images.sh` (CI job "Documentation checks", ADR-0024) |
| The whole system starts with one command; only the gateway reaches the services | `scripts/compose-smoke.sh` (CI job "Compose smoke test", ADR-0015, ADR-0024) |
| Shell scripts | ShellCheck (CI job "Documentation checks") |
| Panel: formatting, unit tests, production build, runtime dependency audit, image smoke test | Prettier, Vitest, `npm audit`, `scripts/smoke-test.sh` (CI job "Panel (Angular)") |
| Bugs, vulnerabilities, code smells, duplication and coverage of the services and the panel, judged by the "Sonar way" quality gate | SonarCloud (CI job "SonarCloud analysis") |

**SonarCloud** ([project page](https://sonarcloud.io/summary/new_code?id=EgeOzdemirr_corebank-lite)) analyses
every pull request and every push to main after the build and panel jobs, with their coverage reports (JaCoCo for
the services, Vitest's lcov for the panel). A red quality gate fails CI. The gate judges new code; the overall
duplication of about 10% comes from classes that services copy instead of sharing, which is deliberate and not
hidden from the analysis (ADR-0001, amendment of 2026-12-08). The analysis needs the repository secret `SONAR_TOKEN`
and runs only in CI.

In CI only the job "Resolve dependencies" downloads from Maven Central, and only when a pom changed; the build and
end-to-end jobs run Maven offline from its cache, so they cannot hit Maven Central's rate limit (ADR-0017).

**End-to-end tests** (`e2e-tests`, only with `-Pe2e`; CI runs them in the parallel job "End-to-end tests") build an
image of each service from its jar and its `Dockerfile` (Temurin 21 JRE, non-root UID 10001, OpenShift compatible)
and run the whole system with PostgreSQL, Redis, Kafka, Keycloak and Jaeger. Every request goes through the gateway
with its default limits, as a client's would; only the rate limit test uses a second gateway with small buckets. The
browser test also builds the panel's image and runs Playwright (`e2e-tests/browser`, image
`mcr.microsoft.com/playwright`, whose version must equal `@playwright/test` in its `package.json`):

```bash
./mvnw -Pe2e -pl e2e-tests -am verify -DskipTests   # skips the services' own tests, not the end-to-end ones
```

- A posted transfer: five events in one valid audit chain, three notifications, balances moved.
- A transfer without funds: `FAILED` with `INSUFFICIENT_FUNDS`, audited, only the sender notified.
- An audit record changed in the database: `/audit/verify` answers `BROKEN` at that record.
- No service or gateway log contains a name, TCKN or IBAN that the tests sent.
- The gateway in front of the services: realm tokens reach all three services through it, no token gets 401, a
  user over the limit gets 429. Called directly, a service still refuses a request without a token.
- Roles: a token's subject is the actor in the audit trail; a customer cannot debit another customer's account or
  approve their own transfer.
- Reversals: approved by a second checker, the money moves back and the transfer is `REVERSED`; rejected, the
  transfer stays `POSTED` and a new request is accepted. Both holders are notified of the reversal. The customer gets
  the 404 of a missing reversal, never its reason code; the requester and the transfer's checker cannot decide it.
- Recovery after a crash: account-service is frozen, so the approval answers 202 `APPROVED`; transfer-service is
  killed and started again, the recovery job posts the transfer, and the money moves exactly once.
- Tracing: one transfer is one trace in Jaeger, through the gateway, transfer-service, the gRPC posting call into
  account-service, and the consumers in audit-service and notification-service; no span holds a name or IBAN.
- Metrics: every management port serves health and Prometheus metrics without personal data, and every application
  metric an alarm rule reads is exported by a service.
- The panel in a browser: a checker signs in with PKCE and approves a transfer from the approval queue; every
  gateway call carries the token and no cookie, and nothing is left in the browser's storage.

Current numbers (end of week 3):

| Module | Tests | Line coverage | Branch coverage |
| --- | --- | --- | --- |
| contracts | 32 | 100% | n/a |
| account-service | 206 unit + 47 integration | 98.8% | 91.8% |
| transfer-service | 298 unit + 85 integration | 98.2% | 88.0% |
| audit-service | 88 unit + 10 integration | 99.5% | 95.7% |
| notification-service | 63 unit + 6 integration | 100% | 93.4% |
| e2e-tests | 5 end-to-end | n/a | n/a |

### Performance

`scripts/load-test.sh` runs a k6 load test of transfers through the gateway in a compose project of its own
(`corebank-perf`, its own volumes and ports), then checks that money is conserved and that a reconciliation run after
the load finds no imbalance. Full method, machine and numbers: [docs/performance.md](docs/performance.md).

| Run (MacBook Pro M4 Pro, Docker with 14 CPUs and 7.7 GiB; 1 min warm-up excluded, 5 min measured) | Transfer p95 | Balance read p95 | Failed | Imbalances |
| --- | --- | --- | --- | --- |
| A: 40 iterations/s, 50 customers, every gateway limit as configured | 11.3 ms | 4.3 ms | 0 | 0 |
| B: 120 iterations/s, 50 customers, limit per client address raised to 1000/s in the test project only | 9.0 ms | 3.6 ms | 0 | 0 |

Per-user limits were never changed; the load is spread over 50 customers instead. Run B needs the higher limit per
client address because every k6 request comes from one container. The audit trail kept pace in both runs, and its
ceiling, measured on a backlog, is about 2 300 records per second.

## Known limitations

- account-service, transfer-service, audit-service, notification-service, open-banking-service and the gateway are
  implemented; customer-service is a skeleton. Account information reads are in the log and a metric, not in the
  audit trail (ADR-0026).
- The limit per client address sees one address for every user behind a NAT, and locally Docker's bridge address
  for every browser, so it is set high: it stops floods, not one heavy user (ADR-0015). In compose only the gateway
  reaches the services; with `compose.debug.yml`, or a service run on the host, they can be called directly without
  a limit, and their own token checks still apply.
- A pending reversal request does not expire (ADR-0016); an alarm fires once one has waited a day (ADR-0018).
- Notifications are simulated: there is no customer contact data in P1, so addresses are derived from the account
  id and nothing is delivered. A message can go out twice if a send fails after an earlier one succeeded (at least
  once); its notification id stays the same, so a real provider could drop the copy.
- An event in audit-service's dead-letter topic is missing from the audit trail until it is reprocessed by hand
  (procedure in ADR-0010); `CorebankEventDeadLettered` reports it (ADR-0018). The hash chain is not anchored outside the database, so
  someone with superuser rights who rewrites every record and the chain head is not detected (ADR-0011).
- Transfers and reversals flagged for review (`POSTING_ID_CONFLICT`, `RECOVERY_EXHAUSTED`,
  `POSTING_ALREADY_REVERSED`) have a log line, a table row and an alarm when a queue grows (ADR-0018), but no API
  yet.
- Authentication is being introduced in week 4: account-service, transfer-service and audit-service validate
  Keycloak tokens (ADR-0012), and the internal gRPC API needs TLS and the service account's token (ADR-0013). A user
  administrator can reset customer passwords and set a login's `customer_id`; both are recorded as admin events (ADR-0012).
- Postings on one customer account are serialised by its row lock (a little under 500 per second per account in the
  ADR-0003 measurement). A funding account's balance is a sum over its ledger lines; periodic snapshots are the
  planned answer if that read becomes slow.
- Redis has no persistence and one instance; its passwords reach the containers as environment variables (ADR-0006).
- Kafka's events still carry holder and beneficiary names and IBANs unencrypted (7 days, dead-letter topics 14 days);
  the databases of account-service and transfer-service, Redis and new audit records no longer do (ADR-0014). Kafka
  encrypts them in transit and lets in only its SCRAM users, each limited by ACLs to its own topics (ADR-0025), but
  stores the events as they are. Audit records written before ADR-0014 keep their plaintext message,
  because the trail is append-only. Locally the keys sit in `.env`; production would unwrap them with a KMS or HSM.
- Kafka is one broker without TLS between client and broker certificates (no mTLS): a client proves itself with its
  SCRAM password, which reaches the containers as an environment variable, and the broker keeps its log in the
  container, so recreating it deletes the events (ADR-0025).
- The development gRPC certificates expire (server 90 days, CA 365 days) and are read only at startup: renewing them
  needs `docker compose up -d` again and a restart of the services, and nothing warns before expiry (ADR-0013).
  Production would use cert-manager or a service mesh, with mTLS added below the token check.
- When Kafka refuses a consumer's credentials or access, the consumer consumes nothing until Kafka accepts it again.
  This happens to a Kafka recreated under running services, until kafka-init has created its users again. The
  consumer retries every 10 seconds and continues from its committed offset (ADR-0010). Its health stays UP;
  `CorebankConsumerNotConsuming` fires once it has consumed nothing for 5 minutes (ADR-0018).
- Only PostgreSQL; the Oracle reporting profile comes later (the Oracle image needs extra care on Apple Silicon).

---

## Türkçe özet

corebank-lite; hesap, havale ve çift taraflı defter servislerinden oluşan küçük bir çekirdek bankacılık sistemidir. Para
`BigDecimal` (2 ondalık, HALF_EVEN) ile tutulur, her kayıt borç ve alacak olarak toplamı sıfır olacak şekilde deftere
yazılır, müşteri bakiyeleri hesap id sırasıyla satır kilidiyle korunur, funding bakiyeleri defterden türetilir
(ADR-0003) ve her iş değişikliği aynı veritabanı işleminde outbox tablosuna olay olarak düşer. Olay sözleşmeleri
(`contracts`) sürümlüdür ve ileride aynı repoya `services/aml-monitor/` olarak eklenecek işlem izleme bileşeni
düşünülerek tasarlanmıştır (ADR-0001). Yayınlanan her olay audit-service tarafından bir kez, değiştirilemeyen bir
SHA-256 hash zincirine kaydedilir; `GET /audit/verify` zincirdeki ilk değiştirilmiş, silinmiş ya da sondan kesilmiş
kaydı bildirir (ADR-0010, ADR-0011). notification-service, sonuçlanan, başarısız olan ve ters kayda alınan
havaleleri hesap sahiplerine maskeli IBAN ile simüle edilmiş e-posta ve SMS olarak bildirir. Hesaplar, havaleler ve
ters kayıt talepleri sayfalı listeler olarak okunur: hesap yöneticisi her hesabı, onay ve ters kayıt rolleri her
havaleyi ve ters kayıt kuyruğunu, müşteri yalnız kendi hesaplarını ve havalelerini görür. Sonuçlanmış bir havale 30 gün
içinde, her zaman maker-checker ile ve sabit bir gerekçe koduyla tam tutarı üzerinden ters kayda alınabilir;
gerekçe ve personel kimlikleri müşteriye gösterilmez (ADR-0016). Kimlik Keycloak'tan gelir: işlemi yapan kullanıcı
token'daki `sub` değeridir, roller sabit adlıdır ve aynı kişide çatışan roller bulunmaz; kullanıcı yöneticisi rol
atayamaz (ADR-0012). Yönetim paneli yalnız personel içindir; PKCE'li yetkilendirme kodu akışıyla kendi
istemcisinden giriş yapar ve token'ı yalnız personel rollerini taşır (ADR-0020). Panel, yetkisiz kullanıcıyla
çalışan nginx'te sunulur; gateway'e kendi adresi üzerinden ulaşır, ayarlarını açılışta okur ve her yanıtta yeni bir
nonce'lu sıkı bir içerik güvenliği politikası gönderir (ADR-0022). İç gRPC çağrısı TLS ile şifrelenir
ve transfer-service'in servis hesabı token'ını taşır
(ADR-0013). Hesap sahibinin adı ve TCKN'si veritabanında AES-256-GCM ile şifreli, TCKN ayrıca anahtarlı bir arama
indeksiyle (HMAC-SHA256) tutulur; audit kayıtlarının mesajı da şifrelidir ve zincir anahtarsız doğrulanır (ADR-0014).
İstemciler tek giriş noktası olan gateway'i (`8083`) kullanır: gateway önce istemci adresi başına, token'ı doğruladıktan
sonra da kullanıcı başına istek sayısını Redis'te sınırlar (aşımda 429); servisler token'ı yine kendileri de doğrular
(ADR-0015). Her servis sağlık durumunu ve Prometheus metriklerini yalnız yerel arayüzde dinleyen ayrı bir yönetim
portunda sunar; alarm
kuralları Prometheus'ta, panolar Grafana'dadır (ADR-0018). Bir havale, outbox ve Kafka üzerinden de, tek bir iz
(trace) olarak Jaeger'de izlenebilir; loglar `traceId` içeren JSON satırlarıdır (ADR-0019). Denetim kayıtları
`AUDIT_READ` rolüne sayfalı olarak listelenir; mesajlardaki IBAN'ların yalnız son dört hanesi ve adların yalnız baş
harfleri görünür, her okuma içeriksiz bir erişim log satırı bırakır (ADR-0021). Her gece account-service, müşteri
hesaplarının bakiyesini defterle karşılaştırır ve defteri para birimi ve kayıt başına toplar; her koşu
değiştirilemez biçimde kaydedilir, bir fark bulunursa alarm verir, hiçbir şeyi kendiliğinden düzeltmez; koşular
`AUDIT_READ` rolüne gateway üzerinden `/ops/reconciliation-runs` adresinde sunulur (ADR-0023).
Her pull request ve main'e her push SonarCloud'da analiz edilir; kalite kapısı ("Sonar way", yeni kod) kırmızıysa CI
kırılır. Servisler arası bilinçli kopyalar (yaklaşık %10 tekrar) analizden gizlenmez (ADR-0001).
Bütün sistem tek komutla, `docker compose up -d --build --wait` ile çalışır: servisler Docker içinde kaynaktan
derlenir, her biri `.env`'den yalnız kendi anahtar ve parolalarını alır ve çağırdıkları hazır olunca sırayla başlar
(ADR-0024). Servisler dışarıya kapalı bir iç ağdadır; onlara yalnız gateway ulaşır (ADR-0015).
Kafka yalnız TLS ve servis başına bir SCRAM-SHA-512 kullanıcısıyla bağlantı kabul eder; düz metin port yoktur, parolalar
`.env`'dedir. ACL'ler her servise yalnız kendi topic'lerine yazma ve tükettiği topic'leri kendi grup önekiyle okuma izni
verir; dead-letter topic'leri yalnız admin okur ve 14 gün saklanır (ADR-0025, ADR-0010).
Yerelde çalıştırmak için `.env.example` kopyalanır, README'deki komutlar yalnız eksik anahtar ve parolaları `openssl`
ile üretir ve tek komut her şeyi başlatır; durdurma ve temizleme komutları da oradadır. `docker compose --profile demo
run --rm demo-data` gateway üzerinden sentetik hesaplar ve havaleler açar; "Demo" bölümü panelde onay ve ters kayıt,
denetim izi ve zincir doğrulama, Jaeger'de iz, Grafana ve mutabakat koşusunu adım adım gösterir.
`scripts/load-test.sh`, k6 ile ayrı bir compose projesinde (`corebank-perf`) gateway üzerinden havale yükü üretir:
50 müşteri, ısınma hariç 5 dakika. 40 istek/s'de (bütün limitler varsayılan) havale p95 11,3 ms; 120 istek/s'de (yalnız
test projesinde istemci adresi limiti yükseltildi) 9,0 ms. Hata yok, para korunur ve testten sonraki mutabakat
koşusu fark bulmaz. Ayrıntılar ve makine bilgisi `docs/performance.md`'dedir.
**Kişisel veri işlenmez;** tüm veriler sentetiktir.
