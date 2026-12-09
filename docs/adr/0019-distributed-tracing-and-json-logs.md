# ADR-0019: Distributed tracing with OpenTelemetry, across the outbox, and JSON logs

- **Status:** Accepted
- **Date:** 2026-12-07

## Context

A transfer crosses four services and two transports: the client calls the gateway, the gateway calls
transfer-service, transfer-service posts over gRPC to account-service (ADR-0004), and both write events to an outbox
that a relay publishes to Kafka later (ADR-0007), where audit-service and notification-service consume them
(ADR-0010). Metrics (ADR-0018) say that something is slow or failing, not which request it was or where its time
went. The log lines of one request are spread over five processes and say nothing that ties them together.

Two things break the usual automatic propagation:

- The outbox decouples the business transaction from the publish. The relay runs on a schedule, in a thread that
  knows nothing of the request that wrote the event; a Kafka producer instrumentation in the relay would start a new
  trace for every batch.
- Personal data must never reach a log, an event or anything else that leaves the service (CLAUDE.md). Spans are sent
  to a collector, so their attributes fall under the same rule.

The logs are plain text, so a log store cannot filter them by field, and they carry no trace id.

## Decision

**OpenTelemetry through Micrometer Tracing, exported over OTLP/HTTP.** Every service uses Spring Boot's
`spring-boot-micrometer-tracing-opentelemetry`, the OpenTelemetry bridge and the OTLP exporter. The exporter's
OkHttp sender is excluded and the JDK's HTTP client sender used instead: no OkHttp and Kotlin standard library on the
class path for one HTTP call. W3C trace context (`traceparent`) is the only propagation format.

**What is traced automatically:** incoming HTTP requests (Spring MVC and the gateway's WebFlux), the gateway's
downstream calls, the gRPC client and server (Spring gRPC's observation interceptors), and the Kafka listeners of
audit-service and notification-service (`spring.kafka.listener.observation-enabled`), which continue the trace of the
`traceparent` header of the record they receive.

**The outbox carries the trace.** When a service writes an event to its outbox, `CurrentTraceParent` renders the
current span as a `traceparent` value and stores it in the new nullable column `outbox_event.trace_parent` (V11), in
the same row and transaction as the event. The relay adds it to the Kafka record as the `traceparent` header; a row
written outside any trace (none today) gets no header. The relay's `KafkaTemplate` keeps observation off, so that
Spring Kafka does not overwrite the header with the relay's own trace. A consumer's span is therefore a child of the
request that caused the event, however long the event waited in the outbox. The header is not part of the event
contract (ADR-0001): a consumer that ignores it loses nothing, and P4 can use it or not.

**No personal data in spans.** HTTP spans record the method, the route template and the path; every path holds only
UUIDs (no IBAN, no TCKN in any URL), and the query holds only page numbers and sizes, statuses, and the audit trail's
correlation id and event type, each checked against its format. An ArchUnit rule in every service with an HTTP API
keeps it so (Tests below). Paths and queries also reach access logs, proxies and browser history, so the rule protects
more than spans. No database statements
are traced, so no SQL parameter reaches a span. Kafka spans record the topic, partition and offset, never the key or the
value. Adding an instrumentation that records payloads or statements needs a new decision.

**Sampling and the collector.** Locally every trace is kept (`TRACING_SAMPLING_PROBABILITY`, default `1.0`) and sent to
Jaeger in docker compose (`OTLP_TRACES_ENDPOINT`, default `http://localhost:4318/v1/traces`); Jaeger keeps traces in
memory and shows them at <http://localhost:16686>. Both its ports are published on 127.0.0.1 only. A service whose
collector is unreachable keeps working: the exporter drops spans in the background. Spring Boot configures trace
propagation only while export is on (`management.tracing.export.enabled`): with export off, a service neither reads an
incoming `traceparent` nor writes one. So export is never switched off as a whole; the tests that need propagation
(`@AutoConfigureTracing`) switch off only the OTLP exporter (`management.tracing.export.otlp.enabled=false`). The
end-to-end environment runs Jaeger and sends every service's spans to it.

**JSON logs.** Every service writes its console log as Elastic Common Schema JSON
(`logging.structured.format.console: ecs`), one object per line, with `traceId` and `spanId` from the current
span and the `correlationId` of the request.
The logging context also holds the actor's user id, put there to be copied into events; account-service and
transfer-service exclude it from the JSON (`logging.structured.json.exclude`), so a log line carries no user id, as with
the text format before.

**User ids in the other services' logs.** The gateway, audit-service and notification-service put nothing in the
logging context: none of them writes events, so none needs the actor there, and an exclusion would configure a field
that never exists. Their lines carry no user id: the gateway's names no user even when it lets a request through
without a rate limit check, and notification-service's name event and transfer ids only. The one deliberate exception
is audit-service's access line for reads of the audit trail, which names the reader (`reader=`): who looked at the
trail is the audit evidence itself (ADR-0021). An ArchUnit rule refuses the logging context (`org.slf4j.MDC`) in those
three services, so a future need for it starts with the same exclusion as in account-service and transfer-service. Spring Boot's JSON writer escapes quotes, backslashes and control characters but leaves other
characters as they are, so the tests that look for a holder's name or TCKN in the output (and the end-to-end check of
every container's log) still find them if they ever appear.

## Options considered

| Option | For | Against |
| --- | --- | --- |
| **Micrometer Tracing with the OpenTelemetry bridge, OTLP (chosen)** | Spring Boot's own integration: HTTP, gRPC and Kafka observations already exist; the same observations feed metrics; OTLP is accepted by every collector | Two layers of API (Micrometer and OpenTelemetry) to understand |
| OpenTelemetry Java agent | Instruments everything without code | A second, opaque instrumentation next to Micrometer's; records SQL statements and more by default, which would have to be audited for personal data; an agent jar in every image |
| Micrometer Tracing with the Brave bridge, Zipkin | Simpler exporter | Zipkin's format instead of the OTLP standard; P4 and a production platform would expect OTLP |
| Let the relay's Kafka instrumentation create the header | No new column | The trace would start at the relay, not at the request; the consumer could never be linked to its cause |
| Put the trace id into the event payload | Visible to every consumer | Changes the versioned contract (ADR-0001) for an operational concern; a header is the place for transport metadata |
| Plain text logs with the trace id in the pattern | No change in how logs look | A log store would have to parse the lines; fields such as the level or the logger could not be filtered reliably |

## Consequences

- A trace links the client's request to the consumers' work even when the relay published the event minutes later.
- One more column in both outboxes and one more header on every event; old rows without a value are published
  without the header.
- Logs are harder to read in a terminal; `jq` or a log viewer helps. Week 6's log collection can index them as they
  are.
- Jaeger is licensed under Apache-2.0 and the OpenTelemetry Java libraries too (Micrometer Tracing: Apache-2.0).
  Jaeger's in-memory store is a local aid only; production would send OTLP to the platform's collector and sample
  less.
- Switching tracing export off with `MANAGEMENT_TRACING_EXPORT_ENABLED=false` would also stop propagation and leave
  the outbox column empty; to stop sending spans, use `MANAGEMENT_TRACING_EXPORT_OTLP_ENABLED=false`.
- gRPC propagation relies on Spring gRPC's auto-configured interceptors, proven by `TraceE2EIT` (below).

## Tests

- `TraceE2EIT` (end-to-end): one transfer, started with the test's own `traceparent`, is one trace in Jaeger with
  spans of the gateway, transfer-service, the `LedgerService/PostTransfer` call on both sides, and the consumers in
  audit-service and notification-service. It waits until every service and both ends of the gRPC call are in the trace,
  since services export spans in batches and a span only when it ends. No span holds the transfer's names or IBANs.
- `TracingIT` (transfer-service) and the outbox relay tests (`KafkaOrderedSenderTest`, `OutboxRelayIT` in
  `libs/outbox` since 2026-12-10): a request's trace is stored with its events and sent as the Kafka header.
- `AuditTrailIT`, `NotificationIT`: a consumer's log lines carry the trace id of the request that caused the event.
- `ArchitectureTest` in account-service, transfer-service and audit-service (`PersonalDataInUrlRules`, with
  `PersonalDataInUrlRulesTest` showing that it refuses an IBAN-named path variable, text in a path, a TCKN-named or
  email-named query parameter and free text in the query): a path variable is a UUID; a query parameter is a number,
  a boolean, an enum, a UUID, or `correlationId` / `eventType` as text; no path or query parameter is named like
  personal data. notification-service has no HTTP API and the gateway no controllers. The panel's
  `url-parameters.spec.ts` checks that every list request sends only those parameters, and that a name, an e-mail
  address or an IBAN typed into the correlation filter is not sent.
- JSON lines without user ids: `ReconciliationIT` (account-service) and `TracingIT` (transfer-service) write lines
  while the logging context holds a user, and neither the field nor the id appears; `RedisUnavailableIT` (gateway),
  `AuditRecordsIT` and `NotificationIT` check their lines too. `ArchitectureTest` in the gateway, audit-service and
  notification-service refuses the logging context.
- `PersonalData` (end-to-end): no container's log holds any name, TCKN or IBAN the tests sent.
