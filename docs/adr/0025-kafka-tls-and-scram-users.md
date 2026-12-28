# ADR-0025: Kafka accepts only TLS with a SCRAM user per service

- **Status:** Accepted
- **Date:** 2026-12-09

## Context

Kafka carries every event of the system, and the transfer events carry holder and beneficiary names and IBANs, which
consumers (P4's transaction monitoring among them) need (ADR-0001, ADR-0014). Until now the broker had plaintext
listeners without authentication: anything on the compose network, and any process on the host through the loopback
port, could read every topic and publish to any of them, including fake transfer events the audit trail would record.
The other stores already demanded more: PostgreSQL a password, Redis TLS and named users (ADR-0006), the internal gRPC
API TLS and a service token (ADR-0013).

## Decision

**TLS and SCRAM-SHA-512 on every client listener.** The single KRaft broker has two listeners for clients, both
`SASL_SSL` with the `SCRAM-SHA-512` mechanism: `INTERNAL` at `kafka:19093` for the containers and `EXTERNAL` at
`localhost:9093` (`KAFKA_HOST_PORT`, loopback only) for the host. No listener accepts plaintext. The controller
listener remains plaintext but is bound to `127.0.0.1` inside Kafka's container, so nothing outside it reaches it; the
broker talks to itself over `INTERNAL` as `admin`.

**One user per service, passwords from `.env`.** `admin` is the broker's own user. SCRAM users live in the cluster
metadata, so no client could authenticate to create the first one; `infra/kafka/start-kafka.sh` adds `admin` while it
formats the storage (`kafka-storage.sh format --add-scram`). `kafka-init` (`infra/kafka/init-kafka.sh`) then logs in as
`admin`, creates the topics and one user per service: `account-service`, `transfer-service`, `audit-service`,
`notification-service`, each with `KAFKA_<SERVICE>_PASSWORD`. Each service receives only its own password, sets
`spring.kafka.security.protocol: SASL_SSL` and trusts only the development CA (a PEM trust store). SCRAM was chosen over
PLAIN, which sends the password itself, and over mTLS, which would need a client certificate and key per service and
their rotation; SCRAM keeps the secret handling of the other stores, a password per user in `.env`.

**The same CA.** `certs-init` (`infra/tls/generate-dev-certs.sh`) issues Kafka's server certificate with the names
clients dial (`kafka`, `localhost`, `127.0.0.1`) from the development CA of ADR-0013, and hands it to Kafka in a volume
only Kafka mounts. The blackbox exporter probes `kafka:19093` like Redis, so the certificate alarm of ADR-0018 covers
Kafka too.

**The image's start script is not used.** The `apache/kafka` image configures itself from environment variables but
cannot add a SCRAM user while formatting, and its TLS path assumes Java key stores with password files.
`start-kafka.sh` writes the broker's settings itself, joins the PEM key and certificate into one key store file, and
keeps an admin client's settings at `/tmp/kafka/admin.properties` for the health check and for operators. The end-to-end
tests run the same two scripts.

**Integration tests stay on a plain broker.** The services' Testcontainers tests check the relay's and the consumers'
logic; Spring Boot's Testcontainers connection sets `PLAINTEXT` for that broker, so the services' SASL settings go
unused there. The secured path is tested end to end: every flow passes over `SASL_SSL`, and `KafkaSecurityE2EIT` shows
that each service user is accepted while a wrong password, an unknown user, a client without credentials and a
plaintext client are refused on both listeners, and that the controller cannot be reached from the network.

## Consequences

- Reading or writing a topic needs a password from `.env` and the CA, and since the amendment below an ACL as well.
- The events are encrypted in transit only; the broker stores them unencrypted (ADR-0014's known limit stands).
- The broker keeps its log in the container: recreating it deletes the events, `kafka-init` recreates topics and
  users, and the outboxes do not resend what was published. A volume would keep the data but also the formatted
  metadata, so a changed admin password would need the volume deleted; locally the simpler behaviour wins. (Replaced on
  2026-12-24 by the last amendment.)
- An existing local `.env` needs the five new passwords before `docker compose up` (README, Run it). `KAFKA_HOST_PORT`
  and `KAFKA_BOOTSTRAP_SERVERS` now default to 9093; an `.env` that names 9092 keeps working, the number is only a port.
- The passwords reach the containers as environment variables, like the other stores' (ADR-0006); production would use
  the platform's secret store, mTLS or OAUTHBEARER, and a managed or replicated cluster.

## Amendment: access control lists (2026-12-09)

Authentication alone let every service user read and write every topic: notification-service's password could
publish a fake posted transfer, which the audit trail would record as real. Kafka now authorises each request with
KRaft's `StandardAuthorizer` and `allow.everyone.if.no.acl.found=false`: what no ACL allows is refused.
`infra/kafka/acls.sh`, run by `kafka-init` after the users, grants:

| User | May |
| --- | --- |
| `account-service` | write topics starting `banking.accounts.`; idempotent writes |
| `transfer-service` | write topics starting `banking.transfers.`; idempotent writes |
| `audit-service` | read topics starting `banking.accounts.` and `banking.transfers.` in groups starting `corebank.audit-service.`; write `banking.dlt.audit-service` |
| `notification-service` | read `banking.transfers.posted.v1`, `.failed.v1` and `.reversed.v1` in groups starting `corebank.notification-service.`; write `banking.dlt.notification-service` |

Producers get their area by prefix, so a new event version (`.v2`, ADR-0001) needs no new ACL; the consumers' group
prefix is ADR-0010's naming rule. Nobody but `admin` reads a dead-letter topic: reprocessing is an operator's task. P4's
`aml-monitor` gets no user and no ACL now; it will need read on the topics it monitors in groups starting
`corebank.aml-monitor.`, which the P4 handover notes list.

The super users are `admin` and `ANONYMOUS`. The broker registers with its own controller over the plaintext
controller listener, where it has no name; that listener is bound to `127.0.0.1` inside Kafka's container, and every
client listener authenticates, so no client can be `ANONYMOUS`. A controller listener with SCRAM would need the
credentials before the metadata that holds them is loaded, and one with TLS client certificates a second kind of
credential; neither adds protection while the controller cannot be reached from outside the container.

`KafkaAccessControlE2EIT` pins each grant with a refused counterpart: notification-service and account-service cannot
publish a transfer event, a consumer cannot write another service's dead-letter topic or read it, and
notification-service cannot read outside its group prefix or a topic it does not consume.

## Amendment: a faster set-up (2026-12-10)

Every call of Kafka's command-line tools starts a JVM and logs in over TLS, one to two seconds. `kafka-init` made 49
of them one after the other (two per topic, one per user, one per ACL), and on CI runners it took 77 to 115 seconds
against the end-to-end tests' limit of two minutes; one more topic made main's end-to-end job fail once. The set-up
now makes fewer calls and runs independent ones side by side, with the same result:

- **Topics:** one call reads every topic's retention; only missing topics are created (with their retention), and
  an existing topic's retention is changed only where it differs. A fresh broker needs 14 calls, a set-up one 1.
- **ACLs:** a call grants one set of operations on one set of resources of one pattern type to one set of users, so
  grants sharing all of these are one call: audit-service's three topic prefixes, notification-service's three
  topics, and the idempotent-write right of all five users. 10 calls instead of 18; the grants are unchanged
  (compared ACL by ACL before and after).
- **In parallel:** `infra/kafka/kafka-calls.sh` ran at most four calls at a time (each tool
  may take 256 MB of heap) and kept each call's output; once all had ended it reported every failed call with its
  error line, and a broker without an authorizer still got the command that recreates it (one process since
  2026-12-28, below).

Measured on the same machine with four CPUs for `kafka-init`: 55.0 s before, 18.0 s after on a fresh broker, 11.3 s
when everything exists; in CI's end-to-end job 40.8 s, after 77 to 115 s before. The end-to-end tests keep their
two-minute limit, now about three times CI's time: a slow runner still passes, and a set-up that grows slow again
fails rather than being hidden by a larger limit.

## Amendment: payment topics (2026-12-13)

open-banking-service also writes the `banking.payments.` prefix (`PaymentInitiated`, `PaymentClosed`, ADR-0026), and
audit-service reads it, merged into the existing calls (still 10). No other service reads or writes it; checked by
`KafkaAccessControlE2EIT` (transfer-service may not publish a payment event, audit-service reads the topic).

## Amendment: Kafka keeps its data in a volume (2026-12-24)

"The simpler behaviour wins" was decided for P1, whose consumers keep all they need in their databases. Nobody asked
again when P4 came, and P4 keeps in Kafka what no database has: detection's windows of up to 72 hours (changelog
topics), the whitelist detection reads, and the dead letters of 14 days. Every update threw these away without a word, so
a pattern that spanned an update raised no alert. The owner asked whether this was a decision; it was not.

- **A volume,** `kafka-data` (`p4-kafka-data` in P4's own project), at the image's own `/var/lib/kafka/data`. On
  Kubernetes a StatefulSet with a volume claim (ADR-0027). It belongs to the databases: delete both or neither.
- **The admin password** is in the storage. `infra/kafka/change-admin-password.sh` changes it in the running broker,
  reading the new one from standard input; Kafka then restarts with it (`docs/inside-the-setup.md`). The services' users
  are set by `kafka-init` on every start, as before.
- **Stop detection first.** A transaction left open by a stop used to go with the log; now it stays (ADR-0028).
- **The volume can still be lost.** Then the topics start empty, and only the whitelist comes back by itself, from
  aml-monitor's database (ADR-0031). The outboxes do not send again what they sent.
- **A first update** from a revision without the volume starts Kafka empty once more. Nothing moves the old log.

**Tests.** `scripts/kafka-continuity.sh` notes topics' ends, consumer offsets, a dead letter per consumer, two of a
pattern's three transfers and a whitelisted match, and looks for all of it afterwards. `compose-smoke.sh` runs it around
new containers of Kafka and aml-monitor, `compose-upgrade-smoke.sh` around an update and then without the volume, and
`scripts/kind-kafka-storage.sh` checks the volume claim and the password change on kind.

## Amendment: the gateway's user (2026-12-27)

A user `gateway` (`KAFKA_GATEWAY_PASSWORD`) writes `banking.access.refused.v1` and may do nothing else: it reads no
topic and has no consumer group (ADR-0036). audit-service reads that topic. Nobody else may read or write it.

## Amendment: the access checks run in one client process (2026-12-27)

`KafkaAccessControlE2EIT` tried each right with a command-line tool of its own, a JVM and a login each time. About 60
tries took 160 to 219 seconds in CI, in a job whose tests had come to 713 of the 900 seconds they may take. All tries
are now made by one process, `AccessProbe`, in a container on the services' network. No check was dropped:

- **Each try is made as the user it is about.** A client is made from that user's credentials for one try only, over
  SASL_SSL with SCRAM as before. `everyTryReachesTheBrokerAsItsOwnUser` holds it to that: the broker's own log of
  refused requests must name the user that was tried, for every user there is.
- **Only "not authorized" is a refusal.** The tools' output was searched for the word; now the client's exception
  decides. A try that times out or cannot log in is neither allowed nor refused, and the test fails.
- **An empty topic counts as read once a fetch is answered,** since Kafka refuses the fetch, not only the messages. The
  tool waited eight seconds for a message instead.
- **A failure names the right:** `infra/kafka/acls.sh must not allow this: User:gateway produce
  banking.transfers.posted.v1`.

Checked by giving three rights too many for one run: Write on `banking.transfers.posted.v1` to the gateway, Read on
`banking.transfers.requested.v1` to notification-service, and Delete on `banking.transfers.posted.v1` to aml-monitor.
Exactly the three tests about them failed, each naming its right.

On the same machine the tests themselves took 126 seconds before and 36 seconds after, without the environment's
start. The test tries what it lists: a right too many that no test tries is still not found.

## Amendment: the set-up is one process (2026-12-28)

The faster set-up of 2026-12-10 still started one JVM per topic, user and grant line, and P4 brought more topics and grants. In CI
`kafka-init` was back at 69 to 117 seconds against the end-to-end tests' limit of two minutes, and on 2026-12-28 one job
failed at the limit before its first test. More calls side by side would only have moved the day it happened again.

- **One client does all of it.** `KafkaSetup` (`infra/kafka/setup`, Java, the JDK and Kafka's client only) asks Kafka's
  admin API for everything that is missing in a few requests. Kafka's own tools cannot: each takes one topic or one user a
  call. The image has no compiler, so `infra/kafka/Dockerfile` compiles the sources in a stage of its own, against the
  client of the same image. The Maven module checks and tests them like any other code.
- **The scripts stay the place to read.** `init-kafka.sh` has the users and settings; `acls.sh` lists the grants, one a
  line, in the words of `kafka-acls.sh`. A line that is not understood stops the set-up.
- **A second run changes nothing.** Until now every start wrote every password again, with a new salt: eight records in
  Kafka's metadata for nothing. `KafkaSetup` first logs in as the user, and writes the password only if Kafka refuses it.
  After a changed password, Kafka's log therefore shows one failed login of that user.
- **As before:** a setting that differs is corrected, other settings stay, partitions are never changed, and a grant that
  is no longer listed is not taken away. Every failure of a step is named, and the next step does not start.
- **Passwords** no longer stand on the command line of a process in the container.

Checked on two fresh brokers, one per version, with `docker-compose.yml`'s settings and again with
`docker-compose.p4.yml`'s: topics, partitions, every effective setting of every topic, users and grants are the same (39
topics with 117 partitions, 9 users, 63 grants; P4 alone 16, 3 and 66). The new version on the broker the old one had set
up, and a second run of it, added no record to Kafka's metadata log.

Measured on the same machine: 23.3 s before and 0.7 s after on a fresh broker, 11.4 s and 0.9 s when everything exists.
The end-to-end tests' limit is one minute now, so that a set-up that grows slow again fails long before it is a problem.
`KafkaSetupIT` covers creating, correcting and failing, `KafkaSetupE2EIT` the second run over SASL_SSL.
