#!/usr/bin/env bash
# Runs the k6 load test (load-tests/k6/transfers.js, docs/performance.md) against a compose project of its own, so
# the stack you work with and its data are never touched: corebank-perf by default (LOAD_TEST_PROJECT), every host
# port moved by LOAD_TEST_PORT_OFFSET (10000), its own volumes. Starts what the test needs, runs k6, counts the audit
# records while the events drain, then lets account-service's reconciliation run once (ADR-0023) and checks that it
# found no imbalance. Prints the machine it ran on. The project is left running for a look; remove it with
# `docker compose -p corebank-perf down -v`, which deletes only that project's volumes (corebank-perf_*).
#
# Settings (environment):
#   LOAD_TEST_TRANSFERS_PER_SECOND (40), LOAD_TEST_CUSTOMERS (50), LOAD_TEST_WARMUP (1m), LOAD_TEST_DURATION (5m);
#   LOAD_TEST_PAUSE_AUDIT (0; 1 stops audit-service during the load and starts it after, to measure how fast it
#     appends the backlog on an otherwise idle system);
#   LOAD_TEST_ADDRESS_REPLENISH_RATE and LOAD_TEST_ADDRESS_BURST_CAPACITY (the gateway's per-address limit, 50 and 100
#     as configured unless set; docs/performance.md states every run's limits);
#   LOAD_TEST_RESULTS (load-tests/results/<time>).
# Needs docker, curl and jq, and a complete .env. Stop your own stack first: it shares the machine and the numbers.
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
readonly ROOT
readonly PROJECT="${LOAD_TEST_PROJECT:-corebank-perf}"
readonly PORT_OFFSET="${LOAD_TEST_PORT_OFFSET:-10000}"
LOAD_TEST_RESULTS="${LOAD_TEST_RESULTS:-$ROOT/load-tests/results/$(date -u +%Y%m%dT%H%M%SZ)}"
export LOAD_TEST_RESULTS
readonly AUDIT_SAMPLE_SECONDS=5
readonly AUDIT_DRAIN_SAMPLE_SECONDS=1
readonly PAUSE_AUDIT="${LOAD_TEST_PAUSE_AUDIT:-0}"
# The audit trail has caught up once its record count stays the same for this many samples in a row.
readonly AUDIT_STABLE_SAMPLES=3
readonly RECONCILIATION_EVERY_10_SECONDS='*/10 * * * * *'
readonly RECONCILIATION_WAIT_SECONDS=180
readonly WAIT_SECONDS=600
readonly REALM_TOKEN_PATH=/realms/corebank/protocol/openid-connect/token
# Every host port compose publishes, with its default (.env.example), moved by PORT_OFFSET.
readonly HOST_PORTS=(GATEWAY_PORT=8083 KEYCLOAK_HOST_PORT=8180 POSTGRES_HOST_PORT=5432 REDIS_HOST_PORT=6379
  KAFKA_HOST_PORT=9093 PROMETHEUS_HOST_PORT=9095 GRAFANA_HOST_PORT=3000 JAEGER_OTLP_HOST_PORT=4318
  JAEGER_UI_HOST_PORT=16686 PANEL_HOST_PORT=4200)

fail() {
  echo "load-test.sh: $*" >&2
  exit 1
}

step() {
  echo "==> $*"
}

env_value() { # env_value <name>: the last value of <name> in .env
  local line
  line="$(grep "^$1=" "$ROOT/.env" | tail -n 1 || true)"
  printf '%s' "${line#*=}"
}

compose() {
  docker compose --project-directory "$ROOT" --project-name "$PROJECT" \
    --file "$ROOT/docker-compose.yml" --file "$ROOT/load-tests/compose.load.yml" "$@"
}

move_host_ports() {
  local entry
  for entry in "${HOST_PORTS[@]}"; do
    export "${entry%%=*}=$((${entry#*=} + PORT_OFFSET))"
  done
}

record_machine() {
  {
    echo "date: $(date -u +%Y-%m-%dT%H:%M:%SZ)"
    echo "commit: $(git -C "$ROOT" describe --always --dirty=' with uncommitted changes')"
    if command -v system_profiler > /dev/null; then
      system_profiler SPHardwareDataType | grep -E 'Model Name|Model Identifier|Chip|Total Number of Cores|Memory:' \
        | sed 's/^ *//'
    else
      echo "host: $(uname -srm), $(nproc) CPUs"
    fi
    echo "docker: $(docker version --format '{{.Server.Version}}'), $(docker info --format '{{.NCPU}}') CPUs and" \
      "$(docker info --format '{{.MemTotal}}' | awk '{printf "%.1f GiB", $1 / 1073741824}') for containers"
    echo "running containers besides this project: $(docker ps --format '{{.Label "com.docker.compose.project"}}' \
      | grep -cvx "$PROJECT" || true)"
  } | tee "$LOAD_TEST_RESULTS/machine.txt"
}

audit_records() {
  compose exec -T postgres sh -c \
    "psql -U \"\$POSTGRES_USER\" -d '$(env_value AUDIT_DB_NAME)' -Atc 'select count(*) from audit_record'"
}

sample_audit_records() { # until killed: "<epoch seconds> <audit records>" every few seconds
  while true; do
    echo "$(date +%s) $(audit_records)"
    sleep "$AUDIT_SAMPLE_SECONDS"
  done
}

wait_for_audit_trail() { # wait_for_audit_trail [<seconds between samples>]
  local previous=-1 current stable=0 interval="${1:-$AUDIT_SAMPLE_SECONDS}"
  step "Waiting for the audit trail to catch up"
  while ((stable < AUDIT_STABLE_SAMPLES)); do
    sleep "$interval"
    current="$(audit_records)"
    if [[ "$current" == "$previous" ]]; then
      stable=$((stable + 1))
    else
      stable=0
    fi
    previous="$current"
  done
  echo "audit records: $current"
}

# Starts the paused audit-service and measures how fast it appends the backlog of the load (every record of an event
# that occurred after <load start>), from the first record to the last, so its start-up time is not counted.
drain_audit_backlog() { # drain_audit_backlog <load start>
  local before deadline=$((SECONDS + RECONCILIATION_WAIT_SECONDS))
  before="$(audit_records)"
  compose start audit-service > /dev/null
  until (($(audit_records) > before)); do
    ((SECONDS < deadline)) || fail "audit-service appended nothing within $RECONCILIATION_WAIT_SECONDS s of its start"
    sleep "$AUDIT_DRAIN_SAMPLE_SECONDS"
  done
  wait_for_audit_trail "$AUDIT_DRAIN_SAMPLE_SECONDS"
  compose exec -T postgres sh -c "psql -U \"\$POSTGRES_USER\" -d '$(env_value AUDIT_DB_NAME)' -Atc \"
    select count(*) || ' records appended in '
      || round(extract(epoch from max(recorded_at) - min(recorded_at)), 1) || ' s, '
      || round(count(*) / extract(epoch from max(recorded_at) - min(recorded_at))) || ' records/s'
    from audit_record where occurred_at >= '$1'\"" | tee "$LOAD_TEST_RESULTS/audit-drain.txt"
}

auditor_token() {
  curl --silent --fail --data client_id=corebank-cli --data grant_type=password --data username=auditor1 \
    --data-urlencode "password=$(env_value COREBANK_DEMO_USER_PASSWORD)" \
    "http://localhost:$KEYCLOAK_HOST_PORT$REALM_TOKEN_PATH" | jq --raw-output .access_token
}

# Restarts account-service with the reconciliation every ten seconds, then reads the first run that started after the
# load: every balance against its ledger, every posting balanced (ADR-0023).
reconcile() {
  local load_ended="$1" deadline=$((SECONDS + RECONCILIATION_WAIT_SECONDS)) run_id=""
  step "Reconciliation after the load"
  RECONCILIATION_CRON="$RECONCILIATION_EVERY_10_SECONDS" compose up --detach --no-deps --wait account-service
  until [[ -n "$run_id" ]]; do
    ((SECONDS < deadline)) || fail "no reconciliation run finished within $RECONCILIATION_WAIT_SECONDS s"
    sleep "$AUDIT_SAMPLE_SECONDS"
    run_id="$(curl --silent --fail --header "Authorization: Bearer $(auditor_token)" \
      "http://localhost:$GATEWAY_PORT/ops/reconciliation-runs" \
      | jq --raw-output --arg after "$load_ended" \
        '[.runs[] | select(.startedAt > $after and .finishedAt != null)] | first | .runId // empty')"
  done
  curl --silent --fail --header "Authorization: Bearer $(auditor_token)" \
    "http://localhost:$GATEWAY_PORT/ops/reconciliation-runs/$run_id" | tee "$LOAD_TEST_RESULTS/reconciliation.json" \
    | jq --compact-output '{accountsChecked, postingsChecked, balanced, imbalances: (.imbalances | length)}'
  jq --exit-status '.balanced and (.imbalances | length == 0)' "$LOAD_TEST_RESULTS/reconciliation.json" > /dev/null \
    || fail "the reconciliation found imbalances (reconciliation.json)"
}

[[ -f "$ROOT/.env" ]] || fail ".env is missing (copy .env.example and fill it in, README)"
mkdir -p "$LOAD_TEST_RESULTS"
move_host_ports
step "Machine"
record_machine
step "Starting the project $PROJECT (gateway on localhost:$GATEWAY_PORT)"
# Without build attestations, whose build time gives a rebuilt image a new id: an unchanged image keeps its id, so a
# second run on a running project recreates nothing.
BUILDX_NO_DEFAULT_ATTESTATIONS=1 compose up --detach --build --wait --wait-timeout "$WAIT_SECONDS" gateway \
  notification-service

sample_audit_records > "$LOAD_TEST_RESULTS/audit-records.txt" &
sampler=$!
trap 'kill "$sampler" 2> /dev/null || true' EXIT

step "k6"
if ((PAUSE_AUDIT == 1)); then
  compose stop audit-service > /dev/null
fi
audit_records_before="$(audit_records)"
load_started="$(date -u +%Y-%m-%dT%H:%M:%SZ)"
k6_status=0
# Without its dependencies: compose would build their images again (pull_policy: build) and could recreate Kafka
# under the running services, whose consumers stop when Kafka refuses them (docs/performance.md).
compose --profile load run --rm --no-deps k6 | tee "$LOAD_TEST_RESULTS/k6.txt" || k6_status=$?
load_ended="$(date -u +%Y-%m-%dT%H:%M:%SZ)"
echo "load: $load_started to $load_ended" | tee "$LOAD_TEST_RESULTS/duration.txt"

kill "$sampler"
wait "$sampler" 2> /dev/null || true
if ((PAUSE_AUDIT == 1)); then
  drain_audit_backlog "$load_started"
else
  wait_for_audit_trail
  (($(audit_records) > audit_records_before)) \
    || fail "audit-service stored nothing during the load; is its Kafka consumer running? (its log)"
fi
reconcile "$load_ended"
step "Results in $LOAD_TEST_RESULTS"
((k6_status == 0)) || fail "k6 reported a failed threshold (exit status $k6_status, k6.txt)"
