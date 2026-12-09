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

- Reading or writing a topic needs a password from `.env` and the CA. An authenticated user may still do anything:
  Kafka authorises nothing yet, so the ACLs that give each service only its own topics and groups come next (P1 week
  6, this ADR is amended then).
- The events are encrypted in transit only; the broker stores them unencrypted (ADR-0014's known limit stands).
- The broker keeps its log in the container: recreating it deletes the events, `kafka-init` recreates topics and
  users, and the outboxes do not resend what was published. A volume would keep the data but also the formatted
  metadata, so a changed admin password would need the volume deleted; locally the simpler behaviour wins.
- An existing local `.env` needs the five new passwords before `docker compose up` (README, Run it). `KAFKA_HOST_PORT`
  and `KAFKA_BOOTSTRAP_SERVERS` now default to 9093; an `.env` that names 9092 keeps working, the number is only a port.
- The passwords reach the containers as environment variables, like the other stores' (ADR-0006); production would use
  the platform's secret store, mTLS or OAUTHBEARER, and a managed or replicated cluster.
