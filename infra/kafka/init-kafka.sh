#!/usr/bin/env bash
# One-shot set-up of the broker (ADR-0025), run by kafka-init in docker compose and by the end-to-end tests: the
# versioned event topics and the dead-letter topics with their partitions and retention, and one SCRAM-SHA-512 user
# per service. Connects as admin over SASL_SSL, trusting only the development CA. Running it again changes nothing but
# the users' salts: topics are created only if missing, and each password is set to the value it is given.
#
# Needs KAFKA_BOOTSTRAP (default kafka:19093), KAFKA_ADMIN_PASSWORD, ca.crt in KAFKA_TLS_DIRECTORY, TOPICS,
# DEAD_LETTER_TOPICS, PARTITIONS, RETENTION_MS, DEAD_LETTER_RETENTION_MS, and one KAFKA_<SERVICE>_PASSWORD per user
# below.
set -euo pipefail

readonly BOOTSTRAP="${KAFKA_BOOTSTRAP:-kafka:19093}"
readonly TLS_DIRECTORY="${KAFKA_TLS_DIRECTORY:-/etc/kafka/tls}"
readonly ADMIN_CLIENT_CONFIG=/tmp/kafka-init/admin.properties
readonly MECHANISM=SCRAM-SHA-512
readonly KAFKA_BIN=/opt/kafka/bin
# user name and the variable that holds its password
readonly SERVICE_USERS=(
  account-service:KAFKA_ACCOUNT_SERVICE_PASSWORD
  transfer-service:KAFKA_TRANSFER_SERVICE_PASSWORD
  audit-service:KAFKA_AUDIT_SERVICE_PASSWORD
  notification-service:KAFKA_NOTIFICATION_SERVICE_PASSWORD
)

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

create_topic() { # create_topic <topic> <retention in ms>
  "$KAFKA_BIN/kafka-topics.sh" --bootstrap-server "$BOOTSTRAP" --command-config "$ADMIN_CLIENT_CONFIG" \
    --create --if-not-exists --topic "$1" --partitions "$PARTITIONS" --replication-factor 1 \
    --config retention.ms="$2"
}

for topic in $TOPICS; do create_topic "$topic" "$RETENTION_MS"; done
for topic in $DEAD_LETTER_TOPICS; do create_topic "$topic" "$DEAD_LETTER_RETENTION_MS"; done

for entry in "${SERVICE_USERS[@]}"; do
  user="${entry%%:*}"
  variable="${entry##*:}"
  password="${!variable:-}"
  [[ -n "$password" ]] || fail "$variable is not set (see .env.example)"
  "$KAFKA_BIN/kafka-configs.sh" --bootstrap-server "$BOOTSTRAP" --command-config "$ADMIN_CLIENT_CONFIG" \
    --alter --entity-type users --entity-name "$user" --add-config "$MECHANISM=[password=$password]"
done
echo "init-kafka.sh: topics and users are in place"
