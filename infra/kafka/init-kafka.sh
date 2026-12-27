#!/usr/bin/env bash
# One-shot set-up of the broker (ADR-0025), run by kafka-init in docker compose and by the end-to-end tests: the
# versioned event topics and the dead-letter topics with their partitions and retention, one SCRAM-SHA-512 user per
# service, and their access control lists (acls.sh, next to this script). Connects as admin over SASL_SSL, trusting only
# the development CA. Running it again changes nothing but the users' salts: topics are created only if missing, an
# existing topic's retention is changed only if it differs, each password is set to the value it is given, and
# existing ACLs stay. A compacted topic (COMPACTED_TOPICS, may be unset) keeps the latest message of every key for good
# and every message for at least RETENTION_MS, so its consumers have as long as on any other topic (ADR-0031). The calls run side by side (kafka-calls.sh, next to this script): one JVM each is the cost.
#
# Needs KAFKA_BOOTSTRAP (default kafka:19093), KAFKA_ADMIN_PASSWORD, ca.crt in KAFKA_TLS_DIRECTORY, TOPICS,
# DEAD_LETTER_TOPICS, PARTITIONS, RETENTION_MS, DEAD_LETTER_RETENTION_MS, and one KAFKA_<SERVICE>_PASSWORD per user.
# The users are P1's services with the gateway, aml-monitor and itgc-controls, unless KAFKA_USERS lists others as user:PASSWORD_VARIABLE pairs: the
# standalone P4 project (docker-compose.p4.yml) lists aml-monitor and the synthetic generator, whose user exists
# nowhere else (ADR-0028).
set -euo pipefail

readonly BOOTSTRAP="${KAFKA_BOOTSTRAP:-kafka:19093}"
readonly TLS_DIRECTORY="${KAFKA_TLS_DIRECTORY:-/etc/kafka/tls}"
readonly ADMIN_CLIENT_CONFIG=/tmp/kafka-init/admin.properties
readonly MECHANISM=SCRAM-SHA-512
readonly KAFKA_BIN=/opt/kafka/bin
# user name and the variable that holds its password
readonly DEFAULT_USERS="account-service:KAFKA_ACCOUNT_SERVICE_PASSWORD transfer-service:KAFKA_TRANSFER_SERVICE_PASSWORD
  audit-service:KAFKA_AUDIT_SERVICE_PASSWORD notification-service:KAFKA_NOTIFICATION_SERVICE_PASSWORD
  open-banking-service:KAFKA_OPEN_BANKING_SERVICE_PASSWORD aml-monitor:KAFKA_AML_MONITOR_PASSWORD
  itgc-controls:KAFKA_ITGC_CONTROLS_PASSWORD gateway:KAFKA_GATEWAY_PASSWORD"
# Split on blanks and line breaks; read returns non-zero at the end of its input, which is expected here.
read -r -d '' -a SERVICE_USERS <<< "${KAFKA_USERS:-$DEFAULT_USERS}" || true
readonly SERVICE_USERS

fail() {
  echo "init-kafka.sh: $*" >&2
  exit 1
}

[[ -n "${KAFKA_ADMIN_PASSWORD:-}" ]] || fail "KAFKA_ADMIN_PASSWORD is not set (see .env.example)"

umask 077
mkdir -p "$(dirname "$ADMIN_CLIENT_CONFIG")"
cat > "$ADMIN_CLIENT_CONFIG" <<PROPERTIES
security.protocol=SASL_SSL
sasl.mechanism=$MECHANISM
sasl.jaas.config=org.apache.kafka.common.security.scram.ScramLoginModule required username="admin" password="$KAFKA_ADMIN_PASSWORD";
ssl.truststore.type=PEM
ssl.truststore.location=$TLS_DIRECTORY/ca.crt
PROPERTIES

# shellcheck source=infra/kafka/kafka-calls.sh
source "$(dirname "$0")/kafka-calls.sh"

kafka_configs() { "$KAFKA_BIN/kafka-configs.sh" --bootstrap-server "$BOOTSTRAP" --command-config "$ADMIN_CLIENT_CONFIG" "$@"; }

create_topic() { # create_topic <topic> <retention in ms>
  "$KAFKA_BIN/kafka-topics.sh" --bootstrap-server "$BOOTSTRAP" --command-config "$ADMIN_CLIENT_CONFIG" \
    --create --if-not-exists --topic "$1" --partitions "$PARTITIONS" --replication-factor 1 \
    --config retention.ms="$2"
}

create_compacted_topic() { # create_compacted_topic <topic> <time before a message may be compacted, in ms>
  "$KAFKA_BIN/kafka-topics.sh" --bootstrap-server "$BOOTSTRAP" --command-config "$ADMIN_CLIENT_CONFIG" \
    --create --if-not-exists --topic "$1" --partitions "$PARTITIONS" --replication-factor 1 \
    --config cleanup.policy=compact --config min.compaction.lag.ms="$2"
}

# Every topic of the cluster with its retention override, from one call: "Dynamic configs for topic <name> are:" and
# then one line per override. A topic without an override is listed with an empty retention.
declare -A retention_of=() compaction_lag_of=()
if ! topic_configs=$(kafka_configs --describe --entity-type topics 2>&1); then
  fail "could not read the topics: $(grep -m 1 -E 'Exception|Error' <<< "$topic_configs" || tail -n 3 <<< "$topic_configs")"
fi
topic=""
while IFS= read -r line; do
  if [[ "$line" =~ ^Dynamic\ configs\ for\ topic\ ([^[:space:]]+)\ are: ]]; then
    topic="${BASH_REMATCH[1]}"
    retention_of["$topic"]=""
  elif [[ -n "$topic" && "$line" =~ ^[[:space:]]+retention\.ms=([0-9]+) ]]; then
    retention_of["$topic"]="${BASH_REMATCH[1]}"
  elif [[ -n "$topic" && "$line" =~ ^[[:space:]]+min\.compaction\.lag\.ms=([0-9]+) ]]; then
    compaction_lag_of["$topic"]="${BASH_REMATCH[1]}"
  fi
done <<< "$topic_configs"

ensure_topic() { # ensure_topic <topic> <retention in ms>; a new topic gets its retention when it is created
  if [[ ! -v "retention_of[$1]" ]]; then
    in_parallel "creating topic $1" create_topic "$1" "$2"
  elif [[ "${retention_of[$1]}" != "$2" ]]; then
    in_parallel "setting the retention of $1" \
      kafka_configs --alter --entity-type topics --entity-name "$1" --add-config retention.ms="$2"
  fi
}

ensure_compacted_topic() { # ensure_compacted_topic <topic> <time before a message may be compacted, in ms>
  if [[ ! -v "retention_of[$1]" ]]; then
    in_parallel "creating compacted topic $1" create_compacted_topic "$1" "$2"
  elif [[ "${compaction_lag_of[$1]:-}" != "$2" ]]; then
    in_parallel "setting the compaction of $1" \
      kafka_configs --alter --entity-type topics --entity-name "$1" \
      --add-config "cleanup.policy=compact,min.compaction.lag.ms=$2"
  fi
}

for topic in $TOPICS; do ensure_topic "$topic" "$RETENTION_MS"; done
for topic in ${COMPACTED_TOPICS:-}; do ensure_compacted_topic "$topic" "$RETENTION_MS"; done
for topic in $DEAD_LETTER_TOPICS; do ensure_topic "$topic" "$DEAD_LETTER_RETENTION_MS"; done

for entry in "${SERVICE_USERS[@]}"; do
  variable="${entry##*:}"
  [[ -n "${!variable:-}" ]] || fail "$variable is not set (see .env.example)"
done
for entry in "${SERVICE_USERS[@]}"; do
  user="${entry%%:*}"
  variable="${entry##*:}"
  in_parallel "setting the password of user $user" \
    kafka_configs --alter --entity-type users --entity-name "$user" --add-config "$MECHANISM=[password=${!variable}]"
done
wait_for_calls init-kafka.sh || fail "the topics or users are incomplete (see the lines above)"
KAFKA_USER_NAMES="${SERVICE_USERS[*]%%:*}" bash "$(dirname "$0")/acls.sh" "$BOOTSTRAP" "$ADMIN_CLIENT_CONFIG" \
  || fail "the access control lists are incomplete (see the line above)"
echo "init-kafka.sh: topics, users and access control lists are in place"
