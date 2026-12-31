#!/usr/bin/env bash
# Runs P4 without P1 (ADR-0028): the compose project corebank-p4 (docker-compose.p4.yml) with Kafka, aml-monitor,
# itgc-controls and the synthetic generator. Starts the project, publishes one run of synthetic traffic as the
# generator's own Kafka user, and waits until aml-monitor's detection and itgc-controls have read every event: no lag
# left on the topics they read, and nothing in their dead-letter topics. Then every control runs once more, and each of
# the nine must say what it can say without P1, no more and no less. Leaves the project running for a look around;
# "docker compose -f docker-compose.p4.yml down -v" removes it. Needs a complete .env
# (scripts/create-env.sh). CI adds compose.p4.ci.yml through COMPOSE_FILE.
set -euo pipefail
cd "$(dirname "$0")/.."

readonly WAIT_SECONDS=300
readonly POLL_SECONDS=5
readonly DETECTION_GROUP=corebank.aml-monitor.detection
readonly MONITORED_TOPICS=(banking.accounts.opened.v1 banking.transfers.posted.v1)
readonly EVIDENCE_GROUP=corebank.itgc-controls.evidence
readonly TESTED_TOPICS=(banking.transfers.posted.v1)
readonly DEAD_LETTER_TOPICS=(banking.dlt.aml-monitor banking.dlt.itgc-controls)
readonly CONTROL_RUN_TOPIC=banking.itgc.control-run.v1
# What each control says here: its outcome, the reason if it gives no verdict, and whether it tested anything. Keycloak,
# the gateway and GitHub are not here (NO_TOKEN); nobody decides on a case, so nothing is decided or deleted
# (NOTHING_TO_TEST). A clean verdict without a population would be wrong everywhere (ADR-0033).
readonly EXPECTED_CONTROLS="\
ITGC-APP-01 EFFECTIVE - tested
ITGC-APP-02 SOURCE_UNAVAILABLE NOTHING_TO_TEST nothing
ITGC-AR-01 SOURCE_UNAVAILABLE NO_TOKEN nothing
ITGC-AR-02 SOURCE_UNAVAILABLE NO_TOKEN nothing
ITGC-CM-01 SOURCE_UNAVAILABLE NO_TOKEN nothing
ITGC-DAT-01 SOURCE_UNAVAILABLE NOTHING_TO_TEST nothing
ITGC-OPS-01 SOURCE_UNAVAILABLE NO_TOKEN nothing
ITGC-OPS-02 SOURCE_UNAVAILABLE NO_TOKEN nothing
ITGC-SOD-01 SOURCE_UNAVAILABLE NO_TOKEN nothing"
readonly ADMIN_CLIENT_CONFIG=/tmp/kafka/admin.properties
readonly LABELS=/labels/labels.jsonl
export COMPOSE_FILE="${COMPOSE_FILE:-docker-compose.p4.yml}"

fail() {
  echo "FAILED: $*" >&2
  exit 1
}

kafka_tool() { # kafka_tool <script in Kafka's bin directory> <arguments...>, as admin
  docker compose exec -T kafka "/opt/kafka/bin/$1" --bootstrap-server kafka:19093 \
    --command-config "$ADMIN_CLIENT_CONFIG" "${@:2}"
}

# End offsets, lag and partitions without a committed offset, summed over the group's lines of the given topics in
# "kafka-consumer-groups.sh --describe". A partition the group has not committed yet shows "-": it counts as not caught
# up.
progress() { # progress <consumer group> <topics...>
  kafka_tool kafka-consumer-groups.sh --describe --group "$1" 2>/dev/null | awk -v topics="${*:2}" '
    BEGIN { split(topics, list, " "); for (i in list) monitored[list[i]] = 1 }
    $2 in monitored { end += $5; if ($6 == "-") pending++; else lag += $6 }
    END { printf "%d %d %d\n", end, lag, pending }'
}

wait_until_read() { # wait_until_read <service> <consumer group> <topics...>; leaves the number of events in $published
  local service=$1 group=$2 lag pending deadline=$((SECONDS + WAIT_SECONDS))
  echo "Waiting for $service to read every event"
  while true; do
    read -r published lag pending <<< "$(progress "$group" "${@:3}")"
    if ((published > 0 && lag == 0 && pending == 0)); then
      return
    fi
    if ((SECONDS >= deadline)); then
      kafka_tool kafka-consumer-groups.sh --describe --group "$group" >&2 || true
      fail "$service did not catch up in ${WAIT_SECONDS}s: $published events, lag $lag," \
        "$pending partitions without a committed offset; its log says why (docker compose logs $service)"
    fi
    sleep "$POLL_SECONDS"
  done
}

events_on() { # events_on <topic>
  kafka_tool kafka-get-offsets.sh --topic "$1" | awk -F: '{ sum += $3 } END { print sum + 0 }'
}

controls_database() { # controls_database <SQL>, fields separated by spaces
  docker compose exec -T -e QUERY="$1" -e DATABASE="$itgc_database" postgres sh -c \
    'psql -X -v ON_ERROR_STOP=1 -U "$POSTGRES_USER" -d "$DATABASE" -At -F " " -c "$QUERY"'
}

# Each control's latest run since the given time, in the form of EXPECTED_CONTROLS.
control_results() { # control_results <time>
  controls_database "
    SELECT DISTINCT ON (control_id) control_id, outcome, coalesce(unavailable_reason, '-'),
      CASE WHEN population_size > 0 THEN 'tested' ELSE 'nothing' END
    FROM itgc_control_run WHERE started_at > '$1' ORDER BY control_id, started_at DESC"
}

[[ -f .env ]] || fail ".env is missing; scripts/create-env.sh makes one"
echo "Starting Kafka, its users and topics, aml-monitor and itgc-controls (project corebank-p4)"
docker compose up -d --build --wait

echo "Publishing one run of synthetic traffic"
docker compose --profile generate build synthetic-generator
docker compose --profile generate run --rm --no-deps synthetic-generator

wait_until_read aml-monitor "$DETECTION_GROUP" "${MONITORED_TOPICS[@]}"
readonly monitored=$published
wait_until_read itgc-controls "$EVIDENCE_GROUP" "${TESTED_TOPICS[@]}"
for topic in "${DEAD_LETTER_TOPICS[@]}"; do
  dead_lettered=$(events_on "$topic")
  ((dead_lettered == 0)) || fail "$dead_lettered events went to $topic; the service's log names their type"
done

# The controls may have run before all of the traffic was read. They run every six hours, and once after every start.
echo "Running every control again, now over all of the traffic"
itgc_database=$(docker compose exec -T itgc-controls printenv ITGC_DB_URL)
readonly itgc_database=${itgc_database##*/}
traffic_read_at=$(controls_database "SELECT to_char(now(), 'YYYY-MM-DD\"T\"HH24:MI:SS.USOF')")
readonly traffic_read_at
docker compose restart itgc-controls
expected_count=$(wc -l <<< "$EXPECTED_CONTROLS")
readonly expected_count
deadline=$((SECONDS + WAIT_SECONDS))
until results=$(control_results "$traffic_read_at") && (($(wc -l <<< "$results") >= expected_count)); do
  ((SECONDS < deadline)) || fail "only these controls ran in ${WAIT_SECONDS}s: $results"
  sleep "$POLL_SECONDS"
done
if ! diff <(sort <<< "$EXPECTED_CONTROLS") <(sort <<< "$results"); then
  fail "the controls do not say what they can say without P1 (< expected, > found)"
fi
echo "Every control says what it can say without P1:"
echo "$results"
read -r tested before_period <<< "$(controls_database "
  SELECT population_size, population_before_period FROM itgc_control_run
  WHERE control_id = 'ITGC-APP-01' ORDER BY started_at DESC LIMIT 1")"

# Each run is an event too (ADR-0033); the relay publishes it shortly after.
deadline=$((SECONDS + WAIT_SECONDS))
until recorded=$(controls_database "SELECT count(*) FROM itgc_control_run") \
  && announced=$(events_on "$CONTROL_RUN_TOPIC") && ((announced >= recorded)); do
  ((SECONDS < deadline)) || fail "$recorded control runs are on record, but $announced on $CONTROL_RUN_TOPIC"
  sleep "$POLL_SECONDS"
done

labels=$(docker compose --profile generate run --rm --no-deps --entrypoint wc synthetic-generator -l "$LABELS" \
  | awk '{ print $1 }')
echo "aml-monitor read all $monitored events, itgc-controls all $published transfers, none dead-lettered;" \
  "ITGC-APP-01 tested $tested in its audit period and $before_period from before it;" \
  "$announced control runs are announced; $labels labelled patterns are in $LABELS" \
  "(docker compose -f docker-compose.p4.yml --profile generate run --rm --no-deps --entrypoint cat synthetic-generator $LABELS)"
