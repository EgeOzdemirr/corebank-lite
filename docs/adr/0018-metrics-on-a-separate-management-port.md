# ADR-0018: Metrics on a separate management port, Prometheus rules and Grafana

- **Status:** Accepted
- **Date:** 2026-12-07

## Context

Week 5 makes the system observable. The notes of weeks 3 and 4 ask for alarms: dead-letter events, review queues,
failed jobs, long-pending reversals, certificates about to expire. All of them need metrics first, a place that
evaluates rules on them, and a screen that shows them.

Three constraints shape where the metrics are served:

- The API ports are protected by Keycloak tokens (ADR-0012) and the gateway is the clients' only entry point
  (ADR-0015). A metrics scraper is not a user; giving it a token would mean a service account, a secret, and a
  token check on every scrape.
- Actuator can expose much more than metrics: environment, beans, heap and thread dumps. Any of them on a public
  port would leak configuration or personal data in memory.
- notification-service had no HTTP server at all (ADR-0010 consumers only).

## Decision

**Every service serves Actuator on a management port of its own, separate from its API port:** account-service 8090,
transfer-service 8091, audit-service 8092, gateway 8093, notification-service 8094 (its only HTTP port; it gains a
web server for nothing but this). Only two endpoints are exposed: `health` (with the liveness and readiness groups for
week 6's container platform) and `prometheus`. Health never shows details or components, only the status.

**No token on the management port; access is limited by where it listens.** A service run on the host binds it to
127.0.0.1 (`MANAGEMENT_BIND_ADDRESS`); docker compose never publishes it and the gateway never routes it. The
images set `0.0.0.0`, because in a container the platform's network rules decide who reaches it (week 6). Spring Boot
applies a service's security filter chains to the management port too, so each service has a
`ManagementSecurityConfig` (in `libs/security` for the servlet services since 2026-12-10, ADR-0001), a chain matched
only on Actuator paths and ordered first, that lets `health` and
`prometheus` through and denies everything else. On the API port Actuator paths do not exist: they fall to the API's
own chain and answer 401 (no token), 403 or 404. `ManagementEndpointsIT` in every service checks both ports.

**Redis does not decide health.** The gateway's rate limiter lets requests through without Redis (ADR-0015) and
transfer-service keeps serving reads (ADR-0006); a DOWN health status would take them out of a load balancer for
something they survive by design. Spring Boot's Redis check also runs `INFO`, which their ACL users may not run, so
it would report DOWN even with Redis up. The Redis health check is off in both; Redis outages show in their HTTP and
limiter metrics instead. The database is still part of health.

**Metrics carry no personal data.** Spring's HTTP metrics label requests by URI template (`/api/v1/accounts/{id}`),
never by the path; a test in account-service opens an account and checks the scrape for its name, TCKN, IBAN and id.
Every series carries an `application` tag, so one Prometheus can tell the services apart. HTTP latency is recorded as
histogram buckets, so percentiles can be computed across instances.

**Prometheus evaluates the alert rules; Grafana shows them; nothing delivers them locally.** Both run in compose and
listen only on the host's loopback interface: Prometheus at 9095 (9090 is account-service's gRPC port), Grafana at
3000 with an admin password from `.env`, no sign-up, no anonymous access, no usage reports. Prometheus reaches the
services' management ports by service name inside the compose network, where nothing publishes them (ADR-0024;
before, the services ran on the host and Prometheus went through `host.docker.internal`). A service run on the host
binds its management port to the loopback interface and is not scraped. Rules live in `infra/prometheus/rules`, each with
a unit test in `infra/prometheus/tests`; CI's "Monitoring rules" job runs `promtool check config`, `check rules` and
`test rules` with the same image compose runs. The Grafana data source and dashboards are provisioned from
`infra/grafana`; the files are the source of truth and UI edits are not kept. The overview dashboard has a table of
firing alerts.

**In production, Alertmanager delivers the alerts.** Prometheus would send firing alerts to Alertmanager, which
groups, silences and routes them (on-call pager for `severity: critical`, a team channel for `warning`). It is left
out locally because there is nobody to page and its routing would be untested configuration.

The first rule, `CorebankServiceDown`, fires when a service has not answered a scrape for two minutes. The alarms
the earlier weeks asked for follow below, each with its metric and rule test.

### Scheduled jobs, the outbox and the rate limiter

Every scheduled job (the two outbox relays and cleanups, posting recovery, approval expiry) runs through
`ScheduledJobMetrics` (shared library `libs/jobs` since 2026-12-10, ADR-0001), which records the run's duration per outcome, the times of its last success and last failure
(zero until there is one), since when the instance watches the job, and how long the job may go without a success
(`corebank.jobs.monitoring.stale-after`; a job missing there, or a limit of 7 days or more, stops the startup). A
run skipped because another instance holds the ShedLock lock never starts, so it is neither a success nor a failure. Two alarms read these series, always over all instances of a service:

| Alarm | Fires when | Why not simpler |
| --- | --- | --- |
| `CorebankJobFailing` (warning, after 1 minute) | the newest failure is newer than the newest success | Alarming on any increase of the failure count would fire on every Kafka hiccup of the relay (it runs every 500 ms), and a short window would miss the daily expiry's failure; this alarm stays on until a run succeeds, and failures that alternate with successes never last the minute |
| `CorebankJobStale` (critical) | no success within the job's limit, measured from Prometheus's history (below) | Catches what a failure alarm cannot: a job that never gets its lock, is not scheduled at all, or fails again only after a restart |

Every series exists from startup (zero runs, no failure), so the first failure is a change Prometheus can see.

**Restarts.** The times live in the service's memory and start again at zero after a restart. Measured from the
current values, a restarted broken daily job would look fresh until its limit (26 hours) had passed again, and could
be restarted into silence for ever. The staleness clock therefore comes from Prometheus's history: the recording
rule `corebank:jobs_stale_since_seconds` takes the newest success of the last 7 days over all instances and restarts
or, if there was none, the earliest start of an instance watching the job in those 7 days. That earliest start is the
start-up tolerance: a new job has its full limit for a first success, counted from the first start, not from each
restart. The rule tests cover the three cases: a broken job restarted after its last success (stale 30 minutes after
that success, not after the restart), a job that never succeeds across two restarts (stale 30 minutes after the
first start), and a healthy job restarted (quiet). The 7 days bind two settings: a stale-after limit must be shorter
(the services check it at startup), and Prometheus must keep at least that much (`PROMETHEUS_RETENTION`, default 7
days). `CorebankJobFailing` uses the current values only: after a restart a broken job fires again once it fails
again, within seconds for the frequent jobs; until a daily job's next run, `CorebankJobStale` covers it. The
outbox relay handles Kafka errors itself and retries; to make an outage visible, a relay run in which Kafka did not
acknowledge an event it was sent counts as failed. The age of the oldest unpublished outbox event is read from the
database at every scrape and alarmed above 5 minutes (`CorebankOutboxBacklogOld`), which also covers a relay that
succeeds but cannot keep up. The gateway counts the requests its rate limiter let through without a check because
Redis did not answer; `CorebankRateLimitFailingOpen` fires when that goes on for 2 minutes. The job tag is `task`,
because Prometheus gives the label `job` to the scrape job.

### Dead letters and work waiting for a person

| Alarm | Reads | Fires when |
| --- | --- | --- |
| `CorebankEventDeadLettered` (critical) | `corebank_consumer_dead_lettered_total` of audit- and notification-service | the counter rose in the last 24 hours |
| `CorebankConsumerNotConsuming` (critical, after 5 minutes) | `corebank_consumer_consuming{listener, consumer}` of audit- and notification-service | a consumer is retrying after Kafka refused it, or has stopped (amendment of 2026-12-13) |
| `CorebankReviewQueueGrowing` (warning) | `corebank_review_queue_size{queue, reason}` of transfer-service | a queue is longer than at some point in the last 24 hours |
| `CorebankReversalAwaitingApproval` (warning) | `corebank_reversals_awaiting_approval_oldest_age_seconds` | the oldest reversal request waits longer than `corebank.monitoring.reversal-approval-alert-after` (24 hours) |
| `CorebankLedgerImbalance` (critical) | `corebank_reconciliation_imbalances{check}` of account-service, read from the database | the latest nightly reconciliation found a stored balance that differs from its ledger, or ledger lines that do not add up to zero (ADR-0023) |

**Dead letters survive restarts.** The counter lives in memory and starts again at zero after a restart, so the alarm
uses `increase`, which reads a fall to zero as a reset and counts on from there; comparing the current value, or
`delta`, would end the alarm with every restart. Increase sees only changes between samples, so the counter is
registered at zero on startup: a counter that appeared with the first dead letter would start at one, a step no
sample shows. For the same reason it has no topic label (one series per topic would appear only with that topic's
first dead letter); the topic and event id are in the ERROR line the consumer writes for each dead letter (ADR-0010).
One case stays invisible: a restarted service that dead-letters exactly as many events before its first scrape as it
had counted before the restart. The rule tests cover a dead letter, a restart during the alert, a restart alone,
a dead letter after a restart, and one before the first scrape after a restart.

**The queues and the pending reversal come from the database**, read at every scrape like the outbox backlog, so a
restart changes nothing. Review queue rows are never removed today; a queue that only shrinks or stays as it is
stays quiet, and settling cases later (the panel, roadmap) will not fire it. The pending reversal limit is exported
next to the age, as the job limits are, so the rule needs no copy of it. A reversal request has no expiry (ADR-0016),
so without this alarm a forgotten request would wait for ever. The 24 hours keep a request made late in the
afternoon from firing overnight; over a weekend it fires on Saturday, which is meant.

**Alarms on one-off events stay for a day.** A dead letter and a review queue addition are single events; an alarm
that fired for one evaluation would be gone before anyone looked at the Grafana table, as nothing delivers alerts
locally. Each of the two stays for 24 hours after its event; with Alertmanager in production a shorter window and
delivery would replace that.

### The gateway: server errors, latency and refused requests

Every client request passes the gateway, so its `http_server_requests_seconds` is what clients experience. The timer
counts requests the security filter refuses (401, 403) as well as routed ones, with their status, and keeps histogram
buckets for percentiles (`GatewayRequestMetricsIT`). Actuator paths are left out of every rule. No label names a user
or an address: the series carry only service, route, method and status.

| Alarm | Fires when | Why so |
| --- | --- | --- |
| `CorebankGateway5xxRateHigh` (warning after 5 minutes, critical after 15) | more than 5% of the answers over 5 minutes are 5xx, at one request a second or more | A share, not a count, so a busy hour does not alarm on the same error rate a quiet one has; below one request a second a few errors would cross 5% |
| `CorebankGatewayLatencyHigh` (warning, after 10 minutes) | the p95 over all instances' buckets is above one second | Includes the services behind the routes, so it is what a client waits; buckets, not per-instance percentiles, so instances add up |
| `CorebankGatewayAuthFailureSurge` (warning, `category: security`, after 2 minutes) | 401 and 403 come at more than 30 a minute and more than three times the average of the hour before | Trying tokens and probing paths show as a jump; a fixed threshold alone would fire on a busy day's expired sessions, a ratio alone on three refusals instead of one |
| `CorebankGatewayAuthFailuresHigh` (warning, `category: security`, after 30 minutes) | 401 and 403 stay above 30 a minute | The surge compares with the hour before, which catches up with a rate that stays high; this one keeps reporting it |

| `CorebankGatewayRequestsWithoutToken` (warning, `category: security`, after a minute) | one path template has more than 20 requests a minute without a valid token | Brute force or a scan; faster than the two above, and it names the path (ADR-0036) |
| `CorebankGatewayRefusalsNotRecorded` (warning, `category: security`, after 5 minutes) | Kafka does not take the records of refused requests | They wait in memory, so there is time to repair it (ADR-0036) |
| `CorebankGatewayRefusalsLost` (critical, `category: security`, for a day) | refusals did not fit into that memory | The audit trail cannot show this gap itself (ADR-0036) |

The thresholds are the owner's decision for P1 (week 6, K20); production would set them from measured traffic. A
counter reset by a restart is neither a surge nor a burst of errors (`rate` reads the fall as a reset; rule tests).

### Certificates

Spring Boot reports every SSL bundle a service loaded, key store and trust store, as `ssl_chain_expiry_seconds`
(seconds left, negative once expired): account-service's gRPC server certificate, and the development CA in
transfer-service's and the gateway's trust stores. It reads the certificate the service holds, not the file on disk,
so after a renewal the alarm stays until the service is restarted, which is when the new certificate takes effect
(ADR-0013). Redis's server certificate is in no bundle, so a blackbox exporter in compose opens a TLS connection to
Redis for Prometheus, trusting only the development CA and the name `redis`, and reports the certificate's expiry from
the handshake; it never authenticates and is reachable only inside the compose network. The recording rule
`corebank:certificate_expiry_seconds` brings both into one series per service, bundle and source (key store, trust
store, server).

| Alarm | Fires when |
| --- | --- |
| `CorebankCertificateExpiring` (warning) | a certificate expires within 14 days, when `infra/tls/generate-dev-certs.sh` starts replacing it |
| `CorebankCertificateExpiring` (critical) | within 3 days, or already expired |
| `CorebankTlsProbeFailing` (critical, after 2 minutes) | the TLS handshake with Redis fails (down, certificate expired, another CA) or the exporter does not answer; the expiry is then unknown |

Certificates are read at startup and from the handshake, so restarts change nothing. CI checks the exporter's
configuration with its compose image next to the Prometheus rules.

## Options considered

| Option | For | Against |
| --- | --- | --- |
| **Separate management port, no token, health and prometheus only (chosen)** | Nothing to authenticate on a scrape; the API ports expose no Actuator path; the network decides access, as it would on a platform | A port that is not protected by a token: it must never be published, which compose and the gateway guarantee and the tests check |
| Actuator on the API port behind a token | One port | Prometheus needs a client and a secret; every scrape is a token check; a misconfigured rule exposes the endpoints to the internet through the gateway |
| Actuator on the API port with an IP allow list | No secret | Fragile behind the gateway and container networks; one mistake publishes it |
| Alertmanager locally | Delivery is tested | Nobody to deliver to; more configuration to keep correct; the Grafana alert table shows the same state |
| Grafana alerting instead of Prometheus rules | One UI | Rules stored in Grafana's database or in its own format; `promtool` cannot test them |

## Consequences

- Five more ports per machine, all on the loopback interface. A changed port must be changed in
  `infra/prometheus/prometheus.yml` too.
- Grafana is licensed under AGPL-3.0. It runs as the unmodified official image and is not distributed with this
  project, so the licence asks nothing of it; a modified Grafana served to others would have to publish its source.
  Prometheus and the blackbox exporter are Apache-2.0.
- Every new alarm comes with a rule test, and CI fails on a rule that does not parse or does not fire when it should.
- Readiness and liveness exist but nothing uses them until the services run on a container platform (week 6).

## Amendment: a consumer that is not consuming raises an alarm, not a health status (2026-12-13)

A consumer can stop consuming while its service stays healthy: Kafka refuses its user or its access, and before the
fix of 2026-12-13 it then stopped for good (ADR-0010). The owner asked that this must not stay silent. Two ways were
weighed:

| Option | For | Against |
| --- | --- | --- |
| **Metric per consumer and the alarm `CorebankConsumerNotConsuming` (chosen)** | Says which consumer and since when; leaves the API in service; tested with `promtool` like every other alarm | Needs Prometheus to see it, as every other alarm does |
| Readiness DOWN while a listener is not consuming | Visible to the platform without Prometheus | Takes audit-service's working API (`/audit/...`) out of traffic and brings the consumer back no sooner; when Kafka refuses every instance, the whole API goes; compose's `depends_on: service_healthy` and a rolling update would wait on Kafka's users; Spring Boot advises against readiness that depends on a shared external system |
| Liveness DOWN, so the platform restarts the service | Restarts a stopped consumer | Restarts every instance in a loop while Kafka refuses them, which changes nothing; needs a container platform |
| Alarm on consumer lag | Also catches a consumer that is slow, not just refused | A consumer that cannot connect reports no lag at all: the client metric vanishes exactly in this case; the group's lag from the broker needs an exporter with its own Kafka user |

`libs/consumers` keeps a gauge per consumer thread, `corebank_consumer_consuming{listener, consumer}`:

- It is 1 while the consumer runs and Kafka accepts it, and 0 while it waits after a refusal or after it stopped.
- It follows Spring Kafka's container events: started, refused (`ConsumerRetryAuthEvent`, published on every refused
  poll), accepted again, and stopped.
- A change of state writes one log line: WARN on a refusal or stop, INFO when Kafka accepts it again.

`CorebankConsumerNotConsuming` fires when a consumer has been at 0 for 5 minutes. A recreated broker is refused only
until kafka-init has run (about a minute locally), so it does not alarm. The rule tests cover:

- a refusal that lasts: alarm after 5 minutes, quiet once Kafka accepts the consumer again;
- a two-minute refusal: no alarm;
- one stopped consumer next to a working one: only the stopped one alarms;
- a stopped consumer: alarms until the service restarts.

Slow consumption (lag) remains without an alarm, as before (since 2026-12-28 detection has one,
`CorebankAmlDetectionBehind`, and since 2026-12-29 the alert store, `CorebankAmlAlertStoreBehind`, ADR-0028). A Kafka that does not answer at all shows in the outbox
alarms (`CorebankJobFailing`, `CorebankOutboxBacklogOld`), not here: the consumer then keeps waiting for the broker
and no refusal event is published.

## Amendment: Kafka Streams applications report through the same gauge (2026-12-17)

`corebank_consumer_consuming` also covers a service's Kafka Streams application (ADR-0010, amendment of 2026-12-17;
ADR-0028), one series whose `listener` and `consumer` labels are both the application id. It is 1 while the
application is `RUNNING` and 0 from the moment a stream thread fails until the application is running again, and in
every other state: created, rebalancing (state restoration included), shutting down, failed. A rebalance lasts seconds,
so `CorebankConsumerNotConsuming` (5 minutes) fires only for an application that stays refused, failing or restoring;
its rule and tests are unchanged. One that restores without end waits for a transaction nobody will finish; since
2026-12-24 the alarm's description has the commands that end it (ADR-0028).

## Amendment: metrics for a dashboard of transaction monitoring and the controls (2026-12-29)

aml-monitor and itgc-controls exported what their alarms need. A dashboard also shows what is no alarm: how the controls
ended, what was decided and opened. These metrics are new:

| Metric | What it says |
| --- | --- |
| `aml_alerts_stored_total{rule}` | New alerts that reached the analysts; one raised twice counts once |
| `aml_cases_awaiting_approval{waiting}` | Proposed closures that wait for a supervisor, `within_limit` or `over_limit` (the alarm's limit, one day) |
| `aml_personal_data_revealed_total{data,reason}` | Openings of notes, parties and evidence keys, counted once their transaction has committed |
| `aml_party_name_refusals_total` | Notes refused because they name a party |
| `corebank_itgc_latest_outcome{control,outcome}` | 1 for the outcome of the control's latest run, 0 for the others; `NOTHING_TO_TEST` is one of its own (2026-12-31, ADR-0033) |
| `corebank_itgc_latest_run_timestamp_seconds{control}` | When that run ended |
| `corebank_itgc_accepted_findings{control}` | Findings of the audit period whose risk is accepted, beside the open ones |
| `corebank_itgc_audit_trail_outcome{part,outcome}` | What ITGC-OPS-02 last said about the `chain` and about the `index` |

- **Nothing happened is zero, not nothing.** Every counter registers its known label values at the start, and every gauge
  has a series for each control and outcome. An empty answer to a query then always means that the query or a label is
  wrong. The gateway's `corebank_gateway_refused_requests_total` had only its 401 series at the start and has its 403
  ones now, too. A control that never ran has every outcome at 0 and a time that is not a number.
- **By whom is not in a metric.** Metrics have no access control of their own and are kept without a reason to look at
  them; who opened or wrote what is in the audit trail.
- **The controls' numbers come from the database** (job `itgc-latest-runs`, every minute), so a restart does not forget
  the last run. The counters start again at zero with the service; Prometheus's `increase()` counts across that.
- **The audit trail does not vouch for itself.** Its state is what itgc-controls found in its latest run, up to six hours
  ago. audit-service could walk its chain more often, but it would be the audited that reports.

The dashboard "corebank-lite monitoring and controls" (`infra/grafana/dashboards/corebank-p4.json`) shows them in three
sections, provisioned like the overview. A panel whose query is wrong looks like a quiet system, so two tests hold it:

- `MetricsE2EIT` checks that every application metric a dashboard reads is exported by a service, as it does for the
  alarm rules.
- `scripts/check-dashboard-queries.sh`, run by the compose smoke test, sends every query of this dashboard to the
  Prometheus that scrapes the running services and fails on an empty answer. The queries that look back ten minutes
  look back 30 seconds there, because the system has just started; their metrics and labels are the same.
