# Inside the local setup

How the compose setup of [Run it](../README.md#run-it) works: networks and ports, keys and certificates, Kafka's
users, monitoring and tracing. The README's "Run it" section has the commands to start, update and stop it.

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

The one-shot service `postgres-databases` gives every service its database and role
(`infra/postgres/create-databases.sh`, ADR-0029) on every `docker compose up`, before any service starts: it creates the role (`<SERVICE>_DB_USERNAME`) and the
database (`<SERVICE>_DB_NAME`) that are missing, sets each role's password from `.env`, hands the database and every
object in it to its role, and takes `CONNECT` from every other role. A data volume created before a service existed
therefore gets that service's database without losing anything, and one from before ADR-0029 has its databases moved
from the shared user to the roles. PostgreSQL's administrator (`POSTGRES_ADMIN_USERNAME`) runs the script; no service
uses it. To look into a database by hand, use the administrator:
`docker compose exec postgres sh -c 'psql -U "$POSTGRES_USER" -d corebank_account'`.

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
| gateway | `8083`: the public entry point for the six APIs below (ADR-0015) | - |
| account-service | `8080`, published only with `compose.debug.yml` (Swagger UI: <http://localhost:8080/swagger-ui.html>) | `9090` (internal, TLS + service token, ADR-0004, ADR-0013; same) |
| transfer-service | `8081`, published only with `compose.debug.yml` (Swagger UI: <http://localhost:8081/swagger-ui.html>) | `9091` payment initiation (internal, TLS + `PAYMENT_INITIATION` token, ADR-0026; same); client of account-service |
| audit-service | `8082`, published only with `compose.debug.yml` (Swagger UI: <http://localhost:8082/swagger-ui.html>) | - |
| open-banking-service | `8084`, published only with `compose.debug.yml` | - (client of account-service's lookups and account information, and of transfer-service's payment initiation) |
| aml-monitor | `8085`, the AML API (`/api/v1/aml`, ADR-0028), published only with `compose.debug.yml` | - |
| itgc-controls | `8086`, the ITGC API (`/api/v1/itgc`, ADR-0033), published only with `compose.debug.yml` | - |
| Keycloak | `8180` (admin console: <http://localhost:8180>, master realm, `KEYCLOAK_ADMIN_*` from `.env`) | - |
| Prometheus | `9095` (<http://localhost:9095>, alert rules under Alerts) | - |
| Grafana | `3000` (<http://localhost:3000>, user `admin`, `GRAFANA_ADMIN_PASSWORD` from `.env`) | - |
| Blackbox exporter | not published; Prometheus reaches it in the compose network to probe Redis's TLS certificate | - |
| Jaeger | `16686` (<http://localhost:16686>, traces); `4318` receives the services' spans (OTLP/HTTP) | - |

**Metrics (ADR-0018).** Every service serves health and Prometheus metrics on a management port of its own, without
a token: account-service `8090`, transfer-service `8091`, audit-service `8092`, gateway `8093`, notification-service
`8094`, open-banking-service `8095`, aml-monitor `8096`, itgc-controls `8097` (for example `docker compose exec account-service curl -s localhost:8090/actuator/health`). Nothing else of
Actuator is exposed, and the API ports and the gateway serve none of it. Compose publishes none of these ports;
Prometheus scrapes them inside the compose network (ADR-0024), and a service run on the host binds its port to
127.0.0.1. Prometheus evaluates the alert rules in `infra/prometheus/rules`: a service down, a scheduled job failing
or not succeeding within its limit, an outbox event
waiting more than 5 minutes for Kafka, the gateway's rate limiter failing open, an event sent to a dead-letter topic,
a review queue growing, a reversal request waiting more than a day for a checker, a certificate expiring within 14
days, the controls' token for GitHub expiring within 14 days (ADR-0033), a control with an open finding that nobody
accepted (ADR-0033), detection or the alert store more than 10 minutes behind (ADR-0028), a failing TLS handshake with Redis, a nightly reconciliation that found the balances and the ledger apart
(ADR-0023), or at the gateway more than 5% server errors, a p95 above one second, or a surge of refused requests (401
and 403, a security alarm). Grafana's dashboard "corebank-lite
overview" shows the services, the firing alerts, HTTP traffic, latency and errors, memory, database connections, Kafka
consumer lag, the scheduled jobs, the outbox backlog, the rate limiter, dead letters, the review queues, the
oldest pending reversal, the certificates, the latest reconciliation and the gateway's refused requests per minute.
"corebank-lite monitoring and controls" shows transaction monitoring (alerts by rule, the backlogs of detection and the
alert store, cases awaiting approval, what was opened and suppressed), every IT control's latest result with its findings,
and the audit trail (the independent check of its chain and index, refused requests). In it a 0 means that nothing
happened; "No data" means a wrong query or a service that is down. The panels "waiting longer than 10 minutes" need ten
minutes of measurements first. Locally no alert is delivered; in production Alertmanager would route them.

**A transaction that hangs (ADR-0028).** Never stop or restart Kafka alone while aml-monitor runs, and do not use
`docker compose restart` for the whole stack: it restarts Kafka first. A commit Kafka is finishing at that moment can
stay open for good, and detection then raises no alert. To restart Kafka with its data:

```bash
docker compose stop aml-monitor kafka
```

```bash
docker compose up -d --wait --no-recreate
```

If `CorebankConsumerNotConsuming` names `corebank.aml-monitor.detection` and its log repeats "Restoration in progress"
with the same position (`docker compose logs aml-monitor | grep Restoration`), list what hangs. The last argument is
in minutes, longer than any transaction here may take:

```bash
docker compose exec kafka /opt/kafka/bin/kafka-transactions.sh --bootstrap-server kafka:19093 --command-config /tmp/kafka/admin.properties find-hanging --broker-id 1 --max-transaction-timeout 1
```

Abort **every** line it prints, `__consumer_offsets` included: together they are one transaction or a few, and detection
reads their events again only if the offsets are taken back with the rest. Fill in topic, partition and start offset:

```text
docker compose exec kafka /opt/kafka/bin/kafka-transactions.sh --bootstrap-server kafka:19093 --command-config /tmp/kafka/admin.properties abort --topic <topic> --partition <partition> --start-offset <start offset>
```

Detection goes on within seconds, without a restart. Only an empty list means it is done.

**Traces and logs (ADR-0019).** Every service sends its spans to Jaeger, so one transfer can be followed from the
gateway through transfer-service and the gRPC posting to account-service, and on through the outbox and Kafka to
audit-service and notification-service: the outbox stores the trace context with each event and the relay passes it
on as a `traceparent` header. Search by service in the Jaeger UI, or paste a `traceId` from a log line. The services
log one JSON object per line (Elastic Common Schema) with `traceId` and `spanId`; pipe the output through `jq` to read
it. A service started without Jaeger running keeps working and drops its spans.

**Identity (ADR-0012).** Keycloak imports the realm `corebank` from `infra/keycloak/realm-export.json` on every start.
It has one synthetic login per role (two AML analysts), all with the password `COREBANK_DEMO_USER_PASSWORD` from
`.env` except the AML staff, whose password is `COREBANK_AML_USER_PASSWORD`, so that P1's demo password does not open
transaction monitoring, the reviewers of the controls on both, whose password is `COREBANK_ITGC_USER_PASSWORD`, and the
information security officers who approve the reviewers' access, whose password is `COREBANK_INFOSEC_USER_PASSWORD`:

| Login | Role | Notes |
| --- | --- | --- |
| `customer1`, `customer2` | `TRANSFER_CREATE` (through the `customers` group) | `customer_id` `c1000000-0000-4000-8000-00000000000{1,2}` |
| `checker1`, `checker2` | `TRANSFER_APPROVE` | |
| `reverser1` | `TRANSFER_REVERSE` | |
| `accountadmin1` | `ACCOUNT_ADMIN` | |
| `useradmin1` | `USER_ADMIN` | manages members of `customers` only; cannot grant roles |
| `auditor1` | `AUDIT_READ` | opens the notes of whitelist entries in the AML API too, on the record (ADR-0031) |
| `amlanalyst1`, `amlanalyst2` | `AML_ANALYST` | P4 (ADR-0028); log in with `COREBANK_AML_USER_PASSWORD` |
| `amlsupervisor1` | `AML_SUPERVISOR` | P4 (ADR-0028); same password; never also an analyst or a transfer role |
| `itgcreviewer1`, `itgcreviewer2` | `ITGC_REVIEWER` | P4 (ADR-0033); two, since nobody reviews their own access; log in with `COREBANK_ITGC_USER_PASSWORD`; never also `USER_ADMIN` or an AML role |
| `infosecofficer1`, `infosecofficer2` | `INFOSEC_OFFICER` | P4 (ADR-0033); decide on the control reviewers' access; log in with `COREBANK_INFOSEC_USER_PASSWORD`; never also `ITGC_REVIEWER`, `USER_ADMIN` or an AML role |

The synthetic third party provider `demo-tpp` is a confidential client with the role `OB_TPP` and the secret
`DEMO_TPP_CLIENT_SECRET` (ADR-0026). The client `audit-service` (secret
`AUDIT_SERVICE_CLIENT_SECRET`) reads the realm's login and administration events into the audit trail and nothing else
(ADR-0035). The client `itgc-controls` (secret
`ITGC_CONTROLS_CLIENT_SECRET`) holds `ITGC_COLLECTOR`: it reads users, events, the audit chain's check and the reconciliation
runs, and changes nothing (ADR-0033). account-service, transfer-service, audit-service, open-banking-service, aml-monitor and
itgc-controls accept only this realm's tokens; the acting user is always the token's
subject, and an `X-Actor-User-Id` header is ignored. A token for scripts (development only; the password grant
is disabled in production; tokens live 5 minutes; needs `jq`):

```bash
token() { curl -s -d client_id=corebank-cli -d grant_type=password -d username="$1" \
  --data-urlencode password="$COREBANK_DEMO_USER_PASSWORD" \
  http://localhost:8180/realms/corebank/protocol/openid-connect/token | jq -r .access_token; }
```

The management panel logs in through its own client, `corebank-panel` (ADR-0020): authorization code with PKCE, for
staff only. Its tokens carry only `TRANSFER_APPROVE`, `TRANSFER_REVERSE`, `ACCOUNT_ADMIN`, `AUDIT_READ`, `AML_ANALYST`,
`AML_SUPERVISOR`, `ITGC_REVIEWER` or `INFOSEC_OFFICER`; a customer or the user administrator is refused at the login form. Keycloak sends its logins back
only to `COREBANK_PANEL_URL` (default `http://localhost:4200`). Refresh tokens work once.

Without a token the APIs answer 401, without the role 403, both as problem details with an `errorCode`. Swagger UI
needs a token too, except on a developer machine: account-service opens it with `SPRING_PROFILES_ACTIVE=local`,
transfer-service with `TRANSFER_PUBLIC_API_DOCUMENTATION=true`, audit-service with
`AUDIT_PUBLIC_API_DOCUMENTATION=true`.

**The token for GitHub (ADR-0033).** ITGC-CM-01 tests the changes on `main` and reads them from GitHub's API, the only
address outside this setup that a service calls. Without a token the control reports `SOURCE_UNAVAILABLE` and the
alarm `CorebankJobFailing` fires for `itgc-cm-01`; everything else works. The token must belong to somebody with access
to the repository named in `change-policy.yml`.

1. GitHub: Settings, Developer settings, Personal access tokens, Fine-grained tokens, "Generate new token".
2. Expiration: 90 days, never "No expiration". Repository access: "Only select repositories", this repository alone.
3. Repository permissions, all "Read-only": Contents, Pull requests, Actions. Metadata comes with them. Nothing else.
4. Add it to `.env` without showing it or leaving it in the shell's history:

   ```bash
   if grep -q "^GITHUB_ITGC_TOKEN=." .env; then echo "already set"; else printf "Token: "; read -rs T; echo; echo "GITHUB_ITGC_TOKEN=$T" >> .env; unset T; fi
   ```

5. Check that GitHub counts it:

   ```bash
   printf 'Authorization: Bearer %s\n' "$(grep '^GITHUB_ITGC_TOKEN=' .env | tail -n 1 | cut -d= -f2-)" | curl -s -D - -o /dev/null -H @- https://api.github.com/rate_limit | grep -i '^HTTP\|^x-ratelimit-limit\|token-expiration'
   ```

   The status alone proves nothing: this repository is public, so GitHub answers 200 without a token too. The token
   counts if `x-ratelimit-limit` is `5000` (without one it is `60`), and `github-authentication-token-expiration` names
   the day it expires.
6. `docker compose up -d --no-deps itgc-controls` gives it to the service.

From 14 days before that day every report of the control warns and `CorebankItgcTokenExpiring` fires. For a new token,
delete the old line from `.env`, repeat the steps and delete the old token on GitHub.

**Gateway (ADR-0015).** Clients call `http://localhost:8083` with the same paths as the services
(`/api/v1/accounts/**`, `/api/v1/transfers/**`, `/api/v1/reversals`, `/audit/**`); any other path gets 403. The
gateway first limits requests per client address (50 per second with a burst of 100, the panel's users by the address
its nginx forwards), then validates the token (`aud` must contain `gateway`; 401 otherwise), then limits requests per
user (the token's subject) in Redis: 20 per second with a burst of 40, transfer writes (every POST under
`/api/v1/transfers`) 5 per second with a burst of 10. Over a limit the answer is 429 `RATE_LIMITED` with
`Retry-After: 1`. If Redis is down, requests pass and a WARN line says so; transfer writes are still refused with 503
by transfer-service's idempotency check. The services check the token again, so the gateway adds a layer and replaces
none. Requests answered 401 or 403 go to the audit trail by way of Kafka; the answer does not wait for that (ADR-0036):

```bash
curl -s -H "Authorization: Bearer $(token accountadmin1)" "localhost:8083/api/v1/accounts/<id>/balance?reason=CUSTOMER_REQUEST"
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
service write only its own topics and read only those it consumes, in groups under its own prefix; aml-monitor's
Kafka Streams application also creates its internal topics under that prefix (ADR-0028). Only admin reads the
dead-letter topics, which keep 14 days (ADR-0010). Published events can be watched
as admin, whose client settings Kafka's container keeps:
`docker compose exec kafka /opt/kafka/bin/kafka-console-consumer.sh --bootstrap-server kafka:19093
--command-config /tmp/kafka/admin.properties --topic banking.accounts.opened.v1 --from-beginning
--formatter-property print.key=true`.

**Kafka's admin password** is stored in Kafka's volume with the other users, so a new `KAFKA_ADMIN_PASSWORD` in `.env`
alone would lock Kafka out of itself. Tell the running Kafka first, then `.env`, then recreate the containers with
`scripts/update-stack.sh`, which stops aml-monitor before Kafka (the services' passwords need none of this:
`kafka-init` gives Kafka a changed one on the next start):

```bash
new_password=$(openssl rand -hex 24)
printf '%s\n' "$new_password" | docker compose exec -T kafka bash /opt/corebank/change-admin-password.sh \
  && sed -i.bak "s/^KAFKA_ADMIN_PASSWORD=.*/KAFKA_ADMIN_PASSWORD=$new_password/" .env && rm .env.bak
scripts/update-stack.sh
```

On kind the first step is `kubectl -n corebank exec -i kafka-0 -- bash /opt/corebank/change-admin-password.sh`. After
`.env`, run `scripts/kind-up.sh` for the Secret, scale `deployment/aml-monitor` to 0, restart `statefulset/kafka` and
scale aml-monitor to 1 again.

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
`accountadmin1` or of `customer1`, whose `customer_id` owns this account; `customer2` gets 404. `accountadmin1` has to say
why (`?reason=` with `CUSTOMER_REQUEST`, `TRANSACTION_REVIEW`, `COMPLAINT` or `INVESTIGATION`; 400 without), and every look
of theirs is in the audit trail, as is `customer2`'s refusal (`eventType=AccountViewed`, ADR-0037).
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
gets 404. Whoever has one of these roles says why, here and in the lists below, with the same `reason` codes as for
accounts, and every look is in the audit trail (`eventType=TransferViewed`, ADR-0037). Looking at the approval queue is
`TRANSACTION_REVIEW`.

`GET /api/v1/transfers` lists transfers newest first, optionally of one `status` (`?status=PENDING_APPROVAL` is the
approval queue), one page at a time (`page` from 0, `size` 1-100, default 20; the answer carries `totalTransfers`).
Users with `TRANSFER_APPROVE` or `TRANSFER_REVERSE` see every transfer; anyone else sees only the transfers they made:

```bash
curl -s "localhost:8083/api/v1/transfers?status=PENDING_APPROVAL&size=50&reason=TRANSACTION_REVIEW" -H "Authorization: Bearer $(token checker1)"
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
  one `correlationId`, `eventType` or subject (below), in pages like the other lists. Each message is decrypted and shown with every
  IBAN cut to its last four digits and every name to the first letter of each part. A `reason` is mandatory
  (`AUDIT_SAMPLING`, `INVESTIGATION` or `EVIDENCE_VERIFICATION`), and each read is itself a record of the chain
  (`eventType=AuditRecordsRead`: who, why, which filter and page, how many; never content). Send the first answer's
  `upTo` with the next pages, or those reads shift them:
  `curl -s -H "Authorization: Bearer $(token auditor1)" "localhost:8083/audit/records?reason=AUDIT_SAMPLING&correlationId=<id>"`.
- Ask what happened to one thing, or who looked at it (ADR-0039): `subjectType` (`ACCOUNT`, `TRANSFER`, `CUSTOMER`, `ALERT`,
  `CASE` or `WHITELIST_ENTRY`) with `subjectId`, its UUID. Who looked at a case:
  `curl -s -H "Authorization: Bearer $(token auditor1)" "localhost:8083/audit/records?reason=INVESTIGATION&subjectType=CASE&subjectId=<id>&eventType=AmlViewed"`.
  `unindexedRecords` says how many records the search may have missed; 503 `SUBJECT_INDEX_NOT_BUILT` means that the index
  is still being built.
- See who logged in, who was refused and who changed a right (ADR-0035): audit-service brings Keycloak's events into the
  same list within a minute, as `eventType=IdentityUserEvent` and `eventType=IdentityAdministrationEvent`, with ids and
  codes only. When Keycloak's container is recreated it loses its events, and the trail says so
  (`eventType=IdentityEventsMissing`); locally that is normal.
- See when and why the index by subject was built (ADR-0039): `eventType=AuditSubjectIndexBuilt`. The first build runs
  seconds after audit-service starts. Another `AUDIT_SUBJECT_INDEX_KEY` in `.env`, or `AUDIT_SUBJECT_INDEX_REBUILD` raised
  by one, builds it again once `docker compose up -d audit-service` has recreated the service.
- Check that index against the chain (ADR-0039), as ITGC-OPS-02 does every six hours:
  `curl -s -H "Authorization: Bearer $(token auditor1)" localhost:8083/audit/subjects/verify` answers `MATCHES`, or
  `DIFFERS` with the first record that is missing or has no reason to be there. It repairs nothing. After looking into a
  difference, raise `AUDIT_SUBJECT_INDEX_REBUILD`.
- Erase old audit messages by destroying their key (ADR-0014, ADR-0039), in this order: put a new key first in
  `AUDIT_PII_KEYS` and recreate audit-service; much later, when the newest message of the old key is past its retention,
  take the old key out, add its id to `AUDIT_DESTROYED_KEY_IDS` and recreate the service again. The trail records it
  (`eventType=AuditPayloadKeyDestroyed`). **Nothing brings those messages back.** A key that is taken out without that is
  a finding of ITGC-OPS-02.
- See what was refused with 401 or 403 (ADR-0036): `eventType=AccessRefused` in the same list. A request with a valid token
  is a record of its own with the user; requests without one are a count for each path template (`kind` `SUMMARY`),
  within about a minute.
- Read the nightly reconciliation runs (ADR-0023): `GET /ops/reconciliation-runs` lists them newest first for
  `AUDIT_READ`, in pages, each with `balanced` and its number of imbalances per check, and
  `GET /ops/reconciliation-runs/{runId}` shows every difference found, never a balance. Locally the job runs at 02:00;
  set `RECONCILIATION_CRON` (a Spring cron, e.g. `0 */5 * * * *`) in `.env` to see runs sooner:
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
  Every read, answered or refused, reaches the audit trail as `AccountInformationRead` with ids only, and is counted in
  `corebank_openbanking_reads_total`; without its record a read is not answered.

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
Sign in as `checker1`, `reverser1`, `accountadmin1` or `auditor1` with the demo password, as `amlanalyst1`,
`amlanalyst2` or `amlsupervisor1` with `COREBANK_AML_USER_PASSWORD`, as `itgcreviewer1` or `itgcreviewer2` with
`COREBANK_ITGC_USER_PASSWORD`, or as `infosecofficer1` or `infosecofficer2` with `COREBANK_INFOSEC_USER_PASSWORD`; a
customer is refused. The menu shows only the
pages the person's roles open:

- **Accounts** (`ACCOUNT_ADMIN`): every account with its balance.
- **Transfers** (`TRANSFER_APPROVE`, `TRANSFER_REVERSE`): every transfer, filtered by status. Reversers can request
  the reversal of a posted transfer, with a fixed reason code.
- **Approvals** (`TRANSFER_APPROVE`): the transfers waiting for a checker, to approve or reject.
- **Reversals** (`TRANSFER_APPROVE`, `TRANSFER_REVERSE`): the reversal queue; checkers decide the pending ones.
- **Audit trail** (`AUDIT_READ`, at `/audit-trail`): the audit records newest first, filtered by correlation id or
  event type, each message as audit-service masks it, once a reason is chosen (recorded with every page), and a button
  that verifies the hash chain.
- The four AML lists below ask for a reason on every visit and take it along to what is opened from them. Every look is
  in the audit trail (`eventType=AmlViewed`, ADR-0038); an analyst's own open case needs no reason.
- **Alerts** (`AML_ANALYST`, `AML_SUPERVISOR`): the alert queue. An alert's page shows its rule's version, the facts and
  its transfers with masked parties; an analyst dismisses it, opens a case or proposes a whitelist entry there.
- **Cases** (`AML_ANALYST`, `AML_SUPERVISOR`): a supervisor's list opens with the closures that wait. A case's page has
  the customer's undecided alerts, the record, notes (opened for a reason), the analyst's steps, the supervisor's
  decision and the report draft, and leads to the customer's risk score.
- **Dismissal reviews** (`AML_SUPERVISOR`): the sampled dismissals, to uphold or overturn.
- **Sanctions whitelist** (`AML_ANALYST`, `AML_SUPERVISOR`): the proposed entries; supervisors decide.
- **Controls** (`ITGC_REVIEWER`, `AUDIT_READ`): the IT general controls (ADR-0033), each with its latest outcome and how
  regularly it ran in the audit period: the interval it should run at, the runs, those without a verdict, the missed ones
  and the longest pause. A control leads to its runs, and a run to its findings, its tests without an answer, its sample
  and what happened before the period.
- **Access reviews** (`ITGC_REVIEWER`, `INFOSEC_OFFICER`, `AUDIT_READ`): the campaigns. A reviewer opens one and decides
  on each account but their own; information security decides on the reviewers'; auditors read the decisions and reasons.
- **Decision notes** (`AUDIT_READ`): the notes of a case or of a dismissed alert, from a control's sample or by id, opened
  for `AUDIT_SAMPLING`; the opening is recorded, and the parties are never shown.
- **Control findings** (`ITGC_REVIEWER`, `AUDIT_READ`): every finding with the time it was opened and resolved.

Every decision asks once more. Those on transfers and reversals send an `Idempotency-Key`, which is reused when the
outcome is unknown. Lists are
paged and filtered through the address bar (`?page=`, `?status=`, `?correlationId=`, `?eventType=`, `?subjectType=` with `?subjectId=`), so a link opens
the same view. The panel's nginx forwards `/api/` and `/audit/` to the gateway, so the browser talks to one origin;
see [frontend/panel/README.md](../frontend/panel/README.md) for development with live reload.
