#!/usr/bin/env bash
# Runs P4 without P1 (ADR-0028): the compose project corebank-p4 (docker-compose.p4.yml) with Kafka, aml-monitor and
# the synthetic generator. Starts the project, publishes one run of synthetic traffic as the generator's own Kafka
# user, and waits until aml-monitor's detection has read every event: its consumer group has no lag left on the topics
# it reads, and nothing went to its dead-letter topic. Leaves the project running for a look around;
# "docker compose -f docker-compose.p4.yml down -v" removes it. Needs a .env with KAFKA_ADMIN_PASSWORD,
# KAFKA_AML_MONITOR_PASSWORD, KAFKA_SYNTHETIC_GENERATOR_PASSWORD, AML_PII_KEYS and AML_IBAN_INDEX_KEY. CI adds
# compose.p4.ci.yml through COMPOSE_FILE.
set -euo pipefail
cd "$(dirname "$0")/.."

readonly WAIT_SECONDS=300
readonly POLL_SECONDS=5
readonly DETECTION_GROUP=corebank.aml-monitor.detection
readonly MONITORED_TOPICS=(banking.accounts.opened.v1 banking.transfers.posted.v1)
readonly DEAD_LETTER_TOPIC=banking.dlt.aml-monitor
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

# Sum of the given column over the lines of the monitored topics in "kafka-consumer-groups.sh --describe": the
# committed offsets, the end offsets or the lag. A partition the group has not committed yet shows "-": it counts as
# not caught up.
detection_progress() {
  kafka_tool kafka-consumer-groups.sh --describe --group "$DETECTION_GROUP" 2>/dev/null | awk -v topics="${MONITORED_TOPICS[*]}" '
    BEGIN { split(topics, list, " "); for (i in list) monitored[list[i]] = 1 }
    $2 in monitored { end += $5; if ($6 == "-") pending++; else lag += $6 }
    END { printf "%d %d %d\n", end, lag, pending }'
}

echo "Starting Kafka, its users and topics, and aml-monitor (project corebank-p4)"
docker compose up -d --build --wait

echo "Publishing one run of synthetic traffic"
docker compose --profile generate build synthetic-generator
docker compose --profile generate run --rm --no-deps synthetic-generator

echo "Waiting for aml-monitor to read every event"
deadline=$((SECONDS + WAIT_SECONDS))
while true; do
  read -r published lag pending <<< "$(detection_progress)"
  if ((published > 0 && lag == 0 && pending == 0)); then
    break
  fi
  if ((SECONDS >= deadline)); then
    kafka_tool kafka-consumer-groups.sh --describe --group "$DETECTION_GROUP" >&2 || true
    fail "aml-monitor did not catch up in ${WAIT_SECONDS}s: $published events, lag $lag," \
      "$pending partitions without a committed offset; its log says why (docker compose logs aml-monitor)"
  fi
  sleep "$POLL_SECONDS"
done

dead_lettered=$(kafka_tool kafka-get-offsets.sh --topic "$DEAD_LETTER_TOPIC" | awk -F: '{ sum += $3 } END { print sum + 0 }')
((dead_lettered == 0)) || fail "$dead_lettered events went to $DEAD_LETTER_TOPIC; aml-monitor's log names their type"
labels=$(docker compose --profile generate run --rm --no-deps --entrypoint wc synthetic-generator -l "$LABELS" \
  | awk '{ print $1 }')
echo "aml-monitor read all $published events, none dead-lettered; $labels labelled patterns are in $LABELS" \
  "(docker compose -f docker-compose.p4.yml --profile generate run --rm --no-deps --entrypoint cat synthetic-generator $LABELS)"
