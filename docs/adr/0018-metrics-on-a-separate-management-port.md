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
`ManagementSecurityConfig`, a chain matched only on Actuator paths and ordered first, that lets `health` and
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
services' management ports through `host.docker.internal` (Docker Desktop reaches 127.0.0.1 that way; on Linux the
ports are bound to the Docker bridge instead, see `.env.example`). Rules live in `infra/prometheus/rules`, each with
a unit test in `infra/prometheus/tests`; CI's "Monitoring rules" job runs `promtool check config`, `check rules` and
`test rules` with the same image compose runs. The Grafana data source and dashboards are provisioned from
`infra/grafana`; the files are the source of truth and UI edits are not kept. The overview dashboard has a table of
firing alerts.

**In production, Alertmanager delivers the alerts.** Prometheus would send firing alerts to Alertmanager, which
groups, silences and routes them (on-call pager for `severity: critical`, a team channel for `warning`). It is left
out locally because there is nobody to page and its routing would be untested configuration.

The first rule, `CorebankServiceDown`, fires when a service has not answered a scrape for two minutes. The alarms
the earlier weeks asked for follow in the next pull requests, each with its metric and rule test.

### Scheduled jobs, the outbox and the rate limiter

Every scheduled job (the two outbox relays and cleanups, posting recovery, approval expiry) runs through
`ScheduledJobMetrics`, which records the run's duration per outcome, the times of its last success and last failure
(zero until there is one), since when the instance watches the job, and how long the job may go without a success
(`corebank.jobs.monitoring.stale-after`; a job missing there, or a limit of 7 days or more, stops the startup). A run skipped because another instance holds the ShedLock lock never starts, so it is
neither a success nor a failure. Two alarms read these series, always over all instances of a service:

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
  Prometheus is Apache-2.0.
- Every new alarm comes with a rule test, and CI fails on a rule that does not parse or does not fire when it should.
- Readiness and liveness exist but nothing uses them until the services run on a container platform (week 6).
